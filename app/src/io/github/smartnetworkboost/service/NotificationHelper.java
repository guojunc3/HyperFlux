package io.github.smartnetworkboost.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import io.github.smartnetworkboost.R;
import io.github.smartnetworkboost.core.StateManager;
import io.github.smartnetworkboost.ui.MainActivity;

/** All user-visible notifications, including the smart-trigger prompt. */
public final class NotificationHelper {
    public static final String CHANNEL_STATUS = "snb_status";
    public static final String CHANNEL_PROMPT = "snb_prompt";
    public static final String CHANNEL_FAULT = "snb_fault";
    public static final String ACTION_ACCEPT = "io.github.smartnetworkboost.ACCEPT_BOOST";
    public static final String ACTION_DECLINE = "io.github.smartnetworkboost.DECLINE_BOOST";
    public static final String ACTION_STOP = "io.github.smartnetworkboost.STOP_BOOST";
    public static final int ID_STATUS = 1001;
    public static final int ID_PROMPT = 1002;
    public static final int ID_FAULT = 1003;
    public static final int ID_RECOVERY = 1004;
    public static final String EXTRA_ORIGIN = "origin";

    public static void ensureChannels(Context ctx) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        create(nm, CHANNEL_STATUS, "加速运行状态", NotificationManager.IMPORTANCE_LOW);
        create(nm, CHANNEL_PROMPT, "智能加速提醒", NotificationManager.IMPORTANCE_HIGH);
        create(nm, CHANNEL_FAULT, "能力异常通知", NotificationManager.IMPORTANCE_DEFAULT);
    }

    private static void create(NotificationManager nm, String id, String name, int importance) {
        if (nm.getNotificationChannel(id) != null) return;
        NotificationChannel ch = new NotificationChannel(id, name, importance);
        ch.setDescription("Smart NetworkBoost");
        nm.createNotificationChannel(ch);
    }

    private static PendingIntent pi(Context ctx, String action, int req) {
        Intent i = new Intent(ctx, MonitorService.class);
        i.setAction(action);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getService(ctx, req, i, flags);
    }

    private static PendingIntent startPi(Context ctx, String origin, int req) {
        Intent i = new Intent(ctx, MonitorService.class);
        i.setAction(MonitorService.ACTION_START);
        i.putExtra(EXTRA_ORIGIN, origin);
        return PendingIntent.getService(ctx, req, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    public static void showPrompt(Context ctx, String detail) {
        ensureChannels(ctx);
        Notification.Builder b = new Notification.Builder(ctx, CHANNEL_PROMPT)
                .setSmallIcon(R.drawable.ic_stat_boost)
                .setContentTitle("检测到持续高速下载，是否开启多链路加速？")
                .setContentText(detail == null ? "" : detail)
                .setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(ctx, 10,
                        new Intent(ctx, MainActivity.class),
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE))
                .addAction(new Notification.Action.Builder(null, "开启加速", pi(ctx, ACTION_ACCEPT, 11)).build())
                .addAction(new Notification.Action.Builder(null, "暂不开启", pi(ctx, ACTION_DECLINE, 12)).build());
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        nm.notify(ID_PROMPT, b.build());
    }

    public static void cancelPrompt(Context ctx) {
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        nm.cancel(ID_PROMPT);
    }

    public static void showStatus(Context ctx, String title, String text) {
        ensureChannels(ctx);
        Notification.Builder b = new Notification.Builder(ctx, CHANNEL_STATUS)
                .setSmallIcon(R.drawable.ic_stat_boost)
                .setContentTitle(title)
                .setContentText(text)
                .setOngoing(true)
                .setContentIntent(PendingIntent.getActivity(ctx, 20,
                        new Intent(ctx, MainActivity.class),
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE))
                .addAction(new Notification.Action.Builder(null, "关闭加速", pi(ctx, ACTION_STOP, 21)).build());
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        nm.notify(ID_STATUS, b.build());
    }

    public static void cancelStatus(Context ctx) {
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        nm.cancel(ID_STATUS);
    }

    public static void showFault(Context ctx, String reason) {
        ensureChannels(ctx);
        Notification.Builder b = new Notification.Builder(ctx, CHANNEL_FAULT)
                .setSmallIcon(R.drawable.ic_stat_boost)
                .setContentTitle("Smart NetworkBoost 能力异常")
                .setContentText(reason)
                .setAutoCancel(true);
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        nm.notify(ID_FAULT, b.build());
    }

    /** Explicit, user-tappable recovery entry when background monitoring is stopped or restricted. */
    public static void showRecovery(Context ctx, String reason, String origin) {
        ensureChannels(ctx);
        Notification.Builder b = new Notification.Builder(ctx, CHANNEL_FAULT)
                .setSmallIcon(R.drawable.ic_stat_boost)
                .setContentTitle("智能监测未运行")
                .setContentText(reason == null ? "点击恢复后台监测" : reason)
                .setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(ctx, 23,
                        new Intent(ctx, MainActivity.class),
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE))
                .addAction(new Notification.Action.Builder(null, "恢复监测",
                        startPi(ctx, origin == null ? "USER" : origin, 24)).build());
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        nm.notify(ID_RECOVERY, b.build());
    }

    public static void cancelRecovery(Context ctx) {
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) nm.cancel(ID_RECOVERY);
    }
}
