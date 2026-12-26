package moe.matthew.homesnap;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** A sender with DUMP (for example Tasker or ADB) can wake HomeSnap without opening its UI. */
public final class RecoveryReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String recoveryAction = context.getPackageName() + ".RECOVER";
        if (!recoveryAction.equals(intent.getAction())) return;

        App app = (App) context.getApplicationContext();
        if (app.isEnabled()) app.sync();
    }
}
