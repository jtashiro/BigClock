package com.fiospace.bigclock;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.preference.PreferenceManager;

import android.Manifest;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.graphics.Paint;
import android.util.TypedValue;
import android.view.Menu;
import android.view.View;
import android.widget.TextView;
import android.view.MenuItem;
import android.view.WindowManager;
import android.widget.Toast;

import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;
import com.google.android.material.textview.MaterialTextView;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.fiospace.bitcoin_price_fetcher.BitcoinPriceFetcher;
import com.fiospace.bigclock.datasources.openmeteo.FreeWeatherClient;
import com.fiospace.bigclock.updates.AppUpdateHelper;
import com.fiospace.bigclock.updates.OvernightStepBack;


public class MainActivity extends AppCompatActivity implements SharedPreferences.OnSharedPreferenceChangeListener  {
    private static final String TAG = "MainActivity";
    private FusedLocationProviderClient fusedLocationClient;
    private Toolbar toolbar;
    private MaterialTextView textViewTime;
    private MaterialTextView textViewDate;
    private MaterialTextView textViewWeather;

    private Handler handler = new Handler();
    private Runnable runnable;
    private boolean showColon = true;

    private Handler weatherUpdateHandler;
    private Runnable weatherUpdateRunnable;
    private Handler marketUpdateHandler;
    private Runnable marketUpdateRunnable;
    private int marketUpdateFrequency = 60000 * 5; // 5 minutes
    private int updateFrequency = 60000 * 60; // Default frequency in milliseconds (1 hour)

    private SharedPreferences sharedPreferences;

    private MaterialTextView textViewBTC;
    private ExecutorService executorService;

    String marketDataSource = "Coinbase";

    private AppUpdateHelper appUpdates;


    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,
                WindowManager.LayoutParams.FLAG_FULLSCREEN);

        // Initialize SharedPreferences
        sharedPreferences = PreferenceManager.getDefaultSharedPreferences(this);
        // Register SharedPreferences change listener
        sharedPreferences.registerOnSharedPreferenceChangeListener(this);

        // Hide the status bar
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,
                WindowManager.LayoutParams.FLAG_FULLSCREEN);

        setContentView(R.layout.activity_main);
        toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        toolbar.setSubtitleTextColor(0xFFFFFFFF);

        // Never pops up Play's update screen on its own: the clock runs unattended, so it shows
        // a tappable hint in the toolbar instead.
        appUpdates = new AppUpdateHelper(this, available -> {
            toolbar.setSubtitle(available ? "Update available \u2014 tap to install" : null);
            toolbar.setOnClickListener(available ? v -> appUpdates.startUpdate() : null);
        });

        // Keep the screen on
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);


        textViewTime = findViewById(R.id.textViewTime);
        textViewDate = findViewById(R.id.textViewDate);
        textViewWeather = findViewById(R.id.textViewWeather);
        textViewBTC = findViewById(R.id.textViewBTC);

        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this);

        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION}, 1);
        }

        executorService = Executors.newSingleThreadExecutor();

        runnable = new Runnable() {
            @Override
            public void run() {
                updateTime();
                handler.postDelayed(this, 1000);
            }
        };
        handler.post(runnable);

        startWeatherUpdates();
        startMarketUpdates();
        //fetchMarketData();
    }

    private void getLocationAndFetchWeather() {
        String locationMode = sharedPreferences.getString(
                LocationSettingsActivity.PREF_LOCATION_MODE, LocationSettingsActivity.LOCATION_MODE_DEVICE);

        if (LocationSettingsActivity.LOCATION_MODE_ZIP.equals(locationMode)
                && sharedPreferences.contains(LocationSettingsActivity.PREF_ZIP_LATITUDE)) {
            // User override: coordinates were resolved from the zip when it was saved.
            double lat = sharedPreferences.getFloat(LocationSettingsActivity.PREF_ZIP_LATITUDE, 0f);
            double lon = sharedPreferences.getFloat(LocationSettingsActivity.PREF_ZIP_LONGITUDE, 0f);
            fetchWeather(lat, lon, false);
            return;
        }

        if (checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        fusedLocationClient.getLastLocation().addOnSuccessListener(location -> {
            if (location != null) {
                fetchWeather(location.getLatitude(), location.getLongitude(), true);
                return;
            }
            // No cached fix (e.g. fresh boot): ask for a current one.
            fusedLocationClient.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, null)
                    .addOnSuccessListener(current -> {
                        if (current != null) {
                            fetchWeather(current.getLatitude(), current.getLongitude(), true);
                        } else {
                            Toast.makeText(MainActivity.this,
                                    "Location not found - set a zip code in Weather Location",
                                    Toast.LENGTH_LONG).show();
                        }
                    });
        });
    }

    /**
     * Fetches the current temperature from Open-Meteo (free, no API key) on a background thread.
     * When the coordinates came from the device, also records the nearest zip code so the
     * settings screen can show it and the user can override it.
     */
    private void fetchWeather(double lat, double lon, boolean fromDevice) {
        Log.i(TAG, "fetchWeather API call");
        runInBackground(() -> {
            if (fromDevice) {
                FreeWeatherClient.PostalLocation nearest = FreeWeatherClient.reverseGeocode(this, lat, lon);
                if (nearest != null) {
                    sharedPreferences.edit()
                            .putString(LocationSettingsActivity.PREF_DETECTED_ZIP, nearest.postalCode)
                            .putString(LocationSettingsActivity.PREF_DETECTED_COUNTRY, nearest.countryCode)
                            .putString(LocationSettingsActivity.PREF_DETECTED_PLACE, nearest.placeName)
                            .apply();
                }
            }
            Double tempF = FreeWeatherClient.fetchCurrentTemperatureF(lat, lon);
            if (tempF == null) {
                Log.e(TAG, "Failed to fetch weather from Open-Meteo");
                return;
            }
            String tempString = getString(R.string.temp, (int) Math.round(tempF));
            runOnUiThread(() -> setBottomRowText(textViewWeather, tempString));
        });
    }

    private void startWeatherUpdates() {
        weatherUpdateHandler = new Handler(Looper.getMainLooper());
        weatherUpdateRunnable = new Runnable() {
            @Override
            public void run() {
                getLocationAndFetchWeather();
                appUpdates.checkForUpdate(false, null);
                weatherUpdateHandler.postDelayed(this, updateFrequency);
            }
        };
        // onResume() does the first fetch; this just schedules the periodic refresh.
        weatherUpdateHandler.postDelayed(weatherUpdateRunnable, updateFrequency);
    }

    private void stopWeatherUpdates() {
        if (weatherUpdateHandler != null && weatherUpdateRunnable != null) {
            weatherUpdateHandler.removeCallbacks(weatherUpdateRunnable);
        }
    }


    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 1 && grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            getLocationAndFetchWeather();
        } else {
            Toast.makeText(this, "Location denied - set a zip code in Weather Location", Toast.LENGTH_LONG).show();
        }
    }

    private void updateTime() {
        String currentDate = new SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(new Date());
        setBottomRowText(textViewDate, currentDate);

        // Format the time to show only hours and minutes
        String currentTime = new SimpleDateFormat(showColon ? "h:mm" : "h mm", Locale.getDefault()).format(new Date());
        textViewTime.setText(currentTime);

        OvernightStepBack.maybeStepBack(this, sharedPreferences, appUpdates);

        // Toggle the colon every second
        showColon = !showColon;
        showColon = true;
    }

    /**
     * Runs work on this screen's background thread. Location and timer callbacks can arrive after Android has already closed this
     * copy of the screen (e.g. it is recreated right after launch), when the executor is shut down: those are dropped, not crashed on.
     */
    private void runInBackground(Runnable work) {
        if (executorService.isShutdown() || isDestroyed()) {
            Log.i(TAG, "Screen closed; skipping background work");
            return;
        }
        try {
            executorService.execute(work);
        } catch (java.util.concurrent.RejectedExecutionException e) {
            Log.i(TAG, "Screen closed; skipping background work");
        }
    }

    /** Sets text on a bottom-row view and re-fits the row only when the text actually changed. */
    private void setBottomRowText(TextView view, String text) {
        if (text.contentEquals(view.getText())) return;
        view.setText(text);
        fitBottomRow();
    }

    /**
     * Gives the date, BTC price and temperature one shared text size: the largest size up to
     * R.dimen.bottom_row_max_text at which all three fit side by side on one line.
     */
    private void fitBottomRow() {
        View row = findViewById(R.id.dateWeatherLayout);
        row.post(() -> {
            TextView[] views = {textViewDate, textViewBTC, textViewWeather};
            float maxPx = getResources().getDimension(R.dimen.bottom_row_max_text);
            float minGapPx = 24 * getResources().getDisplayMetrics().density;
            float available = row.getWidth() - row.getPaddingStart() - row.getPaddingEnd()
                    - minGapPx * (views.length - 1);
            if (available <= 0) return;

            // Text width scales linearly with size, so measure once at a reference size.
            final float refPx = 100f;
            Paint paint = new Paint(textViewDate.getPaint());
            paint.setTextSize(refPx);
            float totalWidth = 0;
            for (TextView v : views) {
                totalWidth += paint.measureText(v.getText().toString());
            }
            float size = totalWidth > 0 ? Math.min(maxPx, refPx * available / totalWidth) : maxPx;
            for (TextView v : views) {
                v.setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
            }
        });
    }

    /**
     * async calls to get market prices
     */
    private void startMarketUpdates() {
        marketUpdateHandler = new Handler(Looper.getMainLooper());
        marketUpdateRunnable = new Runnable() {
            @Override
            public void run() {
                fetchMarketData();
                marketUpdateHandler.postDelayed(this, marketUpdateFrequency);
            }
        };
        marketUpdateHandler.post(marketUpdateRunnable);
    }

    private void stopMarketUpdates() {
        if (marketUpdateHandler != null && marketUpdateRunnable != null) {
            marketUpdateHandler.removeCallbacks(marketUpdateRunnable);
        }
    }

    private void fetchMarketData() {
        runInBackground(() -> {
            try {
                /**/
                //String marketDataSource = "Coinbase";
                String formattedPrice = BitcoinPriceFetcher.getPrice(marketDataSource);
                Log.i(TAG,marketDataSource + " BTC Price: " + formattedPrice);
                runOnUiThread(() -> setBottomRowText(textViewBTC, formattedPrice));

                /**
                Log.i(TAG, "fetchMarketData() API call.");

                URL url = new URL("https://api.coinbase.com/v2/prices/spot?currency=USD");
                HttpURLConnection urlConnection = (HttpURLConnection) url.openConnection();
                try {
                    BufferedReader in = new BufferedReader(new InputStreamReader(urlConnection.getInputStream()));
                    StringBuilder response = new StringBuilder();
                    String inputLine;
                    while ((inputLine = in.readLine()) != null) {
                        response.append(inputLine);
                    }
                    in.close();
                    String result = response.toString();
                    JSONObject jsonObject = new JSONObject(result);
                    double btcPrice = jsonObject.getJSONObject("data").getDouble("amount");
                    NumberFormat currencyFormat = NumberFormat.getCurrencyInstance(Locale.US);
                    currencyFormat.setMaximumFractionDigits(0);
                    String formattedPrice = currencyFormat.format(btcPrice);
                    runOnUiThread(() -> textViewBTC.setText(formattedPrice));
                    Log.i(TAG, "BTC Price: " + formattedPrice);
                } finally {
                    urlConnection.disconnect();
                }
                 **/
            } catch (Exception e) {
                e.printStackTrace();
                Log.e(TAG, e.getMessage());
            }
        });
    }



    @Override
    protected void onDestroy() {
        super.onDestroy();
        stopWeatherUpdates();
        stopMarketUpdates();
        executorService.shutdown();
        handler.removeCallbacks(runnable);
        sharedPreferences.unregisterOnSharedPreferenceChangeListener(this);

    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        Log.d("MainActivity", "onCreateOptionsMenu called");

        getMenuInflater().inflate(R.menu.main_menu, menu);

        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        Log.d("MainActivity", "onOptionsItemSelected called with item id: " + item.getItemId());

        if (item.getItemId() == R.id.action_location_settings) {
            Intent intent = new Intent(this, LocationSettingsActivity.class);
            startActivity(intent);
            return true;
        }

        if (item.getItemId() == R.id.action_check_update) {
            appUpdates.checkForUpdate(true, available -> {
                if (available) appUpdates.startUpdate();
            });
            return true;
        }

        if (item.getItemId() == R.id.action_allow_overnight_updates) {
            if (OvernightStepBack.canReturn(this)) {
                Toast.makeText(this, "Overnight updates are allowed", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, "Turn on \"Allow display over other apps\" for BigClock",
                        Toast.LENGTH_LONG).show();
                OvernightStepBack.openPermissionSettings(this);
            }
            return true;
        }

        return super.onOptionsItemSelected(item);
    }

    @Override
    protected void onResume() {
        Log.i(TAG,"onResume():" );

        super.onResume();
        // Back in front (by alarm, after an update, or by hand): no pending return needed.
        sharedPreferences.edit().putBoolean(OvernightStepBack.PREF_STEPPED_BACK, false).apply();
        getLocationAndFetchWeather();
        appUpdates.checkForUpdate(false, null);
        askForOvernightUpdatesOnce();
    }

    /**
     * Overnight updates are on by default, but on Android 10+ they need "Display over other apps", which only the user (or adb)
     * can grant. Ask for it once; afterwards it stays available from the menu ("Allow overnight updates").
     */
    private void askForOvernightUpdatesOnce() {
        if (OvernightStepBack.canReturn(this)
                || sharedPreferences.getBoolean(OvernightStepBack.PREF_PERMISSION_ASKED, false)) {
            return;
        }
        sharedPreferences.edit().putBoolean(OvernightStepBack.PREF_PERMISSION_ASKED, true).apply();
        new AlertDialog.Builder(this)
                .setTitle("Allow overnight updates?")
                .setMessage("Google Play won't update BigClock while it is on screen. When an update is available, BigClock "
                        + "steps aside for about 20 minutes around 3 AM so Play can install it, then comes back.\n\n"
                        + "To come back by itself, BigClock needs \"Display over other apps\". On the next screen, turn it on "
                        + "for BigClock.")
                .setPositiveButton("Allow", (d, w) -> OvernightStepBack.openPermissionSettings(this))
                .setNegativeButton("Not now", null)
                .show();
    }

    @Override
    protected void onPause() {
        Log.i(TAG,"onPause():");

        super.onPause();
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences sharedPreferences, String key) {
        Log.i(TAG,"key:" + key);
    }
}
