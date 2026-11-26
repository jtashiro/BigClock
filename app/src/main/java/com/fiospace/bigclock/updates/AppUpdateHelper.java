package com.fiospace.bigclock.updates;

import android.util.Log;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.IntentSenderRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.play.core.appupdate.AppUpdateInfo;
import com.google.android.play.core.appupdate.AppUpdateManager;
import com.google.android.play.core.appupdate.AppUpdateManagerFactory;
import com.google.android.play.core.appupdate.AppUpdateOptions;
import com.google.android.play.core.install.model.AppUpdateType;
import com.google.android.play.core.install.model.UpdateAvailability;

/**
 * Google Play in-app updates. BigClock runs unattended, so it never opens the update screen by
 * itself: it reports availability (MainActivity shows a tappable toolbar hint) and starts Play's
 * update flow only when someone asks for it.
 *
 * Only works when the app was installed from Google Play; debug/adb installs just log a failure.
 */
public class AppUpdateHelper {
    private static final String TAG = "AppUpdateHelper";

    public interface Listener {
        void onUpdateAvailabilityChanged(boolean available);
    }

    private final AppCompatActivity activity;
    private final AppUpdateManager manager;
    private final ActivityResultLauncher<IntentSenderRequest> launcher;
    private final Listener listener;
    private boolean updateAvailable;

    /** Must be constructed in onCreate(), before the activity is started. */
    public AppUpdateHelper(AppCompatActivity activity, Listener listener) {
        this.activity = activity;
        this.listener = listener;
        this.manager = AppUpdateManagerFactory.create(activity);
        this.launcher = activity.registerForActivityResult(
                new ActivityResultContracts.StartIntentSenderForResult(),
                result -> Log.i(TAG, "Update flow finished with result " + result.getResultCode()));
    }

    public boolean isUpdateAvailable() {
        return updateAvailable;
    }

    /**
     * Asks Play whether a newer version exists. {@code onResult} (may be null) receives the answer.
     * If an update the user already started was interrupted, it is resumed.
     */
    public void checkForUpdate(boolean userRequested, java.util.function.Consumer<Boolean> onResult) {
        manager.getAppUpdateInfo()
                .addOnSuccessListener(info -> {
                    if (info.updateAvailability() == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS) {
                        startFlow(info);
                        return;
                    }
                    setAvailable(info.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE
                            && info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE));
                    if (userRequested && !updateAvailable) {
                        Toast.makeText(activity, "BigClock is up to date", Toast.LENGTH_SHORT).show();
                    }
                    if (onResult != null) onResult.accept(updateAvailable);
                })
                .addOnFailureListener(e -> {
                    Log.w(TAG, "Update check failed (only works for Google Play installs)", e);
                    if (userRequested) {
                        Toast.makeText(activity, "Update check needs a Google Play install",
                                Toast.LENGTH_SHORT).show();
                    }
                    if (onResult != null) onResult.accept(false);
                });
    }

    /** Opens Play's full-screen update flow. Fetches fresh info, since each AppUpdateInfo is single-use. */
    public void startUpdate() {
        manager.getAppUpdateInfo()
                .addOnSuccessListener(info -> {
                    if (info.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE
                            || info.updateAvailability() == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS) {
                        startFlow(info);
                    } else {
                        setAvailable(false);
                    }
                })
                .addOnFailureListener(e -> Log.w(TAG, "Could not start update", e));
    }

    private void startFlow(AppUpdateInfo info) {
        manager.startUpdateFlowForResult(info, launcher,
                AppUpdateOptions.newBuilder(AppUpdateType.IMMEDIATE).build());
    }

    private void setAvailable(boolean available) {
        if (available != updateAvailable) {
            updateAvailable = available;
            listener.onUpdateAvailabilityChanged(available);
        }
    }
}
