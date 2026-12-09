package com.blackshark.controller;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

/**
 * 前台服务：让「鼠标模式」在后台持续运行（无障碍服务负责实际的手柄输入与屏幕注入）。
 */
public class GamepadMouseService extends Service {

    public static final String ACTION_STOP = "com.blackshark.controller.action.STOP";

    private static final String CHANNEL_ID = "mouse_mode";
    private static final int NOTIFICATION_ID = 1001;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        startInForeground();
        Prefs.setMouseEnabled(this, true);
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        Prefs.setMouseEnabled(this, false);
        CursorAccessibilityService svc = CursorAccessibilityService.getInstance();
        if (svc != null) {
            svc.hideCursor();
        }
        super.onDestroy();
    }

    private void startInForeground() {
        Intent stopIntent = new Intent(this, GamepadMouseService.class).setAction(ACTION_STOP);
        PendingIntent stopPending = PendingIntent.getService(this, 1, stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder builder = new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("鼠标模式已开启")
                .setContentText("用摇杆移动光标，按 LB 回到主屏幕。")
                .setColor(getColor(R.color.accent))
                .setOngoing(true)
                .setShowWhen(false)
                .addAction(new Notification.Action.Builder(null, "关闭", stopPending).build());
        Notification notification = builder.build();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    private void createChannel() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID, "手柄鼠标", NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("显示鼠标模式是否正在运行");
        nm.createNotificationChannel(channel);
    }
}
