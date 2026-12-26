package moe.matthew.homesnap;

import android.os.IBinder;
import android.os.RemoteException;

import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Decisions shared by the activity, boot, job and recovery broadcast. Called on the main thread. */
final class HelperRecovery {
    enum Action { NONE, REQUEST_PERMISSION, BIND, UNBIND }
    enum Status { OFF, STOP_UNCONFIRMED, WAITING_FOR_SHIZUKU, PERMISSION_REQUIRED, STARTING, ON }

    // Shizuku doesn't report a helper that fails to start. Retry on the next check after this.
    private static final long START_TIMEOUT_MS = 30_000;

    private final Supplier<IBinder> currentBinder;
    private final BooleanSupplier checkPermission;
    private IBinder attachedShizukuBinder;
    private boolean shizukuReady;
    private boolean shizukuPermissionGranted;
    private boolean userRequestedEnable;
    // A daemon can outlive its connection to Shizuku. Only a successful stop clears this.
    private boolean helperMayBeRunning;
    private boolean helperConnected;
    private long bindRequestedAtMs;

    HelperRecovery(Supplier<IBinder> currentBinder, BooleanSupplier checkPermission) {
        this.currentBinder = currentBinder;
        this.checkPermission = checkPermission;
    }

    // A new server cannot inherit the previous server's bind request or helper connection.
    boolean onShizukuBinderChanged(IBinder binder) {
        if (binder == attachedShizukuBinder) return false;
        attachedShizukuBinder = binder;
        shizukuReady = false;
        shizukuPermissionGranted = false;
        onHelperConnectionChanged(false);
        return true;
    }

    private boolean isShizukuAttached() {
        return attachedShizukuBinder != null && attachedShizukuBinder == currentBinder.get()
                && attachedShizukuBinder.pingBinder();
    }

    Status status(boolean enabled) {
        if (!enabled) return helperMayBeRunning ? Status.STOP_UNCONFIRMED : Status.OFF;
        if (!shizukuReady) return Status.WAITING_FOR_SHIZUKU;
        if (!shizukuPermissionGranted) return Status.PERMISSION_REQUIRED;
        return helperConnected ? Status.ON : Status.STARTING;
    }

    void onHelperConnectionChanged(boolean connected) {
        helperConnected = connected;
        if (connected) helperMayBeRunning = true;
        bindRequestedAtMs = 0;
    }

    void onUserToggle(boolean enabled, boolean activityResumed) {
        userRequestedEnable = enabled && activityResumed;
    }

    void onHelperUnbound() {
        helperMayBeRunning = false;
        onHelperConnectionChanged(false);
    }

    void onActivityPaused() {
        userRequestedEnable = false;
    }

    void onShizukuFailure(Action action, RuntimeException failure) {
        if (!isShizukuFailure(failure)) throw failure;
        // A failed call doesn't prove the helper stopped. Preserve the bind timeout too.
        if (action == Action.UNBIND) helperMayBeRunning = true;
        shizukuReady = false;
        shizukuPermissionGranted = false;
        userRequestedEnable = false;
    }

    Action nextAction(boolean enabled, long nowMs) {
        // The SDK publishes its binder before the server has registered this client.
        shizukuReady = false;
        if (!isShizukuAttached()) return Action.NONE;

        shizukuPermissionGranted = checkPermission.getAsBoolean();
        // Permission could have been checked against a server that just disappeared.
        if (!isShizukuAttached()) return Action.NONE;
        shizukuReady = true;

        boolean permissionPromptRequired = userRequestedEnable && enabled && !shizukuPermissionGranted;
        userRequestedEnable = false;
        if (permissionPromptRequired) return Action.REQUEST_PERMISSION;
        if (!shizukuPermissionGranted) return Action.NONE;
        if (!enabled) return Action.UNBIND;

        boolean starting = bindRequestedAtMs != 0 && nowMs - bindRequestedAtMs < START_TIMEOUT_MS;
        if (helperConnected || starting) return Action.NONE;
        bindRequestedAtMs = nowMs;
        helperMayBeRunning = true;
        return Action.BIND;
    }

    private static boolean isShizukuFailure(RuntimeException failure) {
        // AIDL can deliver the server exception directly or wrap it in RuntimeException.
        Throwable cause = failure.getClass() == RuntimeException.class && failure.getCause() != null
                ? failure.getCause() : failure;
        return cause instanceof RemoteException || cause instanceof SecurityException
                || cause instanceof IllegalStateException;
    }
}
