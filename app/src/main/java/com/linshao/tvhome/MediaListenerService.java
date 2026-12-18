package com.linshao.tvhome;

import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/**
 * 通知使用权占位服务：本身不读通知内容，
 * 只是让系统「通知使用权」设置里能给本桌面授权，
 * 授权后 MainActivity 才能通过 MediaSessionManager 读正在播放的媒体标题。
 * 未授权时静默跳过，不影响桌面其他功能。
 */
public class MediaListenerService extends NotificationListenerService {

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        // 不处理通知内容
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        // 不处理通知内容
    }
}
