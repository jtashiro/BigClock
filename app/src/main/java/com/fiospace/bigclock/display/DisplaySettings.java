package com.fiospace.bigclock.display;

import android.content.SharedPreferences;

/**
 * Display preferences (clock face, numerals, colors) and the built-in color palettes.
 * Choosing a palette copies its five colors into the individual color settings; changing any single color afterwards
 * switches the palette to "Custom".
 */
public final class DisplaySettings {
    private DisplaySettings() {}

    public static final String PREF_PALETTE = "palette";
    public static final String PREF_CLOCK_FACE = "clock_face";
    public static final String PREF_NUMERALS = "numerals";

    public static final String PREF_COLOR_BACKGROUND = "color_background";
    public static final String PREF_COLOR_CLOCK = "color_clock";
    public static final String PREF_COLOR_DATE = "color_date";
    public static final String PREF_COLOR_BTC = "color_btc";
    public static final String PREF_COLOR_TEMP = "color_temp";

    public static final String FACE_DIGITAL = "digital";
    public static final String FACE_ANALOG_ROUND = "analog_round";
    public static final String FACE_ANALOG_SQUARE = "analog_square";
    public static final String FACE_ANALOG_RECT = "analog_rect";

    public static final String NUMERALS_ARABIC = "arabic";
    public static final String NUMERALS_ROMAN = "roman";

    public static final String PALETTE_CUSTOM = "custom";

    /** A named set of colors for background, clock, date, BTC price and temperature. */
    public static final class Palette {
        public final String id;
        public final String name;
        public final int background, clock, date, btc, temp;

        Palette(String id, String name, int background, int clock, int date, int btc, int temp) {
            this.id = id;
            this.name = name;
            this.background = background;
            this.clock = clock;
            this.date = date;
            this.btc = btc;
            this.temp = temp;
        }
    }

    /** The original BigClock look: red clock on black, cyan date, Bitcoin orange, white temperature. */
    public static final Palette DEFAULT = new Palette("default", "Default (black)",
            0xFF000000, 0xFFFF0000, 0xFF00FFFF, 0xFFF7931A, 0xFFFFFFFF);

    /** Light palettes: black clock on an off-white background, with three distinct, readable accent colors. */
    public static final Palette[] PALETTES = {
            DEFAULT,
            new Palette("paper", "Paper",
                    0xFFFAF8F2, 0xFF000000, 0xFF1F5FA8, 0xFFC25E00, 0xFF2E7D32),
            new Palette("ivory", "Ivory",
                    0xFFFFFDF5, 0xFF000000, 0xFF8E1B3A, 0xFFB07A00, 0xFF00695C),
            new Palette("linen", "Linen",
                    0xFFFAF0E6, 0xFF000000, 0xFF4B2C83, 0xFFD35400, 0xFF1565C0),
            new Palette("parchment", "Parchment",
                    0xFFF5F0E1, 0xFF000000, 0xFF00796B, 0xFFAD1457, 0xFF5D4037),
            new Palette("porcelain", "Porcelain",
                    0xFFF7F7F4, 0xFF000000, 0xFFC62828, 0xFF283593, 0xFF558B2F),
    };

    /** Colors offered in the per-item color picker. */
    public static final int[] SWATCHES = {
            0xFF000000, 0xFF424242, 0xFF808080, 0xFFD3D3D3, 0xFFFFFFFF, 0xFFFAF8F2,
            0xFFFFFDF5, 0xFFFAF0E6, 0xFFF5F0E1, 0xFFF7F7F4, 0xFFFF0000, 0xFFC62828,
            0xFF8E1B3A, 0xFFAD1457, 0xFFFF00FF, 0xFF4B2C83, 0xFF283593, 0xFF1F5FA8,
            0xFF1565C0, 0xFF00FFFF, 0xFF00796B, 0xFF00695C, 0xFF2E7D32, 0xFF558B2F,
            0xFF00FF00, 0xFFFFFF00, 0xFFB07A00, 0xFFF7931A, 0xFFD35400, 0xFFC25E00,
            0xFF5D4037,
    };

    public static Palette paletteById(String id) {
        for (Palette p : PALETTES) {
            if (p.id.equals(id)) return p;
        }
        return null;
    }

    /** Copies a palette's colors into the individual color settings. */
    public static void applyPalette(SharedPreferences.Editor editor, Palette p) {
        editor.putString(PREF_PALETTE, p.id)
                .putInt(PREF_COLOR_BACKGROUND, p.background)
                .putInt(PREF_COLOR_CLOCK, p.clock)
                .putInt(PREF_COLOR_DATE, p.date)
                .putInt(PREF_COLOR_BTC, p.btc)
                .putInt(PREF_COLOR_TEMP, p.temp);
    }

    public static int defaultColor(String key) {
        switch (key) {
            case PREF_COLOR_BACKGROUND: return DEFAULT.background;
            case PREF_COLOR_CLOCK: return DEFAULT.clock;
            case PREF_COLOR_DATE: return DEFAULT.date;
            case PREF_COLOR_BTC: return DEFAULT.btc;
            case PREF_COLOR_TEMP: return DEFAULT.temp;
            default: return 0xFF000000;
        }
    }

    public static int color(SharedPreferences prefs, String key) {
        return prefs.getInt(key, defaultColor(key));
    }

    public static String clockFace(SharedPreferences prefs) {
        return prefs.getString(PREF_CLOCK_FACE, FACE_DIGITAL);
    }

    public static boolean romanNumerals(SharedPreferences prefs) {
        return NUMERALS_ROMAN.equals(prefs.getString(PREF_NUMERALS, NUMERALS_ARABIC));
    }
}
