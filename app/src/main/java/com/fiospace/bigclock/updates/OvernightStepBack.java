package com.fiospace.bigclock.updates;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.provider.Settings;
import android.util.Log;

import com.fiospace.bigclock.ReturnToClockReceiver;

import java.util.Calendar;

/**
 * Google Play won't auto-update an app that is on screen, and BigClock always is. Once a night,
 * if Play reports an update, BigClock moves to the background for a while so Play's auto-updater
 * can install it, then an alarm brings it back.
 *
 * Coming back from the background needs the "Display over other apps" permission. Without it
 * the step-back is skipped, so the clock is never left hidden.
 */
public final class OvernightStepBack {
    private static final String TAG = "OvernightStepBack";

    /** Local hour at which to step back. */
    public static final int STEP_BACK_HOUR = 3;
    /** How long to stay in the background. */
    public static final int AWAY_MINUTES = 20;

    private static final String PREF_LAST_DAY = "OVERNIGHT_STEP_BACK_DAY";
    /** Set while stepped back; ReturnToClockReceiver only relaunches when it is set. */
    public static final String PREF_STEPPED_BACK = "OVERNIGHT_STEPPED_BACK";

    private OvernightStepBack() {}

    /** Called from the clock tick. Does a fresh update check at most once per night. */
    public static void maybeStepBack(Activity activity, SharedPreferences prefs, AppUpdateHelper updates) {
        Calendar now = Calendar.getInstance();
        if (now.get(Calendar.HOUR_OF_DAY) != STEP_BACK_HOUR) return;
        int today = now.get(Calendar.YEAR) * 1000 + now.get(Calendar.DAY_OF_YEAR);
        if (prefs.getInt(PREF_LAST_DAY, 0) == today) return;
        prefs.edit().putInt(PREF_LAST_DAY, today).apply();

        if (!canReturn(activity)) {
            Log.i(TAG, "Skipping overnight step-back: 'Display over other apps' not allowed");
            return;
        }
        updates.checkForUpdate(false, available -> {
            if (!available || activity.isFinishing()) return;
            Log.i(TAG, "Update available: stepping back for " + AWAY_MINUTES + " minutes");
            prefs.edit().putBoolean(PREF_STEPPED_BACK, true).apply();
            scheduleReturn(activity, AWAY_MINUTES);
            activity.moveTaskToBack(true);
        });
    }

    public static boolean canReturn(Context context) {
        return Settings.canDrawOverlays(context);
    }

    private static void scheduleReturn(Context context, int minutes) {
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        PendingIntent pi = PendingIntent.getBroadcast(context, 0,
                new Intent(context, ReturnToClockReceiver.class).setAction(ReturnToClockReceiver.ACTION_RETURN),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        // Inexact is fine at night and needs no exact-alarm permission.
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,
                System.currentTimeMillis() + minutes * 60_000L, pi);
    }
}
