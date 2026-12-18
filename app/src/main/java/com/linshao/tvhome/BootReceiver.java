package com.linshao.tvhome;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 开机自启：收到 BOOT_COMPLETED 后拉起本桌面（设置里可关，默认开）。
 *
 * 国产电视系统常有自启限制（后台启动拦截、自启动管理名单），
 * 收不到广播或拉不起来时，需在系统设置里允许本应用自启动；
 * 配合无障碍保活（GuardService）可双保险。详见 README。
 */
public class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent != null ? intent.getAction() : null;
        if (!Intent.ACTION_BOOT_COMPLETED.equals(action)
                && !"android.intent.action.QUICKBOOT_POWERON".equals(action)) {
            return;
        }
        if (!Guard.isBootEnabled(context)) return;
        try {
            Guard.launchHome(context);
        } catch (Exception ignored) {
            // 被系统后台启动策略拦截时静默放弃，靠保活/手动打开
        }
    }
}
