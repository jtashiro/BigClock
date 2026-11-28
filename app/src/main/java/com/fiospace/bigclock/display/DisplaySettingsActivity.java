package com.fiospace.bigclock.display;

import android.os.Bundle;
import android.view.View;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;

import com.fiospace.bigclock.R;

/** Settings for the clock face (digital / analog round / analog rectangle), numerals and colors. */
public class DisplaySettingsActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState == null) {
            getSupportFragmentManager().beginTransaction()
                    .replace(android.R.id.content, new DisplaySettingsFragment())
                    .commit();
        }
        // Keep the list clear of the status and navigation bars (the app draws edge to edge).
        View content = findViewById(android.R.id.content);
        ViewCompat.setOnApplyWindowInsetsListener(content, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return WindowInsetsCompat.CONSUMED;
        });
    }

    public static class DisplaySettingsFragment extends PreferenceFragmentCompat {
        private static final String[] COLOR_KEYS = {
                DisplaySettings.PREF_COLOR_BACKGROUND, DisplaySettings.PREF_COLOR_CLOCK, DisplaySettings.PREF_COLOR_DATE,
                DisplaySettings.PREF_COLOR_BTC, DisplaySettings.PREF_COLOR_TEMP,
        };

        private ListPreference palette;

        @Override
        public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
            setPreferencesFromResource(R.xml.display_preferences, rootKey);

            // Palette list comes from DisplaySettings.PALETTES, plus "Custom" once any single color is changed.
            palette = findPreference(DisplaySettings.PREF_PALETTE);
            int n = DisplaySettings.PALETTES.length;
            CharSequence[] names = new CharSequence[n + 1];
            CharSequence[] ids = new CharSequence[n + 1];
            for (int i = 0; i < n; i++) {
                names[i] = DisplaySettings.PALETTES[i].name;
                ids[i] = DisplaySettings.PALETTES[i].id;
            }
            names[n] = "Custom";
            ids[n] = DisplaySettings.PALETTE_CUSTOM;
            palette.setEntries(names);
            palette.setEntryValues(ids);
            palette.setOnPreferenceChangeListener((pref, value) -> {
                DisplaySettings.Palette p = DisplaySettings.paletteById((String) value);
                if (p != null) {
                    colorPref(DisplaySettings.PREF_COLOR_BACKGROUND).setColor(p.background);
                    colorPref(DisplaySettings.PREF_COLOR_CLOCK).setColor(p.clock);
                    colorPref(DisplaySettings.PREF_COLOR_DATE).setColor(p.date);
                    colorPref(DisplaySettings.PREF_COLOR_BTC).setColor(p.btc);
                    colorPref(DisplaySettings.PREF_COLOR_TEMP).setColor(p.temp);
                }
                return true;
            });

            for (String key : COLOR_KEYS) {
                colorPref(key).setOnPreferenceChangeListener((pref, value) -> {
                    palette.setValue(DisplaySettings.PALETTE_CUSTOM);
                    return true;
                });
            }

            // Numerals only apply to the analog faces.
            ListPreference face = findPreference(DisplaySettings.PREF_CLOCK_FACE);
            Preference numerals = findPreference(DisplaySettings.PREF_NUMERALS);
            numerals.setEnabled(!DisplaySettings.FACE_DIGITAL.equals(face.getValue()));
            face.setOnPreferenceChangeListener((pref, value) -> {
                numerals.setEnabled(!DisplaySettings.FACE_DIGITAL.equals(value));
                return true;
            });
        }

        private ColorPreference colorPref(String key) {
            return findPreference(key);
        }
    }
}
