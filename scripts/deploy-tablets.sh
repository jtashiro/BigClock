#!/usr/bin/env bash
#
# Deploy the current BigClock debug build to the clock tablets over adb (USB or Wi-Fi).
#
# Tablets are listed in scripts/tablets.conf (copy tablets.conf.example). Each is found by its
# serial number, so it works whether a tablet is on USB, auto-reconnected over Wireless debugging,
# or reachable at a fixed IP with "adb tcpip 5555" enabled.
#
# Usage: scripts/deploy-tablets.sh [options]
#   -d, --discover     List connected devices and their serials (to fill in tablets.conf), then exit
#   -o, --only NAME    Deploy only to this tablet (repeatable), e.g. -o clock-01 -o clock-03
#   -n, --no-build     Don't rebuild; deploy the existing debug APK
#   -r, --replace      If a tablet has the Google Play copy (different signing key), uninstall it
#                      first. This clears BigClock's settings on that tablet.
#   -w, --wait SECS    How long to wait for tablets to connect (default 20)
#   -h, --help         Show this help
#
# Written for macOS's bash 3.2: no associative arrays or mapfile.

set -u

ROOT=$(cd "$(dirname "$0")/.." && pwd)
CONF="$ROOT/scripts/tablets.conf"
PKG="com.fiospace.bigclock"
ACTIVITY="$PKG/.MainActivity"
APK="$ROOT/app/build/outputs/apk/debug/app-debug.apk"

ONLY=""
BUILD=1
REPLACE=0
WAIT=20
DISCOVER=0

usage() { sed -n '3,17p' "$0" | sed 's/^# \{0,1\}//'; }

while [ $# -gt 0 ]; do
    case "$1" in
        -d|--discover) DISCOVER=1 ;;
        -o|--only) shift; ONLY="$ONLY ${1:?--only needs a tablet name}" ;;
        -n|--no-build) BUILD=0 ;;
        -r|--replace) REPLACE=1 ;;
        -w|--wait) shift; WAIT="${1:?--wait needs seconds}" ;;
        -h|--help) usage; exit 0 ;;
        *) echo "Unknown option: $1" >&2; usage >&2; exit 2 ;;
    esac
    shift
done

# --- Find adb -------------------------------------------------------------------------------
ADB="${ADB:-}"
if [ -z "$ADB" ]; then
    for candidate in "${ANDROID_HOME:-/nonexistent}/platform-tools/adb" \
                     "$HOME/Library/Android/sdk/platform-tools/adb" \
                     "$(command -v adb 2>/dev/null)"; do
        if [ -n "$candidate" ] && [ -x "$candidate" ]; then ADB="$candidate"; break; fi
    done
fi
[ -n "$ADB" ] || { echo "adb not found; set ADB or ANDROID_HOME" >&2; exit 1; }
"$ADB" start-server >/dev/null 2>&1

# Prints "<adb id> <hardware serial>" for every device adb can talk to right now.
# Note: adb calls inside `while read` loops take stdin from /dev/null, or they'd swallow the
# loop's remaining input.
connected_devices() {
    "$ADB" devices | awk 'NR > 1 && $2 == "device" { print $1 }' | while read -r id; do
        serial=$("$ADB" -s "$id" shell getprop ro.serialno </dev/null 2>/dev/null | tr -d '\r')
        # Some builds (e.g. Android-x86) report no serial; fall back to the adb id (ip:port).
        echo "$id ${serial:-$id}"
    done
}

# --- Discover mode --------------------------------------------------------------------------
if [ "$DISCOVER" -eq 1 ]; then
    echo "Connected devices (adb id / serial / model / Android / BigClock version):"
    connected_devices | while read -r id serial; do
        model=$("$ADB" -s "$id" shell getprop ro.product.model </dev/null 2>/dev/null | tr -d '\r')
        release=$("$ADB" -s "$id" shell getprop ro.build.version.release </dev/null 2>/dev/null | tr -d '\r')
        version=$("$ADB" -s "$id" shell dumpsys package "$PKG" </dev/null 2>/dev/null | sed -n 's/.*versionName=//p' | head -1 | tr -d '\r')
        known=""
        [ -f "$CONF" ] && known=$(awk -v s="$serial" '$1 !~ /^#/ && $2 == s { print " -> " $1 }' "$CONF")
        printf '  %-45s %-20s %-10s Android %-4s %s%s\n' "$id" "$serial" "$model" "$release" "${version:-not installed}" "$known"
    done
    echo
    echo "Wireless debugging services seen on the network:"
    "$ADB" mdns services | sed 1d | sed 's/^/  /'
    exit 0
fi

# --- Read the tablet list -------------------------------------------------------------------
[ -f "$CONF" ] || { echo "Missing $CONF (copy scripts/tablets.conf.example and fill it in; --discover helps)" >&2; exit 1; }

# One "name serial ip" line per wanted tablet (ip may be "-").
TABLETS=$(awk '$1 !~ /^#/ && NF >= 2 { print $1, $2, (NF >= 3 ? $3 : "-") }' "$CONF")
if [ -n "$ONLY" ]; then
    filtered=""
    for name in $ONLY; do
        line=$(echo "$TABLETS" | awk -v n="$name" '$1 == n')
        [ -n "$line" ] || { echo "No tablet named '$name' in $CONF" >&2; exit 1; }
        filtered="$filtered$line
"
    done
    TABLETS=$(printf '%s' "$filtered")
fi
[ -n "$TABLETS" ] || { echo "No tablets listed in $CONF" >&2; exit 1; }

# --- Build ----------------------------------------------------------------------------------
if [ "$BUILD" -eq 1 ]; then
    echo "Building debug APK..."
    (cd "$ROOT" && ./gradlew -q :app:assembleDebug) || { echo "Build failed" >&2; exit 1; }
fi
[ -f "$APK" ] || { echo "No APK at $APK (run without --no-build)" >&2; exit 1; }

# --- Connect --------------------------------------------------------------------------------
# Tablets with a fixed IP get an explicit connect (works when "adb tcpip 5555" is on). Paired
# Wireless debugging tablets are reconnected by adb automatically; we just wait for them.
# (The loop runs in a pipeline subshell, so the wait must be inside it too.)
echo "$TABLETS" | {
    while read -r name serial ip; do
        [ "$ip" = "-" ] && continue
        case "$ip" in *:*) target="$ip" ;; *) target="$ip:5555" ;; esac
        "$ADB" connect "$target" </dev/null >/dev/null 2>&1 &
    done
    wait
}

echo "Waiting up to ${WAIT}s for tablets to connect..."
deadline=$(( $(date +%s) + WAIT ))
while :; do
    DEVICES=$(connected_devices)
    missing=0
    for serial in $(echo "$TABLETS" | awk '{ print $2 }'); do
        echo "$DEVICES" | awk -v s="$serial" '$2 == s { found = 1 } END { exit !found }' || missing=$((missing + 1))
    done
    [ "$missing" -eq 0 ] && break
    [ "$(date +%s)" -ge "$deadline" ] && break
    sleep 2
done

# --- Deploy (all tablets in parallel) -------------------------------------------------------
RESULTS=$(mktemp -d)
trap 'rm -rf "$RESULTS"' EXIT

deploy_one() {
    name="$1"; id="$2"; out="$RESULTS/$name"
    # -r replace, -d allow version downgrade (debug builds), -g grant runtime permissions (location)
    log=$("$ADB" -s "$id" install -r -d -g "$APK" </dev/null 2>&1)
    if echo "$log" | grep -q "INSTALL_FAILED_UPDATE_INCOMPATIBLE"; then
        if [ "$REPLACE" -eq 1 ]; then
            "$ADB" -s "$id" uninstall "$PKG" </dev/null >/dev/null 2>&1
            log=$("$ADB" -s "$id" install -r -d -g "$APK" </dev/null 2>&1)
        else
            echo "FAILED  installed copy is signed with a different key (Google Play or another build); re-run with --replace" > "$out"
            return
        fi
    fi
    if ! echo "$log" | grep -q "^Success"; then
        echo "FAILED  $(echo "$log" | grep -E 'Failure|Error' | head -1)" > "$out"
        return
    fi
    # "Display over other apps", so the overnight update step-back can bring the clock back.
    "$ADB" -s "$id" shell appops set "$PKG" SYSTEM_ALERT_WINDOW allow </dev/null >/dev/null 2>&1
    "$ADB" -s "$id" shell am start -n "$ACTIVITY" </dev/null >/dev/null 2>&1
    version=$("$ADB" -s "$id" shell dumpsys package "$PKG" </dev/null | sed -n 's/.*versionName=//p' | head -1 | tr -d '\r')
    echo "OK      v$version installed and launched" > "$out"
}

echo "$TABLETS" | {
    while read -r name serial ip; do
        id=$(echo "$DEVICES" | awk -v s="$serial" '$2 == s { print $1; exit }')
        if [ -z "$id" ]; then
            where="serial $serial"
            [ "$ip" != "-" ] && where="$where, ip $ip"
            echo "OFFLINE not connected ($where)" > "$RESULTS/$name"
            continue
        fi
        echo "Deploying to $name ($id)..."
        deploy_one "$name" "$id" &
    done
    wait
}

# --- Summary --------------------------------------------------------------------------------
echo
echo "Results:"
failed=0
for name in $(echo "$TABLETS" | awk '{ print $1 }'); do
    line=$(cat "$RESULTS/$name" 2>/dev/null || echo "FAILED  no result")
    printf '  %-12s %s\n' "$name" "$line"
    case "$line" in OK*) ;; *) failed=$((failed + 1)) ;; esac
done
[ "$failed" -eq 0 ] || { echo "$failed tablet(s) not updated."; exit 1; }
