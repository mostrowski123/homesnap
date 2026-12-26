package moe.matthew.homesnap;

import android.app.Application;
import android.content.ComponentName;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.Log;

import rikka.shizuku.Shizuku;

/** Keeps the helper running whenever it is switched on and Shizuku is available. */
public final class App extends Application {
    interface StateListener {
        void onStateChanged();
    }

    private static final String KEY_ENABLED = "enabled";
    // Often while waiting, so the helper returns soon after Shizuku does following a reboot.
    private static final long CHECK_WHILE_WAITING_MS = 60_000;
    private static final long CHECK_WHILE_RUNNING_MS = 15 * 60_000;

    private SharedPreferences prefs;
    private Shizuku.UserServiceArgs helperArgs;
    private final HelperRecovery recovery = new HelperRecovery(Shizuku::getBinder,
            () -> Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED);
    private HelperConnection connection;
    private StateListener stateListener;

    // Ignore callbacks belonging to a previous Shizuku server.
    private final class HelperConnection implements ServiceConnection {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            if (this != connection) return;
            recovery.onHelperConnectionChanged(binder != null && binder.pingBinder());
            onStateChanged();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            if (this != connection) return;
            recovery.onHelperConnectionChanged(false);
            // Shizuku removes the old connection from its cache after this callback returns.
            getMainExecutor().execute(() -> {
                if (this == connection && isEnabled()) sync();
            });
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        prefs = getSharedPreferences("homesnap", MODE_PRIVATE);
        helperArgs = new Shizuku.UserServiceArgs(new ComponentName(this, HelperService.class))
                .daemon(true) // Keeps running when ColorOS kills this app.
                .processNameSuffix("helper")
                .version(BuildConfig.VERSION_CODE);

        Shizuku.addBinderReceivedListenerSticky(() -> {
            IBinder binder = Shizuku.getBinder();
            if (binder == null) return;
            if (recovery.onShizukuBinderChanged(binder)) connection = new HelperConnection();
            sync();
        });
        Shizuku.addBinderDeadListener(() -> {
            if (Shizuku.getBinder() != null) return; // A newer server already arrived.
            recovery.onShizukuBinderChanged(null);
            connection = null;
            onStateChanged();
        });
        Shizuku.addRequestPermissionResultListener((requestCode, grantResult) -> sync());
    }

    boolean isEnabled() {
        return prefs.getBoolean(KEY_ENABLED, false);
    }

    void setEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply();
        recovery.onUserToggle(enabled, stateListener != null);
        sync();
    }

    HelperRecovery.Status status() {
        return recovery.status(isEnabled());
    }

    void setStateListener(StateListener listener) {
        stateListener = listener;
        if (listener == null) recovery.onActivityPaused();
    }

    void sync() {
        boolean enabled = isEnabled();
        HelperRecovery.Action action = HelperRecovery.Action.NONE;
        try {
            action = recovery.nextAction(enabled, SystemClock.elapsedRealtime());
            switch (action) {
                case REQUEST_PERMISSION -> Shizuku.requestPermission(0);
                case BIND -> Shizuku.bindUserService(helperArgs, connection);
                case UNBIND -> {
                    Shizuku.unbindUserService(helperArgs, connection, true);
                    recovery.onHelperUnbound();
                }
                case NONE -> { }
            }
        } catch (RuntimeException failure) {
            recovery.onShizukuFailure(action, failure);
            String operation = action == HelperRecovery.Action.NONE ? "permission check" : action.name();
            Log.w("HomeSnap", "Shizuku failed during " + operation, failure);
        }
        onStateChanged();
    }

    private void onStateChanged() {
        if (isEnabled()) {
            boolean running = status() == HelperRecovery.Status.ON;
            HelperCheckJob.schedule(this, running ? CHECK_WHILE_RUNNING_MS : CHECK_WHILE_WAITING_MS);
        } else {
            HelperCheckJob.cancel(this);
        }
        if (stateListener != null) {
            stateListener.onStateChanged();
        }
    }
}
