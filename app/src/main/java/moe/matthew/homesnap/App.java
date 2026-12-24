package moe.matthew.homesnap;

import android.app.Application;
import android.content.ComponentName;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.IBinder;
import android.os.SystemClock;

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
    // Shizuku doesn't report a helper that fails to start, so ask again on the first check after this.
    private static final long START_TIMEOUT_MS = 30_000;

    private SharedPreferences prefs;
    private Shizuku.UserServiceArgs helperArgs;
    private long bindRequestedAtMs; // 0 if there is no request to wait for.
    private boolean helperConnected;
    private StateListener stateListener;

    private final ServiceConnection connection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            helperConnected = binder != null && binder.pingBinder();
            onStateChanged();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            helperConnected = false;
            bindRequestedAtMs = 0;
            sync();
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        prefs = getSharedPreferences("homesnap", MODE_PRIVATE);
        helperArgs = new Shizuku.UserServiceArgs(new ComponentName(this, HelperService.class))
                .daemon(true) // Keeps running when ColorOS kills this app.
                .processNameSuffix("helper")
                .version(BuildConfig.VERSION_CODE);

        Shizuku.addBinderReceivedListenerSticky(this::sync);
        Shizuku.addBinderDeadListener(() -> {
            helperConnected = false;
            bindRequestedAtMs = 0;
            onStateChanged();
        });
        Shizuku.addRequestPermissionResultListener((requestCode, grantResult) -> sync());
    }

    boolean isEnabled() {
        return prefs.getBoolean(KEY_ENABLED, false);
    }

    void setEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply();
        if (enabled && isShizukuRunning() && !hasPermission()) {
            Shizuku.requestPermission(0);
        }
        sync();
    }

    boolean isShizukuRunning() {
        return Shizuku.pingBinder();
    }

    boolean hasPermission() {
        return Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
    }

    boolean isHelperConnected() {
        return helperConnected;
    }

    void setStateListener(StateListener listener) {
        stateListener = listener;
    }

    void sync() {
        if (isShizukuRunning() && hasPermission()) {
            if (!isEnabled()) {
                Shizuku.unbindUserService(helperArgs, connection, true);
                helperConnected = false;
                bindRequestedAtMs = 0;
            } else if (!helperConnected && !isHelperStarting()) {
                bindRequestedAtMs = SystemClock.elapsedRealtime();
                Shizuku.bindUserService(helperArgs, connection);
            }
        }
        onStateChanged();
    }

    private boolean isHelperStarting() {
        return bindRequestedAtMs != 0 && SystemClock.elapsedRealtime() - bindRequestedAtMs < START_TIMEOUT_MS;
    }

    private void onStateChanged() {
        if (isEnabled()) {
            HelperCheckJob.schedule(this, helperConnected ? CHECK_WHILE_RUNNING_MS : CHECK_WHILE_WAITING_MS);
        } else {
            HelperCheckJob.cancel(this);
        }
        if (stateListener != null) {
            stateListener.onStateChanged();
        }
    }
}
