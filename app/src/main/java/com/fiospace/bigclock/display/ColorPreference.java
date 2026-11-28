package com.fiospace.bigclock.display;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.GridLayout;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.preference.Preference;
import androidx.preference.PreferenceViewHolder;

import com.fiospace.bigclock.R;

/** A preference holding a color (stored as an int), shown as a swatch and picked from a grid of swatches. */
public class ColorPreference extends Preference {
    private int color;

    public ColorPreference(@NonNull Context context, AttributeSet attrs) {
        super(context, attrs);
        setWidgetLayoutResource(R.layout.preference_color_swatch);
    }

    @Override
    protected void onSetInitialValue(Object defaultValue) {
        color = getPersistedInt(DisplaySettings.defaultColor(getKey()));
    }

    public int getColor() {
        return color;
    }

    /** Sets and saves the color without notifying the change listener (used when a whole palette is applied). */
    public void setColor(int newColor) {
        color = newColor;
        persistInt(newColor);
        notifyChanged();
    }

    @Override
    public void onBindViewHolder(@NonNull PreferenceViewHolder holder) {
        super.onBindViewHolder(holder);
        View swatch = holder.findViewById(R.id.colorSwatch);
        if (swatch != null) swatch.setBackground(swatchDrawable(color, false));
    }

    @Override
    protected void onClick() {
        Context context = getContext();
        float density = context.getResources().getDisplayMetrics().density;
        int size = Math.round(44 * density);
        int margin = Math.round(6 * density);

        GridLayout grid = new GridLayout(context);
        grid.setColumnCount(6);
        LinearLayout container = new LinearLayout(context);
        container.setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = Math.round(16 * density);
        container.setPadding(pad, pad, pad, 0);
        container.addView(grid, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        AlertDialog dialog = new AlertDialog.Builder(context)
                .setTitle(getTitle())
                .setView(container)
                .setNegativeButton(android.R.string.cancel, null)
                .create();

        for (int swatchColor : DisplaySettings.SWATCHES) {
            View v = new View(context);
            v.setBackground(swatchDrawable(swatchColor, swatchColor == color));
            v.setContentDescription(String.format("#%06X", swatchColor & 0xFFFFFF));
            v.setOnClickListener(click -> {
                if (callChangeListener(swatchColor)) setColor(swatchColor);
                dialog.dismiss();
            });
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = size;
            lp.height = size;
            lp.setMargins(margin, margin, margin, margin);
            grid.addView(v, lp);
        }
        dialog.show();
    }

    private GradientDrawable swatchDrawable(int fill, boolean selected) {
        float density = getContext().getResources().getDisplayMetrics().density;
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(fill);
        d.setStroke(Math.round((selected ? 4 : 1) * density), selected ? 0xFF2196F3 : Color.GRAY);
        return d;
    }
}
