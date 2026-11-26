package com.fiospace.bigclock;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;

import androidx.preference.PreferenceManager;

import com.fiospace.bigclock.updates.OvernightStepBack;

/**
 * Brings BigClock back to the front after the overnight step-back: either when the return alarm
 * fires, or as soon as Play finishes installing the update (which also cancels that alarm).
 */
public class ReturnToClockReceiver extends BroadcastReceiver {
    private static final String TAG = "ReturnToClockReceiver";
    public static final String ACTION_RETURN = "com.fiospace.bigclock.action.RETURN_TO_CLOCK";

    @Override
    public void onReceive(Context context, Intent intent) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        if (!prefs.getBoolean(OvernightStepBack.PREF_STEPPED_BACK, false)) return;
        prefs.edit().putBoolean(OvernightStepBack.PREF_STEPPED_BACK, false).apply();

        if (!OvernightStepBack.canReturn(context)) {
            Log.w(TAG, "Can't return to clock: 'Display over other apps' was revoked");
            return;
        }
        Log.i(TAG, "Returning to clock (" + intent.getAction() + ")");

        // Android 15+ only lets an app with "Display over other apps" start an activity from the
        // background while one of its overlay windows is visible, so show a 1px invisible one.
        PendingResult pending = goAsync();
        WindowManager wm = context.getSystemService(WindowManager.class);
        View overlay = new View(context);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(1, 1,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT);
        boolean overlayShown = false;
        try {
            wm.addView(overlay, lp);
            overlayShown = true;
        } catch (RuntimeException e) {
            Log.w(TAG, "Could not show helper overlay", e);
        }

        Handler handler = new Handler(Looper.getMainLooper());
        boolean finalOverlayShown = overlayShown;
        // Give the overlay a moment to become visible before launching.
        handler.postDelayed(() -> {
            try {
                context.startActivity(new Intent(context, MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                                | Intent.FLAG_ACTIVITY_CLEAR_TOP
                                | Intent.FLAG_ACTIVITY_SINGLE_TOP));
            } catch (RuntimeException e) {
                Log.e(TAG, "Could not bring clock back", e);
            }
            handler.postDelayed(() -> {
                if (finalOverlayShown) {
                    try {
                        wm.removeView(overlay);
                    } catch (RuntimeException ignored) {
                    }
                }
                pending.finish();
            }, 1000);
        }, 300);
    }
}
