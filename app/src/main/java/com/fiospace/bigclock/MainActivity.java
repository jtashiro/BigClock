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
import android.graphics.Typeface;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;
import android.widget.Space;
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
import com.fiospace.bigclock.display.AnalogClockView;
import com.fiospace.bigclock.display.DisplaySettings;
import com.fiospace.bigclock.display.DisplaySettingsActivity;
import com.fiospace.bigclock.updates.AppUpdateHelper;
import com.fiospace.bigclock.updates.OvernightStepBack;


public class MainActivity extends AppCompatActivity implements SharedPreferences.OnSharedPreferenceChangeListener  {
    private static final String TAG = "MainActivity";
    private FusedLocationProviderClient fusedLocationClient;
    private Toolbar toolbar;
    private MaterialTextView textViewTime;
    private MaterialTextView textViewDate;
    /** Day of the week, shown on its own only in the corner layout (otherwise it is part of textViewDate). */
    private MaterialTextView textViewDay;
    /** "BTC" label above the price, shown only in the corner layout. */
    private MaterialTextView textViewTicker;
    /** Ticker label size relative to the other corner text. */
    private static final float TICKER_SCALE = 0.45f;
    private MaterialTextView textViewWeather;
    private AnalogClockView analogClock;
    /** True when day, date, temperature and price sit in the four corners around a round or square face. */
    private boolean infoInCorners;
    /** Bottom-row text size cap: 1.0 for the digital clock, smaller for analog faces so the face gets more room. */
    private float bottomRowScale = 1f;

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
        textViewDay = new MaterialTextView(this);
        textViewDay.setIncludeFontPadding(false);
        textViewDay.setMaxLines(1);
        textViewTicker = new MaterialTextView(this);
        textViewTicker.setIncludeFontPadding(false);
        textViewTicker.setMaxLines(1);
        textViewTicker.setText("BTC");
        textViewWeather = findViewById(R.id.textViewWeather);
        textViewBTC = findViewById(R.id.textViewBTC);
        analogClock = findViewById(R.id.analogClock);
        // Re-fit the info text when the screen size changes (first layout, rotation, split screen).
        findViewById(R.id.rootLayout).addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol || b - t != ob - ot) fitInfoText();
        });
        applyDisplaySettings();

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
        setBottomRowText(textViewDate, formatDate());
        if (infoInCorners) setBottomRowText(textViewDay, formatDay());

        // Format the time to show only hours and minutes
        String currentTime = new SimpleDateFormat(showColon ? "h:mm" : "h mm", Locale.getDefault()).format(new Date());
        textViewTime.setText(currentTime);
        if (analogClock.getVisibility() == View.VISIBLE) analogClock.invalidate();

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

    /** The date: with the day in front, except in the corner layout where the day has its own corner. */
    private String formatDate() {
        return new SimpleDateFormat(infoInCorners ? "MMM d" : "EEE, MMM d", Locale.getDefault()).format(new Date());
    }

    private String formatDay() {
        return new SimpleDateFormat("EEEE", Locale.getDefault()).format(new Date());
    }

    /** Sets text on a date/price/temperature view and re-fits the text only when it actually changed. */
    private void setBottomRowText(TextView view, String text) {
        if (text.contentEquals(view.getText())) return;
        view.setText(text);
        fitInfoText();
    }

    private void fitInfoText() {
        if (infoInCorners) fitCorners(); else fitBottomRow();
    }

    private TextView[] infoViews() {
        return new TextView[]{textViewDay, textViewDate, textViewBTC, textViewWeather};
    }

    /**
     * Puts the info either in the row along the bottom, or in the four corners around the clock: day upper left,
     * date lower left, temperature upper right, price (with a "BTC" label above it) lower right. The views are moved, not copied, so updates need
     * no knowledge of where they are.
     */
    private void arrangeInfo(boolean corners) {
        infoInCorners = corners;
        ViewGroup row = findViewById(R.id.dateWeatherLayout);
        ViewGroup left = findViewById(R.id.leftInfoColumn);
        ViewGroup right = findViewById(R.id.rightInfoColumn);
        for (TextView v : infoViews()) {
            if (v.getParent() != null) ((ViewGroup) v.getParent()).removeView(v);
        }
        if (textViewTicker.getParent() != null) ((ViewGroup) textViewTicker.getParent()).removeView(textViewTicker);
        row.removeAllViews();
        left.removeAllViews();
        right.removeAllViews();
        if (corners) {
            left.addView(textViewDay, wrap());
            left.addView(new Space(this), new LinearLayout.LayoutParams(0, 0, 1f));
            left.addView(textViewDate, wrap());
            right.addView(textViewWeather, wrap());
            right.addView(new Space(this), new LinearLayout.LayoutParams(0, 0, 1f));
            right.addView(textViewTicker, wrap());
            right.addView(textViewBTC, wrap());
        } else {
            row.addView(textViewDate, wrap());
            row.addView(new Space(this), new LinearLayout.LayoutParams(0, 0, 1f));
            row.addView(textViewBTC, wrap());
            row.addView(new Space(this), new LinearLayout.LayoutParams(0, 0, 1f));
            row.addView(textViewWeather, wrap());
        }
        row.setVisibility(corners ? View.GONE : View.VISIBLE);
        left.setVisibility(corners ? View.VISIBLE : View.GONE);
        right.setVisibility(corners ? View.VISIBLE : View.GONE);

        // With the info in the corners, the face can run all the way to the bottom of the screen.
        RelativeLayout.LayoutParams lp = (RelativeLayout.LayoutParams) analogClock.getLayoutParams();
        if (corners) {
            lp.removeRule(RelativeLayout.ABOVE);
            lp.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM);
        } else {
            lp.removeRule(RelativeLayout.ALIGN_PARENT_BOTTOM);
            lp.addRule(RelativeLayout.ABOVE, R.id.dateWeatherLayout);
        }
        analogClock.setLayoutParams(lp);

        textViewDate.setText(formatDate());
        textViewDay.setText(formatDay());
    }

    private static LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    /**
     * Corner layout: one shared text size for all four items, the largest (up to R.dimen.bottom_row_max_text) at
     * which each corner's text stays clear of the face. Text clears it either by fitting in the strip beside the face
     * (landscape) or in the strip above/below it (portrait), whichever allows the bigger text.
     */
    private void fitCorners() {
        View root = findViewById(R.id.rootLayout);
        root.post(() -> {
            if (!infoInCorners || root.getWidth() == 0) return;
            float density = getResources().getDisplayMetrics().density;
            View left = findViewById(R.id.leftInfoColumn);
            float edgePad = left.getPaddingStart();
            float gap = 8 * density;

            // The clock view runs from below the toolbar to the bottom of the screen, full width.
            float areaW = root.getWidth();
            float areaH = root.getHeight() - toolbar.getHeight();
            float face = AnalogClockView.compactFaceSize(
                    areaW - analogClock.getPaddingLeft() - analogClock.getPaddingRight(),
                    areaH - analogClock.getPaddingTop() - analogClock.getPaddingBottom());
            float sideStrip = (areaW - face) / 2f - edgePad - gap;
            float topStrip = (areaH - face) / 2f - gap;

            // Text scales linearly with size, so measure once at a reference size.
            final float refPx = 100f;
            Paint paint = new Paint(textViewDate.getPaint());
            paint.setTextSize(refPx);
            float widest = 0;
            for (TextView v : infoViews()) {
                widest = Math.max(widest, paint.measureText(v.getText().toString()));
            }
            if (widest <= 0) return;
            Paint.FontMetrics fm = paint.getFontMetrics();
            float lineHeight = fm.descent - fm.ascent;

            float besideSize = sideStrip > 0 ? refPx * sideStrip / widest : 0;
            // Above/below the face: limited by the strip's height and by half the width.
            float halfWidth = areaW / 2f - edgePad - gap;
            // The lower-right corner stacks the ticker label on the price, so it needs the most height.
            float cornerHeight = lineHeight * (1f + TICKER_SCALE);
            float aboveSize = topStrip > 0 ? Math.min(refPx * topStrip / cornerHeight, refPx * halfWidth / widest) : 0;
            float maxPx = getResources().getDimension(R.dimen.bottom_row_max_text);
            float size = Math.min(maxPx, Math.max(besideSize, aboveSize));
            if (size <= 0) return;
            for (TextView v : infoViews()) {
                v.setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
            }
            textViewTicker.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * TICKER_SCALE);
        });
    }

    /**
     * Gives the date, BTC price and temperature one shared text size: the largest size up to
     * R.dimen.bottom_row_max_text (scaled down for analog faces) at which all three fit side by side on one line.
     */
    private void fitBottomRow() {
        View row = findViewById(R.id.dateWeatherLayout);
        row.post(() -> {
            TextView[] views = {textViewDate, textViewBTC, textViewWeather};
            float maxPx = getResources().getDimension(R.dimen.bottom_row_max_text) * bottomRowScale;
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

        if (item.getItemId() == R.id.action_display_settings) {
            startActivity(new Intent(this, DisplaySettingsActivity.class));
            return true;
        }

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
        applyDisplaySettings();
        getLocationAndFetchWeather();
        appUpdates.checkForUpdate(false, null);
        askForOvernightUpdatesOnce();
    }

    /** Applies the clock face, numerals and colors chosen in Display settings. */
    private void applyDisplaySettings() {
        int background = DisplaySettings.color(sharedPreferences, DisplaySettings.PREF_COLOR_BACKGROUND);
        int clock = DisplaySettings.color(sharedPreferences, DisplaySettings.PREF_COLOR_CLOCK);
        int date = DisplaySettings.color(sharedPreferences, DisplaySettings.PREF_COLOR_DATE);

        findViewById(R.id.rootLayout).setBackgroundColor(background);
        toolbar.setBackgroundColor(background);
        toolbar.setTitleTextColor(clock);
        toolbar.setSubtitleTextColor(clock);
        if (toolbar.getOverflowIcon() != null) toolbar.getOverflowIcon().setTint(clock);

        textViewTime.setTextColor(clock);
        textViewDate.setTextColor(date);
        textViewDay.setTextColor(date);
        textViewBTC.setTextColor(DisplaySettings.color(sharedPreferences, DisplaySettings.PREF_COLOR_BTC));
        textViewTicker.setTextColor(DisplaySettings.color(sharedPreferences, DisplaySettings.PREF_COLOR_BTC));
        textViewWeather.setTextColor(DisplaySettings.color(sharedPreferences, DisplaySettings.PREF_COLOR_TEMP));

        String face = DisplaySettings.clockFace(sharedPreferences);
        boolean analog = !DisplaySettings.FACE_DIGITAL.equals(face);
        textViewTime.setVisibility(analog ? View.INVISIBLE : View.VISIBLE);
        analogClock.setVisibility(analog ? View.VISIBLE : View.GONE);
        int shape = DisplaySettings.FACE_ANALOG_RECT.equals(face) ? AnalogClockView.SHAPE_RECT
                : DisplaySettings.FACE_ANALOG_SQUARE.equals(face) ? AnalogClockView.SHAPE_SQUARE
                : AnalogClockView.SHAPE_ROUND;
        analogClock.configure(shape, DisplaySettings.romanNumerals(sharedPreferences), clock, date);

        // Analog faces get the room: bold, shorter info text, and round/square faces spread it into the corners.
        Typeface typeface = analog ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT;
        for (TextView v : infoViews()) {
            v.setTypeface(typeface);
        }
        textViewTicker.setTypeface(typeface);
        bottomRowScale = analog ? 0.6f : 1f;
        arrangeInfo(analog && shape != AnalogClockView.SHAPE_RECT);
        fitInfoText();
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
