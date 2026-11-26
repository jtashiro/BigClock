package com.fiospace.bigclock;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.PreferenceManager;

import com.fiospace.bigclock.datasources.openmeteo.FreeWeatherClient;

import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Lets the user keep the zip code detected from device location, or override it with their own.
 */
public class LocationSettingsActivity extends AppCompatActivity {
    public static final String PREF_LOCATION_MODE = "LOCATION_MODE";
    public static final String LOCATION_MODE_DEVICE = "DEVICE";
    public static final String LOCATION_MODE_ZIP = "ZIP";
    public static final String PREF_ZIP_CODE = "ZIP_CODE";
    public static final String PREF_COUNTRY_CODE = "COUNTRY_CODE";
    public static final String PREF_ZIP_LATITUDE = "ZIP_LATITUDE";
    public static final String PREF_ZIP_LONGITUDE = "ZIP_LONGITUDE";
    public static final String PREF_ZIP_PLACE = "ZIP_PLACE";

    // Nearest zip found from device location (written by MainActivity on each device-mode fetch).
    public static final String PREF_DETECTED_ZIP = "DETECTED_ZIP";
    public static final String PREF_DETECTED_COUNTRY = "DETECTED_COUNTRY";
    public static final String PREF_DETECTED_PLACE = "DETECTED_PLACE";

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private SharedPreferences sharedPreferences;
    private RadioGroup locationModeRadioGroup;
    private EditText zipCodeEditText;
    private EditText countryCodeEditText;
    private Button saveLocationButton;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_location_settings);

        sharedPreferences = PreferenceManager.getDefaultSharedPreferences(this);

        locationModeRadioGroup = findViewById(R.id.locationModeRadioGroup);
        RadioButton radioDeviceLocation = findViewById(R.id.radioDeviceLocation);
        RadioButton radioZipCountry = findViewById(R.id.radioZipCountry);
        TextView detectedLocationText = findViewById(R.id.detectedLocationText);
        zipCodeEditText = findViewById(R.id.zipCodeEditText);
        countryCodeEditText = findViewById(R.id.countryCodeEditText);
        saveLocationButton = findViewById(R.id.saveLocationButton);

        String detectedZip = sharedPreferences.getString(PREF_DETECTED_ZIP, "");
        String detectedCountry = sharedPreferences.getString(PREF_DETECTED_COUNTRY, "");
        String detectedPlace = sharedPreferences.getString(PREF_DETECTED_PLACE, "");

        if (detectedZip.isEmpty()) {
            detectedLocationText.setText("Detected: not yet available (needs location permission)");
            radioDeviceLocation.setText("Use device location");
        } else {
            String detected = detectedZip + (detectedPlace.isEmpty() ? "" : " (" + detectedPlace + ")");
            detectedLocationText.setText("Detected: " + detected);
            radioDeviceLocation.setText("Use device location — " + detectedZip);
        }

        boolean overriding = LOCATION_MODE_ZIP.equals(
                sharedPreferences.getString(PREF_LOCATION_MODE, LOCATION_MODE_DEVICE));
        (overriding ? radioZipCountry : radioDeviceLocation).setChecked(true);

        // Pre-fill with the saved override, falling back to the detected zip as a starting point.
        String zip = sharedPreferences.getString(PREF_ZIP_CODE, "");
        String country = sharedPreferences.getString(PREF_COUNTRY_CODE, "");
        if (zip.isEmpty()) {
            zip = detectedZip;
            country = detectedCountry;
        }
        zipCodeEditText.setText(zip);
        countryCodeEditText.setText(country.isEmpty() ? "US" : country);

        updateFieldsEnabled();
        locationModeRadioGroup.setOnCheckedChangeListener((group, checkedId) -> updateFieldsEnabled());
        saveLocationButton.setOnClickListener(v -> saveSettings());
    }

    private void updateFieldsEnabled() {
        boolean useZip = locationModeRadioGroup.getCheckedRadioButtonId() == R.id.radioZipCountry;
        zipCodeEditText.setEnabled(useZip);
        countryCodeEditText.setEnabled(useZip);
    }

    private void saveSettings() {
        boolean useZip = locationModeRadioGroup.getCheckedRadioButtonId() == R.id.radioZipCountry;
        if (!useZip) {
            sharedPreferences.edit().putString(PREF_LOCATION_MODE, LOCATION_MODE_DEVICE).apply();
            finish();
            return;
        }

        String zipCode = zipCodeEditText.getText().toString().trim();
        String countryCode = countryCodeEditText.getText().toString().trim().toUpperCase(Locale.US);
        if (zipCode.isEmpty() || countryCode.length() != 2) {
            Toast.makeText(this, "Enter a zip/postal code and 2-letter country code", Toast.LENGTH_SHORT).show();
            return;
        }

        // Network lookup must stay off the main thread.
        saveLocationButton.setEnabled(false);
        executor.execute(() -> {
            FreeWeatherClient.PostalLocation loc = FreeWeatherClient.lookupPostalCode(zipCode, countryCode);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                saveLocationButton.setEnabled(true);
                if (loc == null) {
                    Toast.makeText(this, "Could not find zip/postal code " + zipCode + " in " + countryCode,
                            Toast.LENGTH_SHORT).show();
                    return;
                }
                sharedPreferences.edit()
                        .putString(PREF_LOCATION_MODE, LOCATION_MODE_ZIP)
                        .putString(PREF_ZIP_CODE, zipCode)
                        .putString(PREF_COUNTRY_CODE, countryCode)
                        .putString(PREF_ZIP_PLACE, loc.placeName)
                        .putFloat(PREF_ZIP_LATITUDE, (float) loc.latitude)
                        .putFloat(PREF_ZIP_LONGITUDE, (float) loc.longitude)
                        .apply();
                Toast.makeText(this, "Using " + zipCode + " (" + loc.placeName + ")", Toast.LENGTH_SHORT).show();
                finish();
            });
        });
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        executor.shutdownNow();
    }
}
