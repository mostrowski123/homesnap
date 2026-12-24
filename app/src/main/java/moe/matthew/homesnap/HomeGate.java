package moe.matthew.homesnap;

/** Decides what to do from the order tasks come to the front. */
final class HomeGate {
    enum Action { NONE, CANCEL_ANIMATION, RESTORE_HOME }

    static final int ACTIVITY_TYPE_HOME = 2;
    static final int ACTIVITY_TYPE_RECENTS = 3;

    // How long after the cancel ColorOS may take to move recents up. A Find N6 takes 15-32 ms and a
    // realme GT3 up to 133 ms. Any later and it is treated as the user's next gesture.
    static final long RESTORE_WINDOW_MS = 250;

    private boolean lastWasRecents;
    private boolean canceled;
    private long canceledAtMs;

    /**
     * Cancels only when home directly follows recents, so back gestures are left alone. Leaving the
     * recents screen for home looks the same and is canceled too, which made no visible difference.
     */
    synchronized Action onMovedToFront(int activityType, long nowMs) {
        boolean isRecents = activityType == ACTIVITY_TYPE_RECENTS;
        boolean endOfHomeGesture = lastWasRecents && activityType == ACTIVITY_TYPE_HOME;
        boolean pendingRestore = canceled && nowMs - canceledAtMs <= RESTORE_WINDOW_MS;
        canceled = false;

        if (isRecents && pendingRestore) {
            // Not treated as a gesture start, or restoring home would trigger another cancel.
            lastWasRecents = false;
            return Action.RESTORE_HOME;
        }
        lastWasRecents = isRecents;
        return endOfHomeGesture ? Action.CANCEL_ANIMATION : Action.NONE;
    }

    synchronized void onCanceled(long nowMs) {
        canceled = true;
        canceledAtMs = nowMs;
    }
}
