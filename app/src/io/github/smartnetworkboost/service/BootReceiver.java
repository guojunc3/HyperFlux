package io.github.smartnetworkboost.service;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import io.github.smartnetworkboost.core.StateManager;
import io.github.smartnetworkboost.data.Logger;

/**
 * Safe boot restore: reapplies persisted boost policy (via ConfigProvider) without
 * complex network operations. On Android 15+ (targetSdk 36) BOOT_COMPLETED cannot
 * start a foreground service, so a user-tappable recovery notification is shown
 * instead of attempting an illegal start.
 */
public final class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context ctx, Intent intent) {
        String action = intent == null ? "" : intent.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(action)
                && !"android.intent.action.LOCKED_BOOT_COMPLETED".equals(action)
                && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            return;
        }
        Logger.log(ctx, "boot event " + action);
        StateManager sm = null;
        try {
            sm = StateManager.get(ctx);
            sm.restoreOnBoot();
        } catch (Throwable t) {
            Logger.log(ctx, "boot restore error: " + t);
        }
        if (sm == null) return;
        if (Build.VERSION.SDK_INT >= 35) {
            sm.setMonitorStatus(false, "BOOT", "android15_boot_fgs_restricted", 0L);
            if (sm.config().smartEnabled) {
                NotificationHelper.showRecovery(ctx,
                        "开机后需手动恢复后台监测（Android 15+ 限制）", "USER");
            }
            return;
        }
        if (sm.config().smartEnabled) {
            try {
                Intent i = new Intent(ctx, MonitorService.class);
                i.setAction(MonitorService.ACTION_START);
                i.putExtra(MonitorService.EXTRA_ORIGIN, "BOOT");
                ctx.startForegroundService(i);
            } catch (Throwable t) {
                Logger.log(ctx, "boot start foreground service failed: " + t);
                NotificationHelper.showRecovery(ctx, "开机自动恢复监测失败，点击恢复", "USER");
            }
        }
    }
}
