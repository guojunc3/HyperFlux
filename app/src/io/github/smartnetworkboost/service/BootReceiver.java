package io.github.smartnetworkboost.service;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import io.github.smartnetworkboost.core.StateManager;
import io.github.smartnetworkboost.data.Logger;

/** Safe boot restore: no complex network operations during early boot. */
public final class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context ctx, Intent intent) {
        String action = intent == null ? "" : intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)
                || "android.intent.action.LOCKED_BOOT_COMPLETED".equals(action)) {
            Logger.log(ctx, "boot event " + action);
            try {
                StateManager sm = StateManager.get(ctx);
                sm.restoreOnBoot();
            } catch (Throwable t) {
                Logger.log(ctx, "boot restore error: " + t);
            }
            if (sm(ctx).config().smartEnabled) {
                try {
                    ctx.startForegroundService(new Intent(ctx, MonitorService.class));
                } catch (Throwable t) {
                    try { ctx.startService(new Intent(ctx, MonitorService.class)); }
                    catch (Throwable ignored) {}
                }
            }
        }
    }

    private static StateManager sm(Context ctx) { return StateManager.get(ctx); }
}
