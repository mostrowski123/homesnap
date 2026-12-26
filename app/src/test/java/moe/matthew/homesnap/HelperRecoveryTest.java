package moe.matthew.homesnap;

import static moe.matthew.homesnap.HelperRecovery.Action.*;
import static moe.matthew.homesnap.HelperRecovery.Status.*;
import static org.junit.Assert.*;

import android.os.IBinder;

import org.junit.Test;

import java.lang.reflect.Proxy;

public class HelperRecoveryTest {
    private IBinder server = binder(true);
    private boolean authorized = true;
    private int permissionChecks;
    private final HelperRecovery recovery = new HelperRecovery(() -> server, () -> {
        permissionChecks++;
        return authorized;
    });

    // The policy only needs binder identity and liveness. No Android runtime or mocking library.
    private static IBinder binder(boolean alive) {
        return (IBinder) Proxy.newProxyInstance(IBinder.class.getClassLoader(),
                new Class<?>[]{IBinder.class}, (proxy, method, args) -> {
                    if (method.getName().equals("pingBinder")) return alive;
                    throw new AssertionError(method);
                });
    }

    @Test
    public void coldJobBeforeReadyWaitsWithoutCheckingPermission() {
        assertEquals(NONE, recovery.nextAction(true, 100));
        assertEquals(0, permissionChecks);
        assertEquals(WAITING_FOR_SHIZUKU, recovery.status(true));
        recovery.onShizukuBinderChanged(server);
        assertEquals(BIND, recovery.nextAction(true, 101));
        assertEquals(1, permissionChecks);
    }

    @Test
    public void stickyReadyBeforeBroadcastAndRepeatedRequestsOnlyBindOnce() {
        recovery.onShizukuBinderChanged(server);
        assertEquals(BIND, recovery.nextAction(true, 100));
        assertFalse(recovery.onShizukuBinderChanged(server));
        assertEquals(NONE, recovery.nextAction(true, 101));
        recovery.onHelperConnectionChanged(true);
        assertEquals(NONE, recovery.nextAction(true, 60_000));
        assertEquals(ON, recovery.status(true));
    }

    @Test
    public void replacementServerInheritsNeitherConnectedNorStartingState() {
        recovery.onShizukuBinderChanged(server);
        assertEquals(BIND, recovery.nextAction(true, 100));
        recovery.onHelperConnectionChanged(true);
        server = binder(true);
        assertEquals(NONE, recovery.nextAction(true, 101));
        assertEquals(1, permissionChecks);
        assertTrue(recovery.onShizukuBinderChanged(server));
        assertEquals(BIND, recovery.nextAction(true, 102));
        server = binder(true);
        recovery.onShizukuBinderChanged(server);
        assertEquals(BIND, recovery.nextAction(true, 103));
    }

    @Test
    public void deadBinderAndDeathCallbackBlockPermissionChecks() {
        server = binder(false);
        recovery.onShizukuBinderChanged(server);
        assertEquals(NONE, recovery.nextAction(true, 100));
        recovery.onShizukuBinderChanged(null);
        server = binder(true);
        assertEquals(NONE, recovery.nextAction(true, 101));
        assertEquals(0, permissionChecks);
    }

    @Test
    public void replacementDuringPermissionCheckInvalidatesResult() {
        HelperRecovery session = new HelperRecovery(() -> server, () -> {
            server = binder(true);
            return true;
        });
        session.onShizukuBinderChanged(server);
        assertEquals(NONE, session.nextAction(true, 100));
        assertEquals(WAITING_FOR_SHIZUKU, session.status(true));
    }

    @Test
    public void onlyAnExplicitForegroundEnableCanPromptAndOnlyOnce() {
        authorized = false;
        recovery.onShizukuBinderChanged(server);
        assertEquals(NONE, recovery.nextAction(true, 100));
        assertEquals(PERMISSION_REQUIRED, recovery.status(true));
        recovery.onUserToggle(true, true);
        assertEquals(REQUEST_PERMISSION, recovery.nextAction(true, 101));
        assertEquals(NONE, recovery.nextAction(true, 102));
        authorized = true;
        assertEquals(BIND, recovery.nextAction(true, 103));
    }

    @Test
    public void foregroundEnableBeforeAttachmentWaitsForAnActualDenial() {
        authorized = false;
        recovery.onUserToggle(true, true);
        assertEquals(NONE, recovery.nextAction(true, 100));
        assertEquals(0, permissionChecks);
        recovery.onShizukuBinderChanged(server);
        assertEquals(REQUEST_PERMISSION, recovery.nextAction(true, 101));
        assertEquals(NONE, recovery.nextAction(true, 102));
    }

    @Test
    public void permissionPromptCannotOutliveTheActivityOrSwitch() {
        authorized = false;
        recovery.onUserToggle(true, true);
        assertEquals(NONE, recovery.nextAction(true, 100));
        recovery.onActivityPaused();
        recovery.onShizukuBinderChanged(server);
        assertEquals(NONE, recovery.nextAction(true, 101));
        recovery.onUserToggle(true, true);
        recovery.onUserToggle(false, true);
        assertEquals(NONE, recovery.nextAction(false, 102));
        assertEquals(OFF, recovery.status(false));
        recovery.onUserToggle(true, false);
        assertEquals(NONE, recovery.nextAction(true, 103));
    }

    @Test
    public void failedBindPreservesTimeoutAndAllowsLaterRetry() {
        recovery.onShizukuBinderChanged(server);
        assertEquals(BIND, recovery.nextAction(true, 100));
        recovery.onShizukuFailure(BIND, new SecurityException());
        assertEquals(WAITING_FOR_SHIZUKU, recovery.status(true));
        assertEquals(NONE, recovery.nextAction(true, 30_099));
        assertEquals(BIND, recovery.nextAction(true, 30_100));
    }

    @Test
    public void failedStopIsUnconfirmedUntilUnbindSucceeds() {
        recovery.onShizukuBinderChanged(server);
        // A fresh app process may need to stop a daemon from a previous process.
        assertEquals(UNBIND, recovery.nextAction(false, 100));
        recovery.onShizukuFailure(UNBIND, new IllegalStateException("Not an attached client"));
        assertEquals(STOP_UNCONFIRMED, recovery.status(false));
        assertEquals(UNBIND, recovery.nextAction(false, 101));
        recovery.onHelperUnbound();
        assertEquals(OFF, recovery.status(false));
    }

    @Test
    public void wrappedAttachmentFailureCanRecoverWithoutPrompting() {
        HelperRecovery session = new HelperRecovery(() -> server, () -> {
            if (++permissionChecks == 1) {
                throw new RuntimeException(new IllegalStateException("Not an attached client"));
            }
            return authorized;
        });
        session.onShizukuBinderChanged(server);
        session.onUserToggle(true, true);
        RuntimeException failure = assertThrows(RuntimeException.class, () -> session.nextAction(true, 100));
        session.onShizukuFailure(NONE, failure);
        assertEquals(WAITING_FOR_SHIZUKU, session.status(true));
        authorized = false;
        assertEquals(NONE, session.nextAction(true, 101));
        assertEquals(PERMISSION_REQUIRED, session.status(true));
        authorized = true;
        assertEquals(BIND, session.nextAction(true, 102));
    }

    @Test
    public void unrelatedRuntimeFailuresPropagate() {
        NullPointerException bug = new NullPointerException();
        assertSame(bug, assertThrows(NullPointerException.class, () -> recovery.onShizukuFailure(BIND, bug)));
        RuntimeException wrapper = new RuntimeException(new IllegalArgumentException());
        assertSame(wrapper, assertThrows(RuntimeException.class, () -> recovery.onShizukuFailure(NONE, wrapper)));
    }
}
