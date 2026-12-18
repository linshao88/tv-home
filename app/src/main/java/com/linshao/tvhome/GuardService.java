package com.linshao.tvhome;

import android.accessibilityservice.AccessibilityService;
import android.os.Handler;
import android.os.Looper;
import android.view.accessibility.AccessibilityEvent;
import android.widget.Toast;

/**
 * 无障碍保活服务（guard 模式），默认关闭、用户手动开启。
 *
 * 只监听 TYPE_WINDOW_STATE_CHANGED，看前台窗口属于哪个包名；
 * 服务配置不声明读取窗口内容（canRetrieveWindowContent=false）、
 * 不监听手势/输入，不记录任何屏幕内容。
 *
 * 触发克制原则：
 * - 系统桌面成为前台后停留约 600ms 才拉起本桌面，中途切到别的
 *   应用（设置、应用商店等）立即取消，不跟用户正常使用打架；
 * - 拉起后 5 秒冷却，防循环拉起；
 * - 2 分钟内连续拉起 4 次视为用户可能想停留在系统桌面，
 *   自动临时停用 10 分钟并 Toast 提示；
 * - 设置里可手动「临时停用 10 分钟」。
 */
public class GuardService extends AccessibilityService {

    static volatile GuardService instance;

    private static final long DWELL_MS = 600L;
    private static final long COOLDOWN_MS = 5000L;
    private static final long BACKOFF_WINDOW_MS = 2L * 60L * 1000L;
    private static final int BACKOFF_MAX_LAUNCHES = 4;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private String pendingPackage;
    private long lastLaunchAt;
    private final long[] recentLaunches = new long[BACKOFF_MAX_LAUNCHES];
    private int recentIndex;

    private final Runnable launchRunnable = new Runnable() {
        @Override
        public void run() {
            String pkg = pendingPackage;
            pendingPackage = null;
            if (pkg == null) return;
            if (!Guard.isGuardEnabled(GuardService.this)
                    || Guard.isPaused(GuardService.this)) {
                return;
            }
            long now = System.currentTimeMillis();
            if (now - lastLaunchAt < COOLDOWN_MS) return;
            lastLaunchAt = now;
            recentLaunches[recentIndex % BACKOFF_MAX_LAUNCHES] = now;
            recentIndex++;
            if (recentIndex >= BACKOFF_MAX_LAUNCHES
                    && now - recentLaunches[recentIndex
                            % BACKOFF_MAX_LAUNCHES] < BACKOFF_WINDOW_MS) {
                // 短时间内反复被拉回，多半是用户想用系统桌面，退避
                Guard.pauseForTenMinutes(GuardService.this);
                Toast.makeText(GuardService.this,
                        "无障碍保活已临时停用 10 分钟（连续触发），"
                                + "可在桌面设置里提前恢复",
                        Toast.LENGTH_LONG).show();
                return;
            }
            try {
                Guard.launchHome(GuardService.this);
            } catch (Exception ignored) {
                // 后台启动被系统拦截时静默放弃，下次回系统桌面再试
            }
        }
    };

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
    }

    @Override
    public boolean onUnbind(android.content.Intent intent) {
        if (instance == this) instance = null;
        cancelPending();
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        if (instance == this) instance = null;
        cancelPending();
        super.onDestroy();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event.getEventType()
                != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            return;
        }
        CharSequence pkgChars = event.getPackageName();
        String pkg = pkgChars != null ? pkgChars.toString() : null;
        if (pkg == null || pkg.equals(getPackageName())) {
            cancelPending();
            return;
        }
        if (!Guard.isGuardEnabled(this) || Guard.isPaused(this)) {
            cancelPending();
            return;
        }
        if (Guard.isSystemLauncher(this, pkg)) {
            if (!pkg.equals(pendingPackage)) {
                cancelPending();
                pendingPackage = pkg;
                handler.postDelayed(launchRunnable, DWELL_MS);
            }
            // 同一系统桌面的重复窗口事件不重置计时，避免永远等不到
        } else {
            // 用户打开了设置/应用商店/其他应用，取消待触发
            cancelPending();
        }
    }

    @Override
    public void onInterrupt() {
    }

    private void cancelPending() {
        pendingPackage = null;
        handler.removeCallbacks(launchRunnable);
    }
}
