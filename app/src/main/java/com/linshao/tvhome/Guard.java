package com.linshao.tvhome;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ResolveInfo;
import android.provider.Settings;

import java.util.ArrayList;
import java.util.List;

/**
 * 无障碍保活（guard 模式）与开机自启的共享配置。
 *
 * guard 原理：独立的无障碍服务 GuardService 只监听窗口状态变化
 * （TYPE_WINDOW_STATE_CHANGED），发现系统桌面成为前台并停留约
 * 600ms 后，自动拉起本桌面。适用于灵控等系统不让第三方桌面
 * 设为默认、按主页键总回原桌面的电视。
 *
 * 与手机遥控的 RemoteKeysService 分开成两个无障碍服务：遥控注入
 * 需要读取窗口内容找焦点节点，guard 不需要——guard 的服务配置
 * 不声明读取窗口内容，只看前台窗口属于哪个包名。只想用保活的
 * 人不必授予读屏权限；两个开关在设置里分别控制。
 *
 * 默认关闭，用户手动开启。临时停用 10 分钟、触发冷却与连续触发
 * 自动退避都在 GuardService 里实现。
 */
final class Guard {

    static final String KEY_GUARD_ENABLED = "guard_enabled";
    static final String KEY_GUARD_PAUSE_UNTIL = "guard_pause_until";
    static final String KEY_GUARD_LAUNCHERS = "guard_launchers";
    static final String KEY_BOOT_ENABLED = "boot_autostart";

    static final long PAUSE_MS = 10L * 60L * 1000L;

    /**
     * 默认系统桌面包名清单。灵控桌面本体包名未经真机确认，列了
     * TCL 常见的几个候选；另外 GuardService 还会动态把系统当前
     * 默认 HOME 的包名也算作系统桌面（见 defaultHomePackage），
     * 清单没覆盖到时靠它兜底。清单可在设置里查看/增删。
     */
    static final String[] DEFAULT_LAUNCHERS = {
            "com.tcl.launcher",
            "com.tcl.android.launcher",
            "com.google.android.tvlauncher",
            "com.google.android.apps.tv.launcherx",
            "com.google.android.leanbacklauncher",
            "com.android.launcher3",
            "com.amazon.tv.launcher",
            "com.mitv.tvhome",
    };

    private Guard() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(MainActivity.PREFS,
                Context.MODE_PRIVATE);
    }

    static boolean isGuardEnabled(Context context) {
        return prefs(context).getBoolean(KEY_GUARD_ENABLED, false);
    }

    static void setGuardEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_GUARD_ENABLED, enabled).apply();
    }

    /** 开机自启默认开（本应用是桌面，开机拉起符合预期），设置里可关。 */
    static boolean isBootEnabled(Context context) {
        return prefs(context).getBoolean(KEY_BOOT_ENABLED, true);
    }

    static void setBootEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_BOOT_ENABLED, enabled).apply();
    }

    static long pauseUntil(Context context) {
        return prefs(context).getLong(KEY_GUARD_PAUSE_UNTIL, 0L);
    }

    static boolean isPaused(Context context) {
        return System.currentTimeMillis() < pauseUntil(context);
    }

    static void pauseForTenMinutes(Context context) {
        prefs(context).edit()
                .putLong(KEY_GUARD_PAUSE_UNTIL,
                        System.currentTimeMillis() + PAUSE_MS)
                .apply();
    }

    static void clearPause(Context context) {
        prefs(context).edit().remove(KEY_GUARD_PAUSE_UNTIL).apply();
    }

    /** 当前生效的系统桌面清单（用户改过则用用户的，否则默认）。 */
    static List<String> launchers(Context context) {
        List<String> result = new ArrayList<>();
        String saved = prefs(context).getString(KEY_GUARD_LAUNCHERS, null);
        if (saved == null) {
            for (String pkg : DEFAULT_LAUNCHERS) result.add(pkg);
            return result;
        }
        for (String pkg : saved.split(",")) {
            String trimmed = pkg.trim();
            if (!trimmed.isEmpty()) result.add(trimmed);
        }
        return result;
    }

    static void saveLaunchers(Context context, List<String> launchers) {
        StringBuilder sb = new StringBuilder();
        for (String pkg : launchers) {
            if (sb.length() > 0) sb.append(',');
            sb.append(pkg);
        }
        prefs(context).edit()
                .putString(KEY_GUARD_LAUNCHERS, sb.toString()).apply();
    }

    static void resetLaunchers(Context context) {
        prefs(context).edit().remove(KEY_GUARD_LAUNCHERS).apply();
    }

    static boolean isSystemLauncher(Context context, String pkg) {
        if (pkg == null || pkg.equals(context.getPackageName())) return false;
        if (launchers(context).contains(pkg)) return true;
        // 兜底：系统当前默认 HOME 不是本桌面时，它的包名也算系统桌面。
        // 灵控等桌面包名未知时靠这条命中；若本桌面已是默认 HOME，
        // 这里返回本包名、上面已排除，不会误触发。
        return pkg.equals(defaultHomePackage(context));
    }

    /** 系统当前默认 HOME 的包名；没有默认（会弹选择器）时返回 null。 */
    static String defaultHomePackage(Context context) {
        try {
            Intent home = new Intent(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            ResolveInfo info = context.getPackageManager()
                    .resolveActivity(home, 0);
            if (info == null || info.activityInfo == null) return null;
            String pkg = info.activityInfo.packageName;
            // "android" 是系统选择器本身，不是桌面
            if (pkg == null || "android".equals(pkg)) return null;
            return pkg;
        } catch (Exception e) {
            return null;
        }
    }

    /** 某无障碍服务是否已在系统设置里开启（兼容全名/缩写两种写法）。 */
    static boolean isServiceEnabled(Context context, Class<?> serviceClass) {
        try {
            String enabled = Settings.Secure.getString(
                    context.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (enabled == null) return false;
            for (String entry : enabled.split(":")) {
                ComponentName component =
                        ComponentName.unflattenFromString(entry.trim());
                if (component != null
                        && component.getPackageName().equals(
                                context.getPackageName())
                        && component.getClassName().equals(
                                serviceClass.getName())) {
                    return true;
                }
            }
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    static void launchHome(Context context) {
        Intent intent = new Intent(context, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        context.startActivity(intent);
    }
}
