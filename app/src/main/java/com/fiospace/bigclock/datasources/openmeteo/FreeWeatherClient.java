package com.fiospace.bigclock.datasources.openmeteo;

import android.content.Context;
import android.location.Address;
import android.location.Geocoder;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.List;
import java.util.Locale;

/**
 * Key-free weather and postal-code lookups. All methods block, so call them off the main thread.
 *
 * - Current temperature: Open-Meteo (https://open-meteo.com), worldwide, no API key.
 * - Zip/postal code -> lat/lon: Zippopotam.us (https://zippopotam.us), ~60 countries, no API key.
 * - Lat/lon -> nearest zip: the on-device Android Geocoder.
 */
public final class FreeWeatherClient {
    private static final String TAG = "FreeWeatherClient";
    private static final int TIMEOUT_MS = 10_000;

    private FreeWeatherClient() {}

    /** A resolved postal code. */
    public static final class PostalLocation {
        public final String postalCode;
        public final String countryCode;
        public final double latitude;
        public final double longitude;
        public final String placeName;

        public PostalLocation(String postalCode, String countryCode, double latitude, double longitude, String placeName) {
            this.postalCode = postalCode;
            this.countryCode = countryCode;
            this.latitude = latitude;
            this.longitude = longitude;
            this.placeName = placeName;
        }
    }

    /** Returns the current air temperature in °F, or null on failure. */
    public static Double fetchCurrentTemperatureF(double latitude, double longitude) {
        String url = String.format(Locale.US,
                "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f"
                        + "&current=temperature_2m&temperature_unit=fahrenheit",
                latitude, longitude);
        try {
            JSONObject json = new JSONObject(httpGet(url));
            return json.getJSONObject("current").getDouble("temperature_2m");
        } catch (Exception e) {
            Log.e(TAG, "Open-Meteo request failed", e);
            return null;
        }
    }

    /** Resolves a zip/postal code to coordinates, or returns null if it is unknown. */
    public static PostalLocation lookupPostalCode(String postalCode, String countryCode) {
        try {
            String url = "https://api.zippopotam.us/"
                    + URLEncoder.encode(countryCode.toLowerCase(Locale.US), "UTF-8") + "/"
                    + URLEncoder.encode(postalCode, "UTF-8").replace("+", "%20");
            JSONObject json = new JSONObject(httpGet(url));
            JSONArray places = json.getJSONArray("places");
            if (places.length() == 0) return null;
            JSONObject place = places.getJSONObject(0);
            String name = place.optString("place name", "");
            String state = place.optString("state abbreviation", "");
            if (!state.isEmpty()) name = name + ", " + state;
            return new PostalLocation(
                    json.optString("post code", postalCode),
                    countryCode.toUpperCase(Locale.US),
                    Double.parseDouble(place.getString("latitude")),
                    Double.parseDouble(place.getString("longitude")),
                    name);
        } catch (Exception e) {
            Log.e(TAG, "Postal code lookup failed for " + postalCode + " " + countryCode, e);
            return null;
        }
    }

    /** Finds the nearest zip/postal code for a coordinate using the device geocoder, or null. */
    @SuppressWarnings("deprecation") // synchronous API is fine: always called on a background thread
    public static PostalLocation reverseGeocode(Context context, double latitude, double longitude) {
        if (!Geocoder.isPresent()) return null;
        try {
            List<Address> addresses = new Geocoder(context, Locale.getDefault())
                    .getFromLocation(latitude, longitude, 1);
            if (addresses == null || addresses.isEmpty()) return null;
            Address a = addresses.get(0);
            if (a.getPostalCode() == null) return null;
            String name = a.getLocality() != null ? a.getLocality() : "";
            if (a.getAdminArea() != null) name = name.isEmpty() ? a.getAdminArea() : name + ", " + a.getAdminArea();
            return new PostalLocation(a.getPostalCode(), a.getCountryCode(), latitude, longitude, name);
        } catch (IOException | IllegalArgumentException e) {
            Log.w(TAG, "Reverse geocode failed", e);
            return null;
        }
    }

    private static String httpGet(String urlString) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlString).openConnection();
        conn.setConnectTimeout(TIMEOUT_MS);
        conn.setReadTimeout(TIMEOUT_MS);
        conn.setRequestProperty("Accept", "application/json");
        conn.setRequestProperty("User-Agent", "BigClock-Android");
        try {
            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) throw new IOException("HTTP " + code + " for " + urlString);
            StringBuilder sb = new StringBuilder();
            try (BufferedReader in = new BufferedReader(new InputStreamReader(conn.getInputStream(), "UTF-8"))) {
                String line;
                while ((line = in.readLine()) != null) sb.append(line);
            }
            return sb.toString();
        } finally {
            conn.disconnect();
        }
    }
}
