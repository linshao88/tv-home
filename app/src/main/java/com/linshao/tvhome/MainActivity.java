package com.linshao.tvhome;

import android.app.Activity;
import android.app.ActivityOptions;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.ClipboardManager;
import android.media.MediaMetadata;
import android.media.MediaPlayer;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.StatFs;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.URL;
import java.text.Collator;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 电视桌面：Apple TV tvOS 风格的安卓电视 Launcher。
 * 单 Activity、纯原生控件、无第三方依赖。
 */
public class MainActivity extends Activity {

    private static final int[] TILE_COLORS = {
            0xFFFF5A5F, 0xFFFF9F0A, 0xFF30D158, 0xFF0A84FF,
            0xFFBF5AF2, 0xFF64D2FF, 0xFFFF375F, 0xFF5E5CE6,
            0xFF30B0C7, 0xFFFFD60A
    };

    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView clockView;
    private TextView dateView;
    private TextView gridClockView;
    private TextView dockNameView;
    private StatusView statusView;
    private FrameLayout homePage;
    private FrameLayout gridPage;
    private LinearLayout dockLayout;
    private LinearLayout gridContent;
    private ScrollView gridScroll;
    private BlurBackdropView gridBackdrop;
    private boolean gridShowing = false;
    private int lastDockCol = 0;
    private final Map<View, CellInfo> cellInfo = new HashMap<View, CellInfo>();
    private final List<View> dockCells = new ArrayList<View>();
    private final List<View> gridCells = new ArrayList<View>();
    private final List<View> recentCells = new ArrayList<View>();
    private LinearLayout recentBox;
    private LinearLayout recentRow;
    private TextView nowPlayingView;
    private String nowPlayingPkg;
    private boolean recentDirty = false;
    private boolean focusPreferRecent = false;
    private boolean weatherFetching = false;
    private boolean weatherFetchFailed = false;
    private String lunarCacheDay;
    private String lunarCacheText;
    private LinearLayout widgetCard;
    private TextView weatherView;
    private TextView lunarView;
    private TextView networkView;
    private TextView storageView;
    private LinearLayout profileChip;
    private View profileDot;
    private TextView profileNameView;
    private List<AppEntry> apps = new ArrayList<AppEntry>();
    private boolean appsDirty = true;
    private String lastFocusedPackage;
    private View lastFocusedView;
    private int lastFocusCenterX = -1;
    private int lastFocusCenterY = -1;
    private boolean firstRender = true;
    private boolean resumed = false;
    private static java.lang.ref.WeakReference<MainActivity> instanceRef;
    private static AlertDialog trackedDialog;

    /** 当前桌面实例（手机遥控服务用），可能为 null。 */
    static MainActivity instance() {
        return instanceRef != null ? instanceRef.get() : null;
    }

    /** 桌面是否在前台（对话框打开也算，遥控按键分发给对话框）。 */
    static boolean remoteForeground() {
        MainActivity activity = instance();
        return activity != null && activity.resumed;
    }

    /**
     * 手机遥控按键分发：桌面在前台时把 KeyEvent 直接发给桌面，
     * 有对话框打开时发给对话框（设置菜单也能用手机遥控操作）。
     * 返回 false 表示桌面不在前台，调用方改走无障碍/input。
     */
    static boolean dispatchRemoteKey(final int keyCode) {
        final MainActivity activity = instance();
        if (activity == null || !activity.resumed) return false;
        activity.handler.post(new Runnable() {
            @Override
            public void run() {
                long now = android.os.SystemClock.uptimeMillis();
                KeyEvent down = new KeyEvent(now, now,
                        KeyEvent.ACTION_DOWN, keyCode, 0);
                KeyEvent up = new KeyEvent(now, now,
                        KeyEvent.ACTION_UP, keyCode, 0);
                AlertDialog dialog = trackedDialog;
                if (dialog != null && dialog.isShowing()) {
                    dialog.dispatchKeyEvent(down);
                    dialog.dispatchKeyEvent(up);
                } else {
                    activity.dispatchKeyEvent(down);
                    activity.dispatchKeyEvent(up);
                }
            }
        });
        return true;
    }

    /**
     * 桌面 Studio 保存后通知桌面实时刷新：壁纸、动态壁纸、屏保
     * 计时、小组件/天气、档案与 Dock 全部按最新持久化配置重载。
     * 桌面实例不存在时静默——配置已落盘，下次启动自然生效。
     */
    static void notifyStudioChanged() {
        final MainActivity activity = instance();
        if (activity == null) return;
        activity.handler.post(new Runnable() {
            @Override
            public void run() {
                activity.applyWallpaper();
                if (activity.dynamicEnabled()) {
                    activity.scheduleDynamicWallpaper();
                } else {
                    activity.stopDynamicWallpaper();
                    activity.handler.removeCallbacks(
                            activity.dynamicRunnable);
                }
                activity.resetIdleTimer();
                activity.updateWidgets();
                activity.maybeFetchWeather();
                activity.updateProfileChip();
                if (!activity.apps.isEmpty()) {
                    activity.renderApps();
                } else {
                    activity.appsDirty = true;
                }
            }
        });
    }

    /** 记录最近打开的对话框，手机遥控按键才能发到对话框里。 */
    static class TrackedBuilder extends AlertDialog.Builder {
        TrackedBuilder(Context context) {
            super(context);
        }

        @Override
        public AlertDialog show() {
            AlertDialog dialog = super.show();
            trackedDialog = dialog;
            dialog.setOnDismissListener(
                    new DialogInterface.OnDismissListener() {
                        @Override
                        public void onDismiss(DialogInterface d) {
                            if (trackedDialog == d) trackedDialog = null;
                        }
                    });
            return dialog;
        }
    }

    static class CellInfo {
        int page; // 0=Dock 主页，1=全部应用网格
        int row;
        int col;
        String pkg;
    }
    private FrameLayout rootLayout;
    private WallpaperView wallpaperView;
    private VideoView dynamicVideo;
    private View dynamicScrim;
    private boolean dynamicShowing = false;
    private boolean dynamicPrepared = false;
    private int dynamicIndex = 0;
    private ScreensaverView screensaverView;
    private boolean screensaverShowing = false;
    static final String PREFS = "tvhome";
    static final String KEY_IDLE_MINUTES = "idle_minutes";
    static final String KEY_WALLPAPER = "wallpaper_id";
    static final String KEY_BING_DATE = "bing_date";
    static final String KEY_DYNAMIC = "dynamic_wallpaper";
    static final String KEY_DOCK_PINS = "dock_pins";
    static final String KEY_RECENT = "recent_apps";
    static final String KEY_PROFILES = "profiles";
    static final String KEY_CURRENT_PROFILE = "current_profile";
    static final String KEY_WIDGETS_MASK = "widgets_mask";
    static final String KEY_WEATHER_CITY = "weather_city";
    static final String KEY_WEATHER_CUSTOM = "weather_custom";
    static final String KEY_WEATHER_SUMMARY = "weather_summary";
    static final String KEY_WEATHER_TIME = "weather_time";
    static final String KEY_WEATHER_CITY_KEY = "weather_city_key";
    private static final long WEATHER_CACHE_MS = 30L * 60L * 1000L;
    private static final long DYNAMIC_DELAY_MS = 10000L;
    static final int DEFAULT_IDLE_MINUTES = 3;

    private final Runnable dynamicRunnable = new Runnable() {
        @Override
        public void run() {
            startDynamicWallpaper();
        }
    };
    private final Runnable idleRunnable = new Runnable() {
        @Override
        public void run() {
            showScreensaver();
        }
    };
    private static final OvershootInterpolator FOCUS_EASE = new OvershootInterpolator(1.35f);
    private static final DecelerateInterpolator SMOOTH_EASE = new DecelerateInterpolator(1.6f);

    private final Runnable clockTick = new Runnable() {
        @Override
        public void run() {
            updateClock();
            handler.postDelayed(this, 10000);
        }
    };

    private final BroadcastReceiver packageReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            appsDirty = true;
            if (hasWindowFocus()) {
                reloadApps();
            }
        }
    };

    static class AppEntry {
        String label;
        String packageName;
        Drawable icon;
        Drawable banner;
        boolean systemApp;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        instanceRef = new java.lang.ref.WeakReference<MainActivity>(this);
        buildUi();
        RemoteService.sync(this);
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_PACKAGE_ADDED);
        filter.addAction(Intent.ACTION_PACKAGE_REMOVED);
        filter.addAction(Intent.ACTION_PACKAGE_REPLACED);
        filter.addDataScheme("package");
        registerReceiver(packageReceiver, filter);
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        instanceRef = new java.lang.ref.WeakReference<MainActivity>(this);
        RemoteService.sync(this);
        handler.removeCallbacks(clockTick);
        handler.post(clockTick);
        updateWidgets();
        maybeFetchWeather();
        updateNowPlaying();
        if (recentDirty) {
            focusPreferRecent = true;
        }
        if (appsDirty) {
            reloadApps();
            recentDirty = false;
        } else if (recentDirty && !apps.isEmpty()) {
            recentDirty = false;
            renderApps();
        }
        resetIdleTimer();
        scheduleDynamicWallpaper();
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
        handler.removeCallbacks(clockTick);
        handler.removeCallbacks(idleRunnable);
        handler.removeCallbacks(dynamicRunnable);
        stopDynamicWallpaper();
        hideScreensaver();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (instance() == this) instanceRef = null;
        try {
            unregisterReceiver(packageReceiver);
        } catch (Exception ignored) {
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        hideScreensaver();
        if (gridShowing) {
            goHome(lastDockCol);
        }
        resetIdleTimer();
    }

    /** 返回键：网格页回 Dock 主页，主页不退出。 */
    @Override
    public void onBackPressed() {
        if (gridShowing) {
            goHome(lastDockCol);
        }
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_HOME) {
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (screensaverShowing) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                hideScreensaver();
                resetIdleTimer();
            }
            return true; // 任意键退出屏保，不透传给桌面
        }
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            resetIdleTimer();
            stopDynamicWallpaper();
            scheduleDynamicWallpaper();
            if (event.getKeyCode() == KeyEvent.KEYCODE_MENU) {
                showSettings();
                return true;
            }
            if (!gridShowing && event.getKeyCode() == KeyEvent.KEYCODE_DPAD_DOWN) {
                CellInfo ci = focusedCellInfo();
                if (ci != null && ci.page == 0) {
                    goGrid(ci.col);
                    return true;
                }
            }
            if (gridShowing && event.getKeyCode() == KeyEvent.KEYCODE_DPAD_UP) {
                CellInfo ci = focusedCellInfo();
                if (ci != null && ci.page == 1 && ci.row == 0) {
                    goHome(Math.min(ci.col, 5));
                    return true;
                }
            }
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public void onUserInteraction() {
        super.onUserInteraction();
        if (!screensaverShowing) {
            resetIdleTimer();
        }
    }

    // ------------------------------------------------------------ 屏保

    private int idleMinutes() {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        return prefs.getInt(KEY_IDLE_MINUTES, DEFAULT_IDLE_MINUTES);
    }

    private void resetIdleTimer() {
        handler.removeCallbacks(idleRunnable);
        int minutes = idleMinutes();
        if (minutes > 0 && hasWindowFocus()) {
            handler.postDelayed(idleRunnable, minutes * 60L * 1000L);
        }
    }

    private void showScreensaver() {
        if (screensaverShowing || rootLayout == null) return;
        handler.removeCallbacks(dynamicRunnable);
        stopDynamicWallpaper();
        if (screensaverView == null) {
            screensaverView = new ScreensaverView(this);
            screensaverView.setVisibility(View.GONE);
            rootLayout.addView(screensaverView, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
        }
        screensaverShowing = true;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        screensaverView.setAlpha(0f);
        screensaverView.setVisibility(View.VISIBLE);
        screensaverView.animate().alpha(1f).setDuration(600).start();
        screensaverView.start();
    }

    private void hideScreensaver() {
        if (!screensaverShowing) return;
        screensaverShowing = false;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (screensaverView != null) {
            screensaverView.stop();
            screensaverView.setVisibility(View.GONE);
        }
        scheduleDynamicWallpaper();
    }

    private void showScreensaverSettings() {
        ensureComponentEnabled(AerialDreamService.class);
        final int[] options = {0, 1, 3, 5, 10};
        final String[] labels = {
                "关闭屏保", "闲置 1 分钟", "闲置 3 分钟（默认）",
                "闲置 5 分钟", "闲置 10 分钟", "立即预览航拍屏保"};
        int current = idleMinutes();
        int checked = 2;
        for (int i = 0; i < options.length; i++) {
            if (options[i] == current) checked = i;
        }
        new TrackedBuilder(this)
                .setTitle("航拍屏保")
                .setSingleChoiceItems(labels, checked,
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                dialog.dismiss();
                                if (which == labels.length - 1) {
                                    showScreensaver();
                                    return;
                                }
                                getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                                        .putInt(KEY_IDLE_MINUTES, options[which])
                                        .apply();
                                resetIdleTimer();
                                Toast.makeText(MainActivity.this,
                                        labels[which], Toast.LENGTH_SHORT).show();
                            }
                        })
                .show();
    }


    // ------------------------------------------------------------ 设置/壁纸

    private int wallpaperId() {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        String key = KEY_WALLPAPER + "_" + currentProfile().id;
        if (prefs.contains(key)) return prefs.getInt(key, 0);
        // 默认档案回退旧版全局壁纸选择，升级不丢设置
        if ("default".equals(currentProfile().id)) {
            return prefs.getInt(KEY_WALLPAPER, 0);
        }
        return 0;
    }

    private void setWallpaperId(int id) {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putInt(KEY_WALLPAPER + "_" + currentProfile().id, id).apply();
    }

    private boolean dynamicEnabled() {
        return getSharedPreferences(PREFS, MODE_PRIVATE)
                .getBoolean(KEY_DYNAMIC, true);
    }

    private void showSettings() {
        final String[] items = {
                "档案：" + currentProfile().name,
                "小组件（天气 / 农历 / 网络 / 存储）",
                "天气城市：" + weatherCityName(),
                "壁纸：" + Wallpapers.nameOf(wallpaperId()),
                "动态壁纸（停留 10 秒播放航拍）：" + (dynamicEnabled() ? "开" : "关"),
                "壁纸引擎（Wallpaper Engine）",
                "航拍屏保",
                "手机遥控：" + (RemoteService.isEnabled(this)
                        ? (RemoteService.remoteUrl(this) != null
                                ? RemoteService.remoteUrl(this) : "开（无局域网 IP）")
                        : "关"),
                "桌面 Studio（手机/电脑编辑）：" + (RemoteService.isEnabled(this)
                        ? (RemoteService.studioUrl(this) != null
                                ? RemoteService.studioUrl(this) : "开（无局域网 IP）")
                        : "需先开启手机遥控服务"),
                "正在播放标题：" + (hasNotificationAccess() ? "已授权" : "未授权（点此去授权）"),
                "无障碍保活：" + (Guard.isGuardEnabled(this) ? "开" : "关")
                        + (GuardService.instance != null
                                || Guard.isServiceEnabled(this,
                                        GuardService.class)
                                ? "（服务已开启）" : "（服务未开启）")
                        + " · 开机自启：" + (Guard.isBootEnabled(this)
                                ? "开" : "关"),
                "桌面模式（HOME）：" + (isHomeModeEnabled()
                        ? "已启用" : "未启用（点此启用）"),
                "最近使用：清除记录",
                "隐私清理（广告 / 推送 / 推荐 / 统计）"
        };
        new TrackedBuilder(this)
                .setTitle("设置")
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) {
                            showProfileSettings();
                        } else if (which == 1) {
                            showWidgetSettings();
                        } else if (which == 2) {
                            showWeatherCitySettings();
                        } else if (which == 3) {
                            showWallpaperSettings();
                        } else if (which == 4) {
                            boolean next = !dynamicEnabled();
                            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                                    .putBoolean(KEY_DYNAMIC, next).apply();
                            if (!next) {
                                stopDynamicWallpaper();
                                handler.removeCallbacks(dynamicRunnable);
                            } else {
                                scheduleDynamicWallpaper();
                            }
                            Toast.makeText(MainActivity.this,
                                    "动态壁纸" + (next ? "已开启" : "已关闭"),
                                    Toast.LENGTH_SHORT).show();
                        } else if (which == 5) {
                            showWallpaperEngine();
                        } else if (which == 6) {
                            showScreensaverSettings();
                        } else if (which == 7) {
                            showRemoteSettings();
                        } else if (which == 8) {
                            showStudioSettings();
                        } else if (which == 9) {
                            showNowPlayingSettings();
                        } else if (which == 10) {
                            showGuardSettings();
                        } else if (which == 11) {
                            toggleHomeMode();
                        } else if (which == 12) {
                            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                                    .remove(KEY_RECENT).apply();
                            renderApps();
                            Toast.makeText(MainActivity.this,
                                    "最近使用记录已清除", Toast.LENGTH_SHORT).show();
                        } else {
                            showPrivacyCleaner();
                        }
                    }
                })
                .show();
    }

    /**
     * 桌面模式（HOME 别名）：manifest 里预置了默认禁用的
     * activity-alias .HomeActivity（带 MAIN+HOME+DEFAULT）。
     * 灵控等国产系统会拦截带 HOME 类别的桌面类 APK 安装，
     * 所以安装时只以普通应用「桌面助手」出现；装好后在这里
     * 启用别名，系统才识别它是桌面，可按主页键选为默认。
     */
    private ComponentName homeAliasComponent() {
        return new ComponentName(getPackageName(),
                getPackageName() + ".HomeActivity");
    }

    private boolean isHomeModeEnabled() {
        int state = getPackageManager()
                .getComponentEnabledSetting(homeAliasComponent());
        return state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
    }

    private void toggleHomeMode() {
        boolean enable = !isHomeModeEnabled();
        getPackageManager().setComponentEnabledSetting(
                homeAliasComponent(),
                enable ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                        : PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP);
        Toast.makeText(this, enable
                        ? "桌面模式已启用：按主页键可选「电视桌面」为默认桌面"
                        : "桌面模式已停用：恢复为普通应用",
                Toast.LENGTH_LONG).show();
    }


    /**
     * 深度伪装版（disguised2）里无障碍/屏保/通知监听等组件在
     * manifest 中默认 enabled=false，降低国产系统安装拦截概率；
     * 用户真正要用时，在打开对应系统设置页前先把组件启用，
     * 这样它才会出现在系统设置列表里。普通版组件本就启用，
     * 这里重复启用无副作用。
     */
    private void ensureComponentEnabled(Class<?> cls) {
        try {
            getPackageManager().setComponentEnabledSetting(
                    new ComponentName(this, cls),
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP);
        } catch (Exception ignored) {
        }
    }

    /**
     * 手机遥控设置：服务开关、访问地址（大字 + 二维码）、配对码、
     * 配对开关、无障碍注入引导。手机与电视同一局域网，扫码或输
     * 地址打开网页，首次输入配对码后 Cookie 记住。
     */
    private void showRemoteSettings() {
        boolean enabled = RemoteService.isEnabled(this);
        boolean pairEnabled = RemoteService.isPairEnabled(this);
        String url = RemoteService.remoteUrl(this);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(28), dp(18), dp(28), dp(10));

        TextView status = new TextView(this);
        status.setTextSize(17);
        status.setText(enabled
                ? "遥控服务已开启（仅局域网，端口 " + RemoteService.PORT + "）"
                : "遥控服务已关闭");
        box.addView(status);

        if (enabled && url != null) {
            TextView urlView = new TextView(this);
            urlView.setTextSize(26);
            urlView.setTypeface(Typeface.DEFAULT_BOLD);
            urlView.setText(url);
            urlView.setPadding(0, dp(10), 0, dp(4));
            box.addView(urlView);

            Bitmap qr = qrBitmap(url, dp(190));
            if (qr != null) {
                ImageView qrView = new ImageView(this);
                qrView.setImageBitmap(qr);
                qrView.setBackgroundColor(Color.WHITE);
                qrView.setPadding(dp(10), dp(10), dp(10), dp(10));
                LinearLayout.LayoutParams qrLp = new LinearLayout.LayoutParams(
                        dp(210), dp(210));
                qrLp.topMargin = dp(6);
                box.addView(qrView, qrLp);
            }

            TextView pairView = new TextView(this);
            pairView.setTextSize(20);
            pairView.setPadding(0, dp(12), 0, 0);
            pairView.setText(pairEnabled
                    ? "配对码：" + RemoteService.pairCode(this)
                            + "（手机首次打开时输入）"
                    : "配对已关闭：同一局域网任何设备都能遥控（不建议）");
            box.addView(pairView);

            TextView studioView = new TextView(this);
            studioView.setTextSize(15);
            studioView.setPadding(0, dp(10), 0, 0);
            studioView.setText("桌面 Studio（可视化编辑 Dock/壁纸/小组件/档案）："
                    + RemoteService.studioUrl(this)
                    + "，同一配对码，详见设置 →「桌面 Studio」。");
            box.addView(studioView);
        } else if (enabled) {
            TextView warn = new TextView(this);
            warn.setTextSize(16);
            warn.setPadding(0, dp(10), 0, 0);
            warn.setText("未检测到局域网 IP，请先把电视连上 Wi-Fi / 网线，"
                    + "再回来打开本页。");
            box.addView(warn);
        }

        TextView keysHint = new TextView(this);
        keysHint.setTextSize(14);
        keysHint.setPadding(0, dp(12), 0, dp(6));
        boolean keysOn = RemoteKeysService.instance != null
                || RemoteKeysService.isEnabledInSettings(this);
        keysHint.setText(keysOn
                ? "无障碍按键注入：已开启（其他应用前台也能用方向键）"
                : "无障碍按键注入：未开启。桌面内遥控不受影响；其他应用"
                        + "前台时方向键需要它，点下面按钮去系统设置开启"
                        + "「电视桌面遥控注入」。");
        box.addView(keysHint);

        final AlertDialog[] dialogHolder = new AlertDialog[1];
        box.addView(remoteSettingButton(
                enabled ? "关闭遥控服务" : "开启遥控服务",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        RemoteService.setEnabled(MainActivity.this,
                                !RemoteService.isEnabled(MainActivity.this));
                        if (dialogHolder[0] != null) dialogHolder[0].dismiss();
                        showRemoteSettings();
                    }
                }));
        if (enabled && pairEnabled) {
            box.addView(remoteSettingButton("刷新配对码（已配对手机需重输）",
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            RemoteService.refreshPairCode(MainActivity.this);
                            if (dialogHolder[0] != null) {
                                dialogHolder[0].dismiss();
                            }
                            showRemoteSettings();
                        }
                    }));
        }
        if (enabled) {
            box.addView(remoteSettingButton(
                    pairEnabled ? "关闭配对（不建议）" : "开启配对（推荐）",
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            RemoteService.setPairEnabled(MainActivity.this,
                                    !RemoteService.isPairEnabled(
                                            MainActivity.this));
                            if (dialogHolder[0] != null) {
                                dialogHolder[0].dismiss();
                            }
                            showRemoteSettings();
                        }
                    }));
        }
        box.addView(remoteSettingButton(
                keysOn ? "无障碍注入已开启（点此去系统设置）"
                        : "去开启无障碍注入（其他应用前台用方向键）",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        try {
                            Intent intent = new Intent(
                                    Settings.ACTION_ACCESSIBILITY_SETTINGS);
                            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            startActivity(intent);
                        } catch (Exception e) {
                            Toast.makeText(MainActivity.this,
                                    "打不开系统无障碍设置", Toast.LENGTH_SHORT)
                                    .show();
                        }
                    }
                }));

        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        dialogHolder[0] = new TrackedBuilder(this)
                .setTitle("手机遥控")
                .setView(scroll)
                .setNegativeButton("关闭", null)
                .show();
    }

    /**
     * 无障碍保活（guard）+ 开机自启设置。guard 默认关，需要两步：
     * 本页打开开关 + 去系统无障碍设置开启「电视桌面保活」服务。
     * 它与手机遥控的「电视桌面遥控注入」是两个独立服务：保活只看
     * 前台包名、不读屏幕内容，遥控注入才需要读焦点节点。
     */
    private void showGuardSettings() {
        ensureComponentEnabled(GuardService.class);
        boolean guardOn = Guard.isGuardEnabled(this);
        boolean serviceOn = GuardService.instance != null
                || Guard.isServiceEnabled(this, GuardService.class);
        boolean bootOn = Guard.isBootEnabled(this);
        boolean paused = Guard.isPaused(this);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(28), dp(18), dp(28), dp(10));

        TextView intro = new TextView(this);
        intro.setTextSize(15);
        intro.setText("灵控等系统不让第三方桌面设为默认、按主页键总回原桌面时，"
                + "开启保活：系统桌面回到前台并停留约 0.6 秒后，自动拉回"
                + "本桌面。打开设置/应用商店等应用不会触发；连续触发会"
                + "自动临时停用 10 分钟。保活只看前台是哪个应用，"
                + "不读取屏幕内容、不监听输入。");
        box.addView(intro);

        TextView status = new TextView(this);
        status.setTextSize(16);
        status.setPadding(0, dp(12), 0, 0);
        StringBuilder sb = new StringBuilder();
        sb.append("保活开关：").append(guardOn ? "开" : "关（默认）");
        sb.append("\n无障碍服务「电视桌面保活」：")
                .append(serviceOn ? "已开启" : "未开启");
        if (guardOn && !serviceOn) {
            sb.append("\n还差一步：点下面按钮去系统设置开启该服务，保活才生效");
        }
        if (paused) {
            long remainMin = Math.max(1,
                    (Guard.pauseUntil(this) - System.currentTimeMillis())
                            / 60000L);
            sb.append("\n当前临时停用中，约 ").append(remainMin)
                    .append(" 分钟后自动恢复");
        }
        String homePkg = Guard.defaultHomePackage(this);
        sb.append("\n系统当前默认桌面：")
                .append(homePkg != null ? homePkg : "未设定（按主页会弹选择）");
        sb.append("\n开机自启：").append(bootOn ? "开" : "关")
                .append("（国产系统可能还需在系统设置里允许自启动）");
        status.setText(sb.toString());
        box.addView(status);

        final AlertDialog[] dialogHolder = new AlertDialog[1];
        box.addView(remoteSettingButton(
                guardOn ? "关闭无障碍保活" : "开启无障碍保活",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        Guard.setGuardEnabled(MainActivity.this,
                                !Guard.isGuardEnabled(MainActivity.this));
                        if (dialogHolder[0] != null) dialogHolder[0].dismiss();
                        showGuardSettings();
                    }
                }));
        box.addView(remoteSettingButton(
                serviceOn ? "无障碍服务已开启（点此去系统设置）"
                        : "去开启无障碍服务「电视桌面保活」",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        try {
                            ensureComponentEnabled(
                                    RemoteKeysService.class);
                            Intent intent = new Intent(
                                    Settings.ACTION_ACCESSIBILITY_SETTINGS);
                            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            startActivity(intent);
                        } catch (Exception e) {
                            Toast.makeText(MainActivity.this,
                                    "打不开系统无障碍设置", Toast.LENGTH_SHORT)
                                    .show();
                        }
                    }
                }));
        box.addView(remoteSettingButton(
                paused ? "提前恢复保活（取消临时停用）"
                        : "临时停用保活 10 分钟（想用原桌面时）",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (Guard.isPaused(MainActivity.this)) {
                            Guard.clearPause(MainActivity.this);
                            Toast.makeText(MainActivity.this,
                                    "保活已恢复", Toast.LENGTH_SHORT).show();
                        } else {
                            Guard.pauseForTenMinutes(MainActivity.this);
                            Toast.makeText(MainActivity.this,
                                    "保活已临时停用 10 分钟",
                                    Toast.LENGTH_SHORT).show();
                        }
                        if (dialogHolder[0] != null) dialogHolder[0].dismiss();
                        showGuardSettings();
                    }
                }));
        box.addView(remoteSettingButton(
                bootOn ? "关闭开机自启" : "开启开机自启",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        Guard.setBootEnabled(MainActivity.this,
                                !Guard.isBootEnabled(MainActivity.this));
                        if (dialogHolder[0] != null) dialogHolder[0].dismiss();
                        showGuardSettings();
                    }
                }));
        box.addView(remoteSettingButton(
                "系统桌面包名清单（查看 / 增删）",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (dialogHolder[0] != null) dialogHolder[0].dismiss();
                        showGuardLauncherList();
                    }
                }));

        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        dialogHolder[0] = new TrackedBuilder(this)
                .setTitle("无障碍保活")
                .setView(scroll)
                .setNegativeButton("关闭", null)
                .show();
    }

    /**
     * 系统桌面包名清单：点某个包名删除；可手动添加、把系统当前
     * 默认桌面加入、或恢复默认清单。清单之外，系统当前默认 HOME
     * 的包名也会被保活自动识别（本桌面已是默认时不触发）。
     */
    private void showGuardLauncherList() {
        final java.util.List<String> launchers = Guard.launchers(this);
        String[] items = new String[launchers.size() + 3];
        for (int i = 0; i < launchers.size(); i++) {
            items[i] = launchers.get(i) + "（点此删除）";
        }
        items[launchers.size()] = "＋ 手动添加包名";
        String homePkg = Guard.defaultHomePackage(this);
        items[launchers.size() + 1] = "＋ 添加系统当前默认桌面"
                + (homePkg != null ? "（" + homePkg + "）" : "（未设定）");
        items[launchers.size() + 2] = "恢复默认清单";
        new TrackedBuilder(this)
                .setTitle("系统桌面包名清单")
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which < launchers.size()) {
                            String removed = launchers.remove(which);
                            Guard.saveLaunchers(MainActivity.this, launchers);
                            Toast.makeText(MainActivity.this,
                                    "已删除 " + removed, Toast.LENGTH_SHORT)
                                    .show();
                            showGuardLauncherList();
                        } else if (which == launchers.size()) {
                            showGuardAddPackage();
                        } else if (which == launchers.size() + 1) {
                            String pkg = Guard.defaultHomePackage(
                                    MainActivity.this);
                            if (pkg == null
                                    || pkg.equals(getPackageName())) {
                                Toast.makeText(MainActivity.this,
                                        "系统默认桌面未设定或已是本桌面",
                                        Toast.LENGTH_SHORT).show();
                            } else if (launchers.contains(pkg)) {
                                Toast.makeText(MainActivity.this,
                                        "清单里已有 " + pkg,
                                        Toast.LENGTH_SHORT).show();
                            } else {
                                launchers.add(pkg);
                                Guard.saveLaunchers(MainActivity.this,
                                        launchers);
                                Toast.makeText(MainActivity.this,
                                        "已添加 " + pkg, Toast.LENGTH_SHORT)
                                        .show();
                            }
                            showGuardLauncherList();
                        } else {
                            Guard.resetLaunchers(MainActivity.this);
                            Toast.makeText(MainActivity.this,
                                    "已恢复默认清单", Toast.LENGTH_SHORT)
                                    .show();
                            showGuardLauncherList();
                        }
                    }
                })
                .setNegativeButton("返回", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        showGuardSettings();
                    }
                })
                .show();
    }

    private void showGuardAddPackage() {
        final EditText input = new EditText(this);
        input.setHint("例如 com.tcl.launcher");
        input.setSingleLine(true);
        new TrackedBuilder(this)
                .setTitle("添加系统桌面包名")
                .setView(input)
                .setPositiveButton("添加", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String pkg = input.getText().toString().trim();
                        if (pkg.isEmpty() || pkg.contains(" ")
                                || pkg.equals(getPackageName())) {
                            Toast.makeText(MainActivity.this,
                                    "包名无效", Toast.LENGTH_SHORT).show();
                        } else {
                            java.util.List<String> launchers =
                                    Guard.launchers(MainActivity.this);
                            if (!launchers.contains(pkg)) {
                                launchers.add(pkg);
                                Guard.saveLaunchers(MainActivity.this,
                                        launchers);
                            }
                            Toast.makeText(MainActivity.this,
                                    "已添加 " + pkg, Toast.LENGTH_SHORT)
                                    .show();
                        }
                        showGuardLauncherList();
                    }
                })
                .setNegativeButton("取消", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        showGuardLauncherList();
                    }
                })
                .show();
    }

    /**
     * 桌面 Studio 入口说明：与手机遥控同一个局域网 HTTP 服务、
     * 同一配对码，浏览器打开 /studio 即可视化编辑桌面
     * （Dock 拖拽排序/固定、壁纸、小组件、天气城市、档案、
     * 屏保与动态壁纸），保存即生效、电视实时刷新。
     */
    private void showStudioSettings() {
        boolean enabled = RemoteService.isEnabled(this);
        boolean pairEnabled = RemoteService.isPairEnabled(this);
        String url = RemoteService.studioUrl(this);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(28), dp(18), dp(28), dp(10));

        TextView intro = new TextView(this);
        intro.setTextSize(16);
        intro.setText("在手机或电脑浏览器打开下面的地址，就能可视化编辑"
                + "电视桌面：Dock 拖拽排序与固定、壁纸、小组件与天气城市、"
                + "档案切换改名、屏保时长与动态壁纸。保存即生效，"
                + "电视桌面实时刷新，不用拿遥控器逐项改。");
        box.addView(intro);

        if (enabled && url != null) {
            TextView urlView = new TextView(this);
            urlView.setTextSize(24);
            urlView.setTypeface(Typeface.DEFAULT_BOLD);
            urlView.setText(url);
            urlView.setPadding(0, dp(14), 0, dp(4));
            box.addView(urlView);

            Bitmap qr = qrBitmap(url, dp(190));
            if (qr != null) {
                ImageView qrView = new ImageView(this);
                qrView.setImageBitmap(qr);
                qrView.setBackgroundColor(Color.WHITE);
                qrView.setPadding(dp(10), dp(10), dp(10), dp(10));
                LinearLayout.LayoutParams qrLp = new LinearLayout.LayoutParams(
                        dp(210), dp(210));
                qrLp.topMargin = dp(6);
                box.addView(qrView, qrLp);
            }

            TextView pairView = new TextView(this);
            pairView.setTextSize(16);
            pairView.setPadding(0, dp(12), 0, 0);
            pairView.setText(pairEnabled
                    ? "与手机遥控同一配对码：" + RemoteService.pairCode(this)
                            + "（已配对过的手机免输，直接打开）"
                    : "配对已关闭：同一局域网任何设备都能编辑桌面（不建议）");
            box.addView(pairView);
        } else if (enabled) {
            TextView warn = new TextView(this);
            warn.setTextSize(16);
            warn.setPadding(0, dp(12), 0, 0);
            warn.setText("未检测到局域网 IP，请先把电视连上 Wi-Fi / 网线，"
                    + "再回来打开本页。");
            box.addView(warn);
        } else {
            TextView warn = new TextView(this);
            warn.setTextSize(16);
            warn.setPadding(0, dp(12), 0, 0);
            warn.setText("Studio 与手机遥控共用同一个局域网服务，"
                    + "当前服务已关闭。点下面按钮开启后即可使用。");
            box.addView(warn);
            final AlertDialog[] dialogHolder = new AlertDialog[1];
            box.addView(remoteSettingButton("开启遥控服务（同时开启 Studio）",
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            RemoteService.setEnabled(MainActivity.this, true);
                            if (dialogHolder[0] != null) {
                                dialogHolder[0].dismiss();
                            }
                            showStudioSettings();
                        }
                    }));
            ScrollView scroll = new ScrollView(this);
            scroll.addView(box);
            dialogHolder[0] = new TrackedBuilder(this)
                    .setTitle("桌面 Studio")
                    .setView(scroll)
                    .setNegativeButton("关闭", null)
                    .show();
            return;
        }

        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        new TrackedBuilder(this)
                .setTitle("桌面 Studio")
                .setView(scroll)
                .setNegativeButton("关闭", null)
                .show();
    }

    private Button remoteSettingButton(String label,
                                       View.OnClickListener listener) {
        Button button = new Button(this);
        button.setText(label);
        button.setTextSize(16);
        button.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        button.setOnClickListener(listener);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        button.setLayoutParams(lp);
        return button;
    }

    /** 把 QrCode 模块矩阵画成位图（带 4 模块静区，白底黑码）。 */
    private Bitmap qrBitmap(String text, int pixelSize) {
        boolean[][] modules = QrCode.encode(text);
        if (modules == null) return null;
        int count = modules.length;
        int quiet = 4;
        int total = count + quiet * 2;
        Bitmap bitmap = Bitmap.createBitmap(total, total,
                Bitmap.Config.ARGB_8888);
        for (int y = 0; y < total; y++) {
            for (int x = 0; x < total; x++) {
                boolean dark = x >= quiet && x < quiet + count
                        && y >= quiet && y < quiet + count
                        && modules[y - quiet][x - quiet];
                bitmap.setPixel(x, y, dark ? Color.BLACK : Color.WHITE);
            }
        }
        return Bitmap.createScaledBitmap(bitmap, pixelSize, pixelSize, false);
    }

    private void showWallpaperSettings() {
        final int[] ids = new int[Wallpapers.NAMES.length + 3];
        final String[] labels = new String[ids.length];
        for (int i = 0; i < Wallpapers.NAMES.length; i++) {
            ids[i] = i;
            labels[i] = Wallpapers.NAMES[i];
        }
        ids[ids.length - 3] = Wallpapers.PARTICLES;
        labels[labels.length - 3] = "星空粒子（动态）";
        ids[ids.length - 2] = Wallpapers.BING;
        labels[labels.length - 2] = "必应每日壁纸（联网更新）";
        ids[ids.length - 1] = Wallpapers.SYSTEM_LIVE;
        labels[labels.length - 1] = "系统动态壁纸（壁纸引擎）";
        int current = wallpaperId();
        int checked = 0;
        for (int i = 0; i < ids.length; i++) {
            if (ids[i] == current) checked = i;
        }
        new TrackedBuilder(this)
                .setTitle("选择壁纸")
                .setSingleChoiceItems(labels, checked,
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                dialog.dismiss();
                                setWallpaperId(ids[which]);
                                applyWallpaper();
                                Toast.makeText(MainActivity.this,
                                        "壁纸：" + labels[which],
                                        Toast.LENGTH_SHORT).show();
                            }
                        })
                .show();
    }


    /**
     * 壁纸引擎对接：检测 Wallpaper Engine 安卓版，装了就打开它选壁纸，
     * 没装提示安装。选好后回本桌面把壁纸切到「系统动态壁纸」即可透出。
     * 注意：不能内嵌 Wallpaper Engine 的壁纸库，只能通过系统动态壁纸机制对接。
     */
    private void showWallpaperEngine() {
        final String pkg = "io.wallpaperengine.weclient";
        PackageManager pm = getPackageManager();
        Intent launch = pm.getLaunchIntentForPackage(pkg);
        if (launch != null) {
            new TrackedBuilder(this)
                    .setTitle("壁纸引擎")
                    .setMessage("已检测到 Wallpaper Engine。打开它选一张动态壁纸"
                            + "并设为系统壁纸，回到桌面后在「壁纸」里切到"
                            + "「系统动态壁纸」，桌面背景就会透出它。")
                    .setPositiveButton("打开 Wallpaper Engine",
                            new DialogInterface.OnClickListener() {
                                @Override
                                public void onClick(DialogInterface dialog, int which) {
                                    try {
                                        startActivity(pm.getLaunchIntentForPackage(pkg));
                                    } catch (Exception e) {
                                        Toast.makeText(MainActivity.this,
                                                "打开失败", Toast.LENGTH_SHORT).show();
                                    }
                                }
                            })
                    .setNegativeButton("取消", null)
                    .show();
        } else {
            new TrackedBuilder(this)
                    .setTitle("壁纸引擎")
                    .setMessage("未检测到 Wallpaper Engine 安卓版。装好后在这里一键"
                            + "打开选壁纸，再把本桌面壁纸切到「系统动态壁纸」"
                            + "即可对接。也可以先用自带的「星空粒子」动态壁纸。")
                    .setPositiveButton("去官网下载",
                            new DialogInterface.OnClickListener() {
                                @Override
                                public void onClick(DialogInterface dialog, int which) {
                                    Intent i = new Intent(Intent.ACTION_VIEW,
                                            Uri.parse("https://www.wallpaperengine.io/android"));
                                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                                    try {
                                        startActivity(i);
                                    } catch (Exception e) {
                                        Toast.makeText(MainActivity.this,
                                                "没有可用的浏览器", Toast.LENGTH_SHORT).show();
                                    }
                                }
                            })
                    .setNegativeButton("取消", null)
                    .show();
        }
    }

    /** 按持久化选择应用壁纸；必应壁纸先用缓存、后台刷新，失败回退内置「深空」。 */
    private void applyWallpaper() {
        if (wallpaperView == null) return;
        final int id = wallpaperId();
        if (id == Wallpapers.SYSTEM_LIVE) {
            // 壁纸引擎对接：窗口透明，透出系统当前动态壁纸
            getWindow().addFlags(
                    WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER);
            getWindow().setBackgroundDrawable(
                    new android.graphics.drawable.ColorDrawable(0x00000000));
            wallpaperView.setVisibility(View.GONE);
            stopDynamicWallpaper();
            handler.removeCallbacks(dynamicRunnable);
            return;
        }
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER);
        wallpaperView.setVisibility(View.VISIBLE);
        if (id == Wallpapers.PARTICLES) {
            wallpaperView.setAnimated(true);
            return;
        }
        wallpaperView.setAnimated(false);
        if (id != Wallpapers.BING) {
            wallpaperView.setScene(id);
            return;
        }
        DisplayMetrics dm = getResources().getDisplayMetrics();
        final int reqW = Math.min(dm.widthPixels, 1920);
        final int reqH = Math.min(dm.heightPixels, 1080);
        Bitmap cached = Wallpapers.cachedBing(this, reqW, reqH);
        if (cached != null) {
            wallpaperView.setBitmap(cached);
        } else {
            wallpaperView.setScene(0);
        }
        String savedDate = getSharedPreferences(PREFS, MODE_PRIVATE)
                .getString(KEY_BING_DATE, "");
        if (cached != null && Wallpapers.today().equals(savedDate)) {
            return; // 今天的已缓存，不重复下载
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                final Bitmap bmp = Wallpapers.fetchBing(
                        MainActivity.this, reqW, reqH);
                if (bmp == null) return;
                getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                        .putString(KEY_BING_DATE, Wallpapers.today()).apply();
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (wallpaperId() == Wallpapers.BING && wallpaperView != null) {
                            wallpaperView.setBitmap(bmp);
                        }
                    }
                });
            }
        }).start();
    }

    // ------------------------------------------------------------ 动态壁纸

    private void setupDynamicVideo() {
        dynamicVideo.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
            @Override
            public void onPrepared(MediaPlayer mp) {
                mp.setVolume(0f, 0f);
                mp.setLooping(false);
                dynamicPrepared = true;
                if (dynamicShowing) {
                    dynamicVideo.setVisibility(View.VISIBLE);
                    dynamicScrim.setAlpha(0f);
                    dynamicScrim.setVisibility(View.VISIBLE);
                    dynamicScrim.animate().alpha(1f).setDuration(900).start();
                    dynamicVideo.start();
                }
            }
        });
        dynamicVideo.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
            @Override
            public void onCompletion(MediaPlayer mp) {
                if (dynamicShowing) playDynamicClip();
            }
        });
        dynamicVideo.setOnErrorListener(new MediaPlayer.OnErrorListener() {
            @Override
            public boolean onError(MediaPlayer mp, int what, int extra) {
                // 动态壁纸播不出来就安静停掉，露出静态壁纸
                stopDynamicWallpaper();
                return true;
            }
        });
    }

    private void scheduleDynamicWallpaper() {
        handler.removeCallbacks(dynamicRunnable);
        int wid = wallpaperId();
        if (wid == Wallpapers.SYSTEM_LIVE || wid == Wallpapers.PARTICLES) {
            return;
        }
        if (dynamicEnabled() && hasWindowFocus() && !screensaverShowing) {
            handler.postDelayed(dynamicRunnable, DYNAMIC_DELAY_MS);
        }
    }

    private void startDynamicWallpaper() {
        if (dynamicShowing || screensaverShowing || dynamicVideo == null) return;
        if (!dynamicEnabled() || !hasWindowFocus()) return;
        dynamicShowing = true;
        dynamicPrepared = false;
        playDynamicClip();
    }

    private void playDynamicClip() {
        dynamicIndex = (dynamicIndex + 1) % ScreensaverView.CLIPS.length;
        try {
            dynamicVideo.setVideoURI(
                    Uri.parse(ScreensaverView.CLIPS[dynamicIndex].url));
        } catch (Exception e) {
            stopDynamicWallpaper();
        }
    }

    private void stopDynamicWallpaper() {
        if (!dynamicShowing) return;
        dynamicShowing = false;
        dynamicPrepared = false;
        if (dynamicVideo != null) {
            try {
                dynamicVideo.stopPlayback();
            } catch (Exception ignored) {
            }
            dynamicVideo.setVisibility(View.GONE);
        }
        if (dynamicScrim != null) {
            dynamicScrim.animate().cancel();
            dynamicScrim.setVisibility(View.GONE);
        }
    }

    // ------------------------------------------------------------------ UI

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        rootLayout = root;
        wallpaperView = new WallpaperView(this);
        root.addView(wallpaperView,
                new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT));

        // 动态壁纸层：停留 10 秒后航拍视频在磁贴后播放
        dynamicVideo = new VideoView(this);
        dynamicVideo.setVisibility(View.GONE);
        dynamicVideo.setFocusable(false);
        dynamicVideo.setClickable(false);
        root.addView(dynamicVideo, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        dynamicScrim = new View(this);
        dynamicScrim.setBackgroundColor(0x59000000);
        dynamicScrim.setVisibility(View.GONE);
        root.addView(dynamicScrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        setupDynamicVideo();
        applyWallpaper();

        DisplayMetrics dm = getResources().getDisplayMetrics();
        int heightDp = Math.round(dm.heightPixels / dm.density);

        // ---------------- 主页：大时钟 + 底部玻璃 Dock（Aerial 式）
        homePage = new FrameLayout(this);
        homePage.setClipChildren(false);
        homePage.setClipToPadding(false);

        LinearLayout clockBox = new LinearLayout(this);
        clockBox.setOrientation(LinearLayout.VERTICAL);
        dateView = new TextView(this);
        dateView.setTextColor(0xE6FFFFFF);
        dateView.setTextSize(Math.max(15, heightDp * 0.037f));
        dateView.setLetterSpacing(0.04f);
        dateView.setShadowLayer(dp(6), 0, dp(2), 0x66000000);
        clockView = new TextView(this);
        clockView.setTextColor(Color.WHITE);
        clockView.setTextSize(Math.max(64, heightDp * 0.175f));
        clockView.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        clockView.setIncludeFontPadding(false);
        clockView.setShadowLayer(dp(10), 0, dp(3), 0x66000000);
        clockBox.addView(dateView);
        clockBox.addView(clockView);
        FrameLayout.LayoutParams clockLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        clockLp.gravity = Gravity.TOP | Gravity.START;
        clockLp.leftMargin = dp(56);
        clockLp.topMargin = dp(40);
        homePage.addView(clockBox, clockLp);

        statusView = new StatusView(this);
        FrameLayout.LayoutParams statusLp = new FrameLayout.LayoutParams(dp(76), dp(30));
        statusLp.gravity = Gravity.TOP | Gravity.END;
        statusLp.rightMargin = dp(52);
        statusLp.topMargin = dp(46);
        homePage.addView(statusView, statusLp);

        buildProfileChip(homePage);
        buildWidgetCard(homePage);
        buildRecentRow(homePage);

        // 焦点应用名：Dock 上方居中淡入（磁贴本身无标签，保持干净）
        dockNameView = new TextView(this);
        dockNameView.setTextColor(Color.WHITE);
        dockNameView.setTextSize(19);
        dockNameView.setTypeface(Typeface.DEFAULT_BOLD);
        dockNameView.setGravity(Gravity.CENTER);
        dockNameView.setShadowLayer(dp(6), 0, dp(2), 0x80000000);
        FrameLayout.LayoutParams nameLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        nameLp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        nameLp.bottomMargin = dockBottomMargin() + dockHeightDp() + dp(14);
        homePage.addView(dockNameView, nameLp);

        dockLayout = new LinearLayout(this);
        dockLayout.setOrientation(LinearLayout.HORIZONTAL);
        dockLayout.setGravity(Gravity.CENTER);
        dockLayout.setClipChildren(false);
        dockLayout.setClipToPadding(false);
        GradientDrawable glass = new GradientDrawable();
        glass.setColor(0x330A1220);
        glass.setCornerRadius(dp(30));
        glass.setStroke(dp(1), 0x4DFFFFFF);
        dockLayout.setBackground(glass);
        dockLayout.setPadding(dp(20), dp(18), dp(20), dp(18));
        FrameLayout.LayoutParams dockLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        dockLp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        dockLp.bottomMargin = dockBottomMargin();
        homePage.addView(dockLayout, dockLp);

        TextView hint = new TextView(this);
        hint.setTextColor(0x80FFFFFF);
        hint.setTextSize(12);
        hint.setText("↑ 最近使用 · ↓ 全部应用 · 长按 OK 菜单 · 菜单键设置");
        hint.setShadowLayer(dp(4), 0, dp(1), 0x80000000);
        hint.setClickable(true);
        hint.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                goGrid(lastDockCol);
            }
        });
        FrameLayout.LayoutParams hintLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        hintLp.gravity = Gravity.BOTTOM | Gravity.START;
        hintLp.leftMargin = dp(56);
        hintLp.bottomMargin = dp(14);
        homePage.addView(hint, hintLp);

        root.addView(homePage, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        // ---------------- 全部应用页：壁纸虚化打底 + 5 列网格
        gridPage = new FrameLayout(this);
        gridPage.setVisibility(View.GONE);
        gridBackdrop = new BlurBackdropView(this);
        gridPage.addView(gridBackdrop, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout gridRoot = new LinearLayout(this);
        gridRoot.setOrientation(LinearLayout.VERTICAL);
        gridRoot.setPadding(dp(56), dp(36), dp(56), dp(28));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView gridTitle = new TextView(this);
        gridTitle.setTextColor(Color.WHITE);
        gridTitle.setTextSize(28);
        gridTitle.setTypeface(Typeface.DEFAULT_BOLD);
        gridTitle.setText("全部应用");
        gridTitle.setShadowLayer(dp(6), 0, dp(2), 0x80000000);
        gridTitle.setClickable(true);
        gridTitle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                goHome(lastDockCol);
            }
        });
        header.addView(gridTitle, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        gridClockView = new TextView(this);
        gridClockView.setTextColor(0xE6FFFFFF);
        gridClockView.setTextSize(22);
        gridClockView.setTypeface(Typeface.DEFAULT_BOLD);
        gridClockView.setGravity(Gravity.END);
        gridClockView.setShadowLayer(dp(6), 0, dp(2), 0x80000000);
        header.addView(gridClockView);
        gridRoot.addView(header);

        View headerSpacer = new View(this);
        gridRoot.addView(headerSpacer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(22)));

        gridScroll = new SmoothScrollView(this);
        gridScroll.setFillViewport(true);
        gridScroll.setVerticalScrollBarEnabled(false);
        gridScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        gridScroll.setClipChildren(false);
        gridScroll.setClipToPadding(false);
        gridContent = new LinearLayout(this);
        gridContent.setOrientation(LinearLayout.VERTICAL);
        gridContent.setClipChildren(false);
        gridContent.setClipToPadding(false);
        gridContent.setPadding(0, dp(10), 0, dp(30));
        gridScroll.addView(gridContent, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        gridRoot.addView(gridScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        gridPage.addView(gridRoot, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(gridPage, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        updateClock();
        setContentView(root);
    }

    private int dockBottomMargin() {
        return dp(40);
    }

    /** Dock 磁贴宽（dp）：6 个大磁贴铺满可用宽度。 */
    private int dockTileWidthDp() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int widthDp = Math.round(dm.widthPixels / dm.density);
        int available = widthDp - 112 - 40; // 页面边距 + Dock 内边距
        int spacing = 18;
        return (available - 5 * spacing) / 6;
    }

    private int dockHeightDp() {
        return dp(dockTileWidthDp() * 9 / 16 + 36);
    }

    private void reloadApps() {
        appsDirty = false;
        apps = loadApps();
        renderApps();
    }

    private void renderApps() {
        cellInfo.clear();
        dockCells.clear();
        gridCells.clear();
        recentCells.clear();
        dockLayout.removeAllViews();
        gridContent.removeAllViews();
        if (recentRow != null) recentRow.removeAllViews();
        updateClock();
        updateProfileChip();
        updateWidgets();

        if (apps.isEmpty()) {
            if (recentBox != null) recentBox.setVisibility(View.GONE);
            TextView empty = new TextView(this);
            empty.setTextColor(0xCCFFFFFF);
            empty.setTextSize(18);
            empty.setText("没有找到可启动的应用");
            dockLayout.addView(empty);
            return;
        }

        DisplayMetrics dm = getResources().getDisplayMetrics();
        int widthDp = Math.round(dm.widthPixels / dm.density);

        // ---- Dock：6 个大磁贴（固定优先，其余按序补齐）
        List<AppEntry> dockApps = dockApps();
        int dockTileW = dockTileWidthDp();
        int dockTileH = dockTileW * 9 / 16;
        for (int i = 0; i < dockApps.size(); i++) {
            View cell = makeCell(dockApps.get(i), dockTileW, dockTileH, i, 0, 0, i);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    dp(dockTileW), ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.leftMargin = dp(18);
            dockLayout.addView(cell, lp);
            dockCells.add(cell);
        }

        // ---- 最近使用行（Dock 上方，最多 8 个）
        renderRecentRow(widthDp);

        // ---- 全部应用网格：5 列
        int cols = 5;
        int spacing = 20;
        int available = widthDp - 112;
        int tileW = (available - (cols - 1) * spacing) / cols;
        int tileH = tileW * 9 / 16;
        for (int start = 0; start < apps.size(); start += cols) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setClipChildren(false);
            row.setClipToPadding(false);
            int end = Math.min(start + cols, apps.size());
            for (int i = start; i < end; i++) {
                int col = i - start;
                View cell = makeCell(apps.get(i), tileW, tileH, i, 1, start / cols, col);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        dp(tileW), ViewGroup.LayoutParams.WRAP_CONTENT);
                if (col > 0) lp.leftMargin = dp(spacing);
                row.addView(cell, lp);
                gridCells.add(cell);
            }
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            rowLp.bottomMargin = dp(16);
            gridContent.addView(row, rowLp);
        }

        // 焦点恢复：当前页里找上次焦点应用，否则该页第一个
        // 从应用返回桌面时优先落到「最近使用」里的那个应用，方便继续观看
        List<View> pageCells;
        if (gridShowing) {
            pageCells = gridCells;
        } else if (focusPreferRecent) {
            pageCells = new ArrayList<View>(recentCells);
            pageCells.addAll(dockCells);
        } else {
            pageCells = new ArrayList<View>(dockCells);
            pageCells.addAll(recentCells);
        }
        focusPreferRecent = false;
        View target = null;
        if (lastFocusedPackage != null) {
            for (View c : pageCells) {
                CellInfo ci = cellInfo.get(c);
                if (ci != null && lastFocusedPackage.equals(ci.pkg)) {
                    target = c;
                    break;
                }
            }
        }
        if (target == null && !pageCells.isEmpty()) {
            target = pageCells.get(0);
        }
        boolean wasFirst = firstRender;
        firstRender = false;
        if (target != null && hasWindowFocus()) {
            final View t = target;
            t.post(new Runnable() {
                @Override
                public void run() {
                    t.requestFocus();
                }
            });
        } else if (wasFirst && target != null) {
            final View t = target;
            t.post(new Runnable() {
                @Override
                public void run() {
                    t.requestFocus();
                }
            });
        }
    }

    // ------------------------------------------------------------ Dock 固定

    private String dockPinsKey() {
        return KEY_DOCK_PINS + "_" + currentProfile().id;
    }

    private List<String> dockPins() {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        String saved = prefs.getString(dockPinsKey(), null);
        if (saved == null && "default".equals(currentProfile().id)) {
            saved = prefs.getString(KEY_DOCK_PINS, "");
        }
        if (saved == null) saved = "";
        List<String> pins = new ArrayList<String>();
        if (saved != null && saved.length() > 0) {
            for (String p : saved.split(",")) {
                if (p.length() > 0) pins.add(p);
            }
        }
        return pins;
    }

    private boolean isPinned(String pkg) {
        return dockPins().contains(pkg);
    }

    /** Dock 应用：已固定在前（保持固定顺序），其余应用按序补齐到 6 个。 */
    private List<AppEntry> dockApps() {
        Map<String, AppEntry> byPkg = new HashMap<String, AppEntry>();
        for (AppEntry a : apps) byPkg.put(a.packageName, a);
        List<AppEntry> result = new ArrayList<AppEntry>();
        for (String pin : dockPins()) {
            AppEntry a = byPkg.get(pin);
            if (a != null && !result.contains(a) && result.size() < 6) {
                result.add(a);
            }
        }
        for (AppEntry a : apps) {
            if (result.size() >= 6) break;
            if (!result.contains(a)) result.add(a);
        }
        return result;
    }

    private void togglePin(AppEntry app) {
        List<String> pins = dockPins();
        if (pins.contains(app.packageName)) {
            pins.remove(app.packageName);
            Toast.makeText(this, "已取消固定：" + app.label,
                    Toast.LENGTH_SHORT).show();
        } else {
            if (pins.size() >= 6) {
                Toast.makeText(this, "Dock 已固定满 6 个，先取消一个",
                        Toast.LENGTH_SHORT).show();
                return;
            }
            pins.add(app.packageName);
            Toast.makeText(this, "已固定到 Dock：" + app.label,
                    Toast.LENGTH_SHORT).show();
        }
        StringBuilder sb = new StringBuilder();
        for (String p : pins) {
            if (sb.length() > 0) sb.append(',');
            sb.append(p);
        }
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString(dockPinsKey(), sb.toString()).apply();
        lastFocusedPackage = app.packageName;
        renderApps();
    }

    // ------------------------------------------------------------ 页面切换

    private CellInfo focusedCellInfo() {
        View f = getCurrentFocus();
        return f != null ? cellInfo.get(f) : null;
    }

    private void goGrid(int fromDockCol) {
        if (gridShowing || gridCells.isEmpty()) return;
        gridShowing = true;
        if (gridBackdrop != null) {
            gridBackdrop.setSource(wallpaperView != null
                    ? wallpaperView.snapshot() : null);
        }
        gridPage.setVisibility(View.VISIBLE);
        gridPage.setAlpha(0f);
        gridPage.setTranslationY(dp(70));
        gridPage.animate().alpha(1f).translationY(0f)
                .setDuration(340).setInterpolator(SMOOTH_EASE).start();
        homePage.animate().alpha(0f).translationY(-dp(40))
                .setDuration(300).setInterpolator(SMOOTH_EASE)
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        if (gridShowing) homePage.setVisibility(View.INVISIBLE);
                    }
                }).start();
        int col = Math.min(Math.max(0, fromDockCol * 5 / 6), 4);
        View target = null;
        for (View c : gridCells) {
            CellInfo ci = cellInfo.get(c);
            if (ci != null && ci.row == 0 && ci.col == col) {
                target = c;
                break;
            }
        }
        if (target == null) target = gridCells.get(0);
        final View t = target;
        gridScroll.scrollTo(0, 0);
        t.post(new Runnable() {
            @Override
            public void run() {
                t.requestFocus();
            }
        });
    }

    private void goHome(int dockCol) {
        if (!gridShowing) return;
        gridShowing = false;
        homePage.setVisibility(View.VISIBLE);
        homePage.setAlpha(0f);
        homePage.setTranslationY(-dp(40));
        homePage.animate().alpha(1f).translationY(0f)
                .setDuration(340).setInterpolator(SMOOTH_EASE).start();
        gridPage.animate().alpha(0f).translationY(dp(70))
                .setDuration(300).setInterpolator(SMOOTH_EASE)
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        if (!gridShowing) gridPage.setVisibility(View.GONE);
                    }
                }).start();
        if (dockCells.isEmpty()) return;
        int col = Math.min(Math.max(0, dockCol), dockCells.size() - 1);
        final View t = dockCells.get(col);
        t.post(new Runnable() {
            @Override
            public void run() {
                t.requestFocus();
            }
        });
    }

    /** 右上状态图标：Wi-Fi/有线连接状态 + 设置齿轮（Canvas 绘制）。 */
    static class StatusView extends View {
        StatusView(Context context) {
            super(context);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float d = getResources().getDisplayMetrics().density;
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setShadowLayer(4 * d, 0, 1.5f * d, 0x80000000);
            boolean online = false;
            try {
                ConnectivityManager cm = (ConnectivityManager)
                        getContext().getSystemService(Context.CONNECTIVITY_SERVICE);
                NetworkInfo ni = cm != null ? cm.getActiveNetworkInfo() : null;
                online = ni != null && ni.isConnected();
            } catch (Exception ignored) {
            }
            // Wi-Fi 弧线
            float cx = 16 * d;
            float cy = 22 * d;
            p.setStrokeWidth(2.6f * d);
            for (int i = 0; i < 3; i++) {
                float r = (5 + i * 5) * d;
                p.setColor(online ? 0xF2FFFFFF : 0x59FFFFFF);
                canvas.drawArc(new android.graphics.RectF(cx - r, cy - r, cx + r, cy + r),
                        -135, 90, false, p);
            }
            p.setStyle(Paint.Style.FILL);
            p.setColor(online ? 0xF2FFFFFF : 0x59FFFFFF);
            canvas.drawCircle(cx, cy, 2.2f * d, p);
            // 设置齿轮（简化：圆环 + 8 齿）
            float gx = 56 * d;
            float gy = 15 * d;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2.4f * d);
            p.setColor(0xD9FFFFFF);
            canvas.drawCircle(gx, gy, 5.2f * d, p);
            for (int i = 0; i < 8; i++) {
                double a = i * Math.PI / 4;
                float x1 = gx + (float) Math.cos(a) * 7.4f * d;
                float y1 = gy + (float) Math.sin(a) * 7.4f * d;
                float x2 = gx + (float) Math.cos(a) * 10f * d;
                float y2 = gy + (float) Math.sin(a) * 10f * d;
                canvas.drawLine(x1, y1, x2, y2, p);
            }
        }
    }

    /** 全部应用页背景：壁纸快照大幅降采样放大 = 虚化，叠暗色渐变。 */
    static class BlurBackdropView extends View {
        private Bitmap blurred;
        private final Paint paint = new Paint(
                Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

        BlurBackdropView(Context context) {
            super(context);
        }

        void setSource(Bitmap src) {
            if (src != null && src.getWidth() > 0) {
                int sw = Math.max(8, src.getWidth() / 28);
                int sh = Math.max(8, src.getHeight() / 28);
                blurred = Bitmap.createScaledBitmap(src, sw, sh, true);
            } else {
                blurred = null;
            }
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int w = getWidth();
            int h = getHeight();
            if (blurred != null) {
                canvas.drawBitmap(blurred, null,
                        new android.graphics.RectF(0, 0, w, h), paint);
            }
            Paint scrim = new Paint();
            scrim.setShader(new LinearGradient(0, 0, 0, h,
                    new int[]{0x8C060B18, 0x66060B18, 0x99060B18},
                    new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, w, h, scrim);
        }
    }

    private View makeCell(final AppEntry app, int tileWDp, int tileHDp, int index,
                          final int page, int row, int col) {
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        cell.setFocusable(true);
        cell.setFocusableInTouchMode(false);
        cell.setClickable(true);
        cell.setLongClickable(true);
        cell.setTag(app.packageName);
        cell.setClipChildren(false);
        cell.setClipToPadding(false);
        CellInfo ci = new CellInfo();
        ci.page = page;
        ci.row = row;
        ci.col = col;
        ci.pkg = app.packageName;
        cellInfo.put(cell, ci);

        final FrameLayout tile = new FrameLayout(this);
        int baseColor = TILE_COLORS[Math.abs(app.packageName.hashCode()) % TILE_COLORS.length];
        tile.setBackground(tileBackground(baseColor, false));
        tile.setClipToOutline(true);
        tile.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View view, android.graphics.Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(16));
            }
        });

        ImageView image = new ImageView(this);
        Bitmap brandTile = TileArt.tileFor(app.packageName);
        if (brandTile != null) {
            // 图标库磁贴优先
            image.setImageBitmap(brandTile);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            tile.addView(image, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
        } else if (app.banner != null) {
            image.setImageDrawable(app.banner);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            tile.addView(image, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
        } else {
            image.setImageDrawable(app.icon);
            image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            int iconSize = dp(Math.min(tileWDp, tileHDp) * 0.72f);
            FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(iconSize, iconSize);
            ilp.gravity = Gravity.CENTER;
            tile.addView(image, ilp);
        }
        // 焦点描边层：盖在磁贴图之上，保证品牌磁贴/banner 时白边也可见
        final View focusRing = new View(this);
        focusRing.setBackground(focusRingBackground(false));
        tile.addView(focusRing, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        cell.addView(tile, new LinearLayout.LayoutParams(dp(tileWDp), dp(tileHDp)));

        // 名称：Dock 页磁贴无标签（名称显示在 Dock 上方）；
        // 网格页仅焦点磁贴下方显示名称，其余透明占位保持行高一致
        final TextView name = new TextView(this);
        name.setText(app.label);
        name.setTextColor(Color.WHITE);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setTextSize(14);
        name.setGravity(Gravity.CENTER);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setShadowLayer(dp(5), 0, dp(1), 0x99000000);
        if (page == 0) {
            name.setVisibility(View.GONE);
        } else if (page == 2) {
            // 最近使用：名称常显（小字），一眼认出继续看哪个
            name.setTextSize(12);
            name.setAlpha(0.92f);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                    dp(tileWDp), ViewGroup.LayoutParams.WRAP_CONTENT);
            nlp.topMargin = dp(6);
            cell.addView(name, nlp);
        } else {
            name.setAlpha(0f);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                    dp(tileWDp), ViewGroup.LayoutParams.WRAP_CONTENT);
            nlp.topMargin = dp(8);
            cell.addView(name, nlp);
        }

        cell.setCameraDistance(dp(900));
        cell.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                tile.setBackground(tileBackground(
                        TILE_COLORS[Math.abs(app.packageName.hashCode()) % TILE_COLORS.length],
                        hasFocus));
                focusRing.setBackground(focusRingBackground(hasFocus));
                if (hasFocus) {
                    // 视差倾斜：按焦点移动方向给一个小角度，再弹性回正
                    int[] loc = new int[2];
                    v.getLocationOnScreen(loc);
                    int cx = loc[0] + v.getWidth() / 2;
                    int cy = loc[1] + v.getHeight() / 2;
                    float tiltY = 0f;
                    float tiltX = 0f;
                    if (lastFocusCenterX >= 0) {
                        tiltY = Math.signum(cx - lastFocusCenterX) * 7f;
                        tiltX = -Math.signum(cy - lastFocusCenterY) * 5f;
                    }
                    lastFocusCenterX = cx;
                    lastFocusCenterY = cy;
                    v.setRotationY(tiltY);
                    v.setRotationX(tiltX);
                    v.animate().cancel();
                    v.animate()
                            .scaleX(1.10f).scaleY(1.10f)
                            .rotationX(0f).rotationY(0f)
                            .translationZ(dp(14))
                            .setDuration(230)
                            .setInterpolator(FOCUS_EASE)
                            .start();
                    v.setElevation(dp(16));
                    v.bringToFront();
                    lastFocusedPackage = app.packageName;
                    lastFocusedView = v;
                    CellInfo info = cellInfo.get(v);
                    if (info != null && info.page == 0) {
                        lastDockCol = info.col;
                        if (dockNameView != null
                                && !app.label.equals(dockNameView.getText().toString())) {
                            dockNameView.setText(app.label);
                            dockNameView.setAlpha(0.25f);
                            dockNameView.setTranslationY(dp(8));
                            dockNameView.animate().alpha(1f).translationY(0f)
                                    .setDuration(200).setInterpolator(SMOOTH_EASE).start();
                        }
                    }
                    if (page == 1) {
                        name.animate().cancel();
                        name.animate().alpha(1f).setDuration(160).start();
                    }
                } else {
                    v.animate().cancel();
                    v.animate()
                            .scaleX(1.0f).scaleY(1.0f)
                            .rotationX(0f).rotationY(0f)
                            .translationZ(0f)
                            .setDuration(180)
                            .setInterpolator(SMOOTH_EASE)
                            .start();
                    v.setElevation(0);
                    if (page == 1) {
                        name.animate().cancel();
                        name.animate().alpha(0f).setDuration(140).start();
                    }
                }
            }
        });
        cell.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                launch(app, v);
            }
        });
        cell.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                showAppMenu(app);
                return true;
            }
        });
        // 开机入场：Dock 磁贴依次淡入上浮
        if (firstRender && page == 0) {
            cell.setAlpha(0f);
            cell.setTranslationY(dp(28));
            cell.animate().alpha(1f).translationY(0f)
                    .setStartDelay(80 + index * 45L)
                    .setDuration(420)
                    .setInterpolator(SMOOTH_EASE)
                    .start();
        }
        return cell;
    }

    private GradientDrawable focusRingBackground(boolean focused) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(0x00000000);
        gd.setCornerRadius(dp(16));
        if (focused) {
            gd.setStroke(dp(3), Color.WHITE);
        } else {
            gd.setStroke(dp(1), 0x33FFFFFF);
        }
        return gd;
    }

    private GradientDrawable tileBackground(int baseColor, boolean focused) {
        int darker = darken(baseColor, 0.72f);
        GradientDrawable gd = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{baseColor, darker});
        gd.setCornerRadius(dp(16));
        if (focused) {
            gd.setStroke(dp(3), Color.WHITE);
        } else {
            gd.setStroke(dp(1), 0x33FFFFFF);
        }
        return gd;
    }

    private int darken(int color, float factor) {
        int r = Math.round(Color.red(color) * factor);
        int g = Math.round(Color.green(color) * factor);
        int b = Math.round(Color.blue(color) * factor);
        return Color.rgb(r, g, b);
    }

    private void updateClock() {
        Date now = new Date();
        String time = new SimpleDateFormat("HH:mm", Locale.CHINA).format(now);
        if (clockView != null) clockView.setText(time);
        if (dateView != null) {
            dateView.setText(new SimpleDateFormat("M月d日 EEEE", Locale.CHINA).format(now));
        }
        if (gridClockView != null) gridClockView.setText(time);
        if (statusView != null) statusView.invalidate();
        updateWidgets();
        updateNowPlaying();
    }

    // ------------------------------------------------------------------ Apps

    private List<AppEntry> loadApps() {
        PackageManager pm = getPackageManager();
        Map<String, AppEntry> map = new HashMap<String, AppEntry>();
        collectApps(pm, Intent.CATEGORY_LEANBACK_LAUNCHER, map);
        collectApps(pm, Intent.CATEGORY_LAUNCHER, map);
        List<AppEntry> list = new ArrayList<AppEntry>(map.values());
        final Collator collator = Collator.getInstance(Locale.CHINA);
        Collections.sort(list, new Comparator<AppEntry>() {
            @Override
            public int compare(AppEntry a, AppEntry b) {
                return collator.compare(a.label, b.label);
            }
        });
        return list;
    }

    private void collectApps(PackageManager pm, String category, Map<String, AppEntry> map) {
        Intent intent = new Intent(Intent.ACTION_MAIN);
        intent.addCategory(category);
        List<ResolveInfo> infos = pm.queryIntentActivities(intent, 0);
        for (ResolveInfo info : infos) {
            String pkg = info.activityInfo.packageName;
            if (pkg.equals(getPackageName()) || map.containsKey(pkg)) {
                continue;
            }
            AppEntry entry = new AppEntry();
            entry.packageName = pkg;
            CharSequence label = info.loadLabel(pm);
            entry.label = label != null ? label.toString() : pkg;
            entry.icon = info.loadIcon(pm);
            ApplicationInfo ai = info.activityInfo.applicationInfo;
            entry.systemApp = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
            try {
                entry.banner = ai.loadBanner(pm);
            } catch (Exception ignored) {
                entry.banner = null;
            }
            map.put(pkg, entry);
        }
    }

    private void launch(AppEntry app, View source) {
        PackageManager pm = getPackageManager();
        Intent intent = pm.getLeanbackLaunchIntentForPackage(app.packageName);
        if (intent == null) {
            intent = pm.getLaunchIntentForPackage(app.packageName);
        }
        if (intent == null) {
            Toast.makeText(this, "无法打开 " + app.label, Toast.LENGTH_SHORT).show();
            return;
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            if (source != null && source.getWidth() > 0) {
                // tvOS 式放大过渡：从磁贴位置放大打开
                Bundle opts = ActivityOptions.makeScaleUpAnimation(
                        source, 0, 0, source.getWidth(), source.getHeight()).toBundle();
                startActivity(intent, opts);
            } else {
                startActivity(intent);
            }
            recordLaunch(app.packageName);
        } catch (Exception e) {
            try {
                startActivity(intent);
                recordLaunch(app.packageName);
            } catch (Exception e2) {
                Toast.makeText(this, "打开失败：" + app.label, Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void showAppMenu(final AppEntry app) {
        final List<String> items = new ArrayList<String>();
        items.add("打开");
        items.add(isPinned(app.packageName) ? "取消固定 Dock" : "固定到 Dock");
        items.add("应用信息");
        if (!app.systemApp) {
            items.add("卸载");
        }
        new TrackedBuilder(this)
                .setTitle(app.label)
                .setItems(items.toArray(new CharSequence[0]),
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                String choice = items.get(which);
                                if ("打开".equals(choice)) {
                                    launch(app, lastFocusedView);
                                } else if (choice.contains("固定")) {
                                    togglePin(app);
                                } else if ("应用信息".equals(choice)) {
                                    Intent i = new Intent(
                                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                                    i.setData(Uri.parse("package:" + app.packageName));
                                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                                    try {
                                        startActivity(i);
                                    } catch (Exception ignored) {
                                    }
                                } else if ("卸载".equals(choice)) {
                                    Intent i = new Intent(Intent.ACTION_DELETE);
                                    i.setData(Uri.parse("package:" + app.packageName));
                                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                                    try {
                                        startActivity(i);
                                    } catch (Exception ignored) {
                                    }
                                }
                            }
                        })
                .show();
    }

    /** 焦点滚动平滑化：拦截系统跳跃式滚动，改 smoothScrollTo。 */
    static class SmoothScrollView extends ScrollView {
        SmoothScrollView(Context context) {
            super(context);
        }

        @Override
        public boolean requestChildRectangleOnScreen(View child, Rect rect, boolean immediate) {
            int childTop = rect.top;
            View v = child;
            while (v != null && v.getParent() instanceof View && v.getParent() != this) {
                v = (View) v.getParent();
                childTop += v.getTop();
            }
            int viewTop = getScrollY();
            int viewBottom = viewTop + getHeight();
            int margin = Math.round(90 * getResources().getDisplayMetrics().density);
            int target = -1;
            if (childTop - margin < viewTop) {
                target = Math.max(0, childTop - margin);
            } else if (childTop + rect.height() + margin > viewBottom) {
                target = childTop + rect.height() + margin - getHeight();
            }
            if (target >= 0 && target != viewTop) {
                smoothScrollTo(0, target);
                return true;
            }
            return false;
        }
    }

    // ------------------------------------------------------------ 档案

    static class Profile {
        String id;
        String name;
        int color;
    }

    static final int[] PROFILE_COLORS = {
            0xFF0A84FF, 0xFFFF9F0A, 0xFF30D158, 0xFFBF5AF2,
            0xFFFF375F, 0xFF64D2FF, 0xFFFFD60A, 0xFF5E5CE6
    };

    private List<Profile> profiles() {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        String saved = prefs.getString(KEY_PROFILES, "");
        List<Profile> list = new ArrayList<Profile>();
        if (saved != null && saved.length() > 0) {
            for (String part : saved.split(";")) {
                String[] f = part.split("\\|", -1);
                if (f.length >= 3 && f[0].length() > 0) {
                    Profile pr = new Profile();
                    pr.id = f[0];
                    pr.name = f[1];
                    try {
                        pr.color = Integer.parseInt(f[2]);
                    } catch (Exception e) {
                        pr.color = PROFILE_COLORS[0];
                    }
                    list.add(pr);
                }
            }
        }
        if (list.isEmpty()) {
            String[] names = {"默认", "家人", "儿童"};
            String[] ids = {"default", "family", "kids"};
            for (int i = 0; i < names.length; i++) {
                Profile pr = new Profile();
                pr.id = ids[i];
                pr.name = names[i];
                pr.color = PROFILE_COLORS[i];
                list.add(pr);
            }
            saveProfiles(list);
        }
        return list;
    }

    private void saveProfiles(List<Profile> list) {
        StringBuilder sb = new StringBuilder();
        for (Profile pr : list) {
            if (sb.length() > 0) sb.append(';');
            sb.append(pr.id).append('|')
                    .append(pr.name.replace("|", "").replace(";", ""))
                    .append('|').append(pr.color);
        }
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString(KEY_PROFILES, sb.toString()).apply();
    }

    private Profile currentProfile() {
        String id = getSharedPreferences(PREFS, MODE_PRIVATE)
                .getString(KEY_CURRENT_PROFILE, "default");
        List<Profile> list = profiles();
        for (Profile pr : list) {
            if (pr.id.equals(id)) return pr;
        }
        return list.get(0);
    }

    private void switchProfile(Profile pr) {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString(KEY_CURRENT_PROFILE, pr.id).apply();
        applyWallpaper();
        scheduleDynamicWallpaper();
        lastFocusedPackage = null;
        renderApps();
        Toast.makeText(this, "已切换档案：" + pr.name, Toast.LENGTH_SHORT).show();
    }

    private void buildProfileChip(FrameLayout home) {
        profileChip = new LinearLayout(this);
        profileChip.setOrientation(LinearLayout.HORIZONTAL);
        profileChip.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable glass = new GradientDrawable();
        glass.setColor(0x330A1220);
        glass.setCornerRadius(dp(20));
        glass.setStroke(dp(1), 0x4DFFFFFF);
        profileChip.setBackground(glass);
        profileChip.setPadding(dp(12), dp(7), dp(16), dp(7));
        profileDot = new View(this);
        profileChip.addView(profileDot, new LinearLayout.LayoutParams(dp(18), dp(18)));
        profileNameView = new TextView(this);
        profileNameView.setTextColor(Color.WHITE);
        profileNameView.setTextSize(15);
        profileNameView.setTypeface(Typeface.DEFAULT_BOLD);
        profileNameView.setShadowLayer(dp(4), 0, dp(1), 0x80000000);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.leftMargin = dp(9);
        profileChip.addView(profileNameView, nlp);
        profileChip.setClickable(true);
        profileChip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showProfileSettings();
            }
        });
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.topMargin = dp(40);
        home.addView(profileChip, lp);
        updateProfileChip();
    }

    private void updateProfileChip() {
        if (profileChip == null) return;
        Profile pr = currentProfile();
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(pr.color);
        dot.setStroke(dp(1), 0x66FFFFFF);
        profileDot.setBackground(dot);
        if (!pr.name.equals(profileNameView.getText().toString())) {
            profileNameView.setText(pr.name);
        }
    }

    private void showProfileSettings() {
        final List<Profile> list = profiles();
        final Profile current = currentProfile();
        List<String> items = new ArrayList<String>();
        for (Profile pr : list) {
            items.add((pr.id.equals(current.id) ? "● " : "○ ") + pr.name
                    + "（独立 Dock 与壁纸）");
        }
        items.add("＋ 新增档案");
        items.add("重命名当前档案（" + current.name + "）");
        items.add("删除当前档案（" + current.name + "）");
        new TrackedBuilder(this)
                .setTitle("档案切换")
                .setItems(items.toArray(new CharSequence[0]),
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                if (which < list.size()) {
                                    Profile pr = list.get(which);
                                    if (!pr.id.equals(current.id)) {
                                        switchProfile(pr);
                                    }
                                } else if (which == list.size()) {
                                    showAddProfile();
                                } else if (which == list.size() + 1) {
                                    showRenameProfile(current);
                                } else {
                                    showDeleteProfile(current);
                                }
                            }
                        })
                .show();
    }

    private void showAddProfile() {
        final EditText input = new EditText(this);
        input.setHint("档案名字，如：爸爸 / 妈妈 / 客人");
        input.setSingleLine(true);
        new TrackedBuilder(this)
                .setTitle("新增档案")
                .setView(input)
                .setPositiveButton("添加", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String name = input.getText().toString().trim()
                                .replace("|", "").replace(";", "");
                        if (name.length() == 0) name = "新档案";
                        List<Profile> list = profiles();
                        Profile pr = new Profile();
                        pr.id = "p" + System.currentTimeMillis();
                        pr.name = name;
                        pr.color = PROFILE_COLORS[list.size() % PROFILE_COLORS.length];
                        list.add(pr);
                        saveProfiles(list);
                        switchProfile(pr);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showRenameProfile(final Profile current) {
        final EditText input = new EditText(this);
        input.setText(current.name);
        input.setSelection(current.name.length());
        input.setSingleLine(true);
        new TrackedBuilder(this)
                .setTitle("重命名档案")
                .setView(input)
                .setPositiveButton("保存", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String name = input.getText().toString().trim()
                                .replace("|", "").replace(";", "");
                        if (name.length() == 0) return;
                        List<Profile> list = profiles();
                        for (Profile pr : list) {
                            if (pr.id.equals(current.id)) pr.name = name;
                        }
                        saveProfiles(list);
                        updateProfileChip();
                        Toast.makeText(MainActivity.this,
                                "档案已改名：" + name, Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showDeleteProfile(final Profile current) {
        final List<Profile> list = profiles();
        if (list.size() <= 1) {
            Toast.makeText(this, "至少保留一个档案", Toast.LENGTH_SHORT).show();
            return;
        }
        new TrackedBuilder(this)
                .setTitle("删除档案")
                .setMessage("删除「" + current.name
                        + "」？它的 Dock 固定和壁纸选择会一并删除，其他档案不受影响。")
                .setPositiveButton("删除", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        List<Profile> remain = new ArrayList<Profile>();
                        for (Profile pr : list) {
                            if (!pr.id.equals(current.id)) remain.add(pr);
                        }
                        saveProfiles(remain);
                        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                                .remove(KEY_DOCK_PINS + "_" + current.id)
                                .remove(KEY_WALLPAPER + "_" + current.id)
                                .apply();
                        switchProfile(remain.get(0));
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // ------------------------------------------------------------ 最近使用 / 继续观看

    static class RecentEntry {
        String pkg;
        long last;
        int count;
    }

    private Map<String, RecentEntry> recentMap() {
        Map<String, RecentEntry> map = new LinkedHashMap<String, RecentEntry>();
        String saved = getSharedPreferences(PREFS, MODE_PRIVATE)
                .getString(KEY_RECENT, "");
        if (saved != null && saved.length() > 0) {
            for (String part : saved.split(";")) {
                String[] f = part.split("\\|", -1);
                if (f.length >= 3 && f[0].length() > 0) {
                    RecentEntry e = new RecentEntry();
                    e.pkg = f[0];
                    try {
                        e.last = Long.parseLong(f[1]);
                        e.count = Integer.parseInt(f[2]);
                    } catch (Exception ignored) {
                        continue;
                    }
                    map.put(e.pkg, e);
                }
            }
        }
        return map;
    }

    void recordLaunch(String pkg) {
        Map<String, RecentEntry> map = recentMap();
        RecentEntry e = map.get(pkg);
        if (e == null) {
            e = new RecentEntry();
            e.pkg = pkg;
            e.count = 0;
            map.put(pkg, e);
        }
        e.last = System.currentTimeMillis();
        e.count++;
        // 只保留最近 30 个，避免记录无限增长
        List<RecentEntry> all = new ArrayList<RecentEntry>(map.values());
        Collections.sort(all, new Comparator<RecentEntry>() {
            @Override
            public int compare(RecentEntry a, RecentEntry b) {
                return Long.compare(b.last, a.last);
            }
        });
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(30, all.size()); i++) {
            RecentEntry r = all.get(i);
            if (sb.length() > 0) sb.append(';');
            sb.append(r.pkg).append('|').append(r.last).append('|').append(r.count);
        }
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString(KEY_RECENT, sb.toString()).apply();
        recentDirty = true;
    }

    /** 最近使用排序：频率按 3 天半衰期衰减 + 近期打开加成，兼顾最近与常用。 */
    private List<AppEntry> recentApps() {
        Map<String, AppEntry> byPkg = new HashMap<String, AppEntry>();
        for (AppEntry a : apps) byPkg.put(a.packageName, a);
        final long now = System.currentTimeMillis();
        List<RecentEntry> entries = new ArrayList<RecentEntry>();
        for (RecentEntry e : recentMap().values()) {
            if (byPkg.containsKey(e.pkg)) entries.add(e);
        }
        Collections.sort(entries, new Comparator<RecentEntry>() {
            @Override
            public int compare(RecentEntry a, RecentEntry b) {
                double sa = recentScore(a, now);
                double sb = recentScore(b, now);
                if (sa != sb) return sa > sb ? -1 : 1;
                return Long.compare(b.last, a.last);
            }
        });
        List<AppEntry> result = new ArrayList<AppEntry>();
        for (int i = 0; i < Math.min(8, entries.size()); i++) {
            result.add(byPkg.get(entries.get(i).pkg));
        }
        return result;
    }

    private double recentScore(RecentEntry e, long now) {
        double ageDays = Math.max(0, now - e.last) / 86400000.0;
        double score = e.count * Math.pow(0.5, ageDays / 3.0);
        if (ageDays < 1.0 / 24) score += 2.0;
        else if (ageDays < 1) score += 1.0;
        return score;
    }

    private void buildRecentRow(FrameLayout home) {
        recentBox = new LinearLayout(this);
        recentBox.setOrientation(LinearLayout.VERTICAL);
        recentBox.setClipChildren(false);
        recentBox.setClipToPadding(false);
        recentBox.setVisibility(View.GONE);
        TextView label = new TextView(this);
        label.setText("最近使用");
        label.setTextColor(0xD9FFFFFF);
        label.setTextSize(14);
        label.setTypeface(Typeface.DEFAULT_BOLD);
        label.setLetterSpacing(0.08f);
        label.setShadowLayer(dp(4), 0, dp(1), 0x80000000);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.leftMargin = dp(4);
        llp.bottomMargin = dp(8);
        recentBox.addView(label, llp);
        recentRow = new LinearLayout(this);
        recentRow.setOrientation(LinearLayout.HORIZONTAL);
        recentRow.setClipChildren(false);
        recentRow.setClipToPadding(false);
        recentBox.addView(recentRow);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        // Dock 上方：给焦点应用名留出高度
        lp.bottomMargin = dockBottomMargin() + dockHeightDp() + dp(46);
        home.addView(recentBox, lp);

        nowPlayingView = new TextView(this);
        nowPlayingView.setTextColor(Color.WHITE);
        nowPlayingView.setTextSize(15);
        nowPlayingView.setTypeface(Typeface.DEFAULT_BOLD);
        nowPlayingView.setSingleLine(true);
        nowPlayingView.setEllipsize(TextUtils.TruncateAt.END);
        nowPlayingView.setMaxWidth(dp(640));
        GradientDrawable pill = new GradientDrawable();
        pill.setColor(0x400A1220);
        pill.setCornerRadius(dp(20));
        pill.setStroke(dp(1), 0x4DFFFFFF);
        nowPlayingView.setBackground(pill);
        nowPlayingView.setPadding(dp(18), dp(8), dp(18), dp(8));
        nowPlayingView.setShadowLayer(dp(4), 0, dp(1), 0x80000000);
        nowPlayingView.setVisibility(View.GONE);
        nowPlayingView.setFocusable(true);
        nowPlayingView.setClickable(true);
        nowPlayingView.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (nowPlayingPkg == null) return;
                for (AppEntry a : apps) {
                    if (a.packageName.equals(nowPlayingPkg)) {
                        launch(a, v);
                        return;
                    }
                }
                Intent i = getPackageManager()
                        .getLaunchIntentForPackage(nowPlayingPkg);
                if (i != null) {
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    try {
                        startActivity(i);
                        recordLaunch(nowPlayingPkg);
                    } catch (Exception ignored) {
                    }
                }
            }
        });
        nowPlayingView.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(hasFocus ? 0x66FFFFFF : 0x400A1220);
                bg.setCornerRadius(dp(20));
                bg.setStroke(dp(hasFocus ? 2 : 1),
                        hasFocus ? Color.WHITE : 0x4DFFFFFF);
                v.setBackground(bg);
                v.animate().scaleX(hasFocus ? 1.04f : 1f)
                        .scaleY(hasFocus ? 1.04f : 1f)
                        .setDuration(180).setInterpolator(SMOOTH_EASE).start();
            }
        });
        FrameLayout.LayoutParams nlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        nlp.bottomMargin = dockBottomMargin() + dockHeightDp() + dp(46) + dp(104);
        home.addView(nowPlayingView, nlp);
    }

    private void renderRecentRow(int widthDp) {
        if (recentBox == null || recentRow == null) return;
        List<AppEntry> recent = recentApps();
        if (recent.isEmpty()) {
            recentBox.setVisibility(View.GONE);
            return;
        }
        recentBox.setVisibility(View.VISIBLE);
        int spacing = 12;
        int tileW = (widthDp - 112 - 7 * spacing) / 8;
        tileW = Math.min(tileW, 150);
        int tileH = tileW * 9 / 16;
        for (int i = 0; i < recent.size(); i++) {
            View cell = makeCell(recent.get(i), tileW, tileH, i, 2, 0, i);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    dp(tileW), ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.leftMargin = dp(spacing);
            recentRow.addView(cell, lp);
            recentCells.add(cell);
        }
    }

    private boolean hasNotificationAccess() {
        try {
            String enabled = android.provider.Settings.Secure.getString(
                    getContentResolver(), "enabled_notification_listeners");
            return enabled != null && enabled.contains(getPackageName());
        } catch (Exception e) {
            return false;
        }
    }

    private void showNowPlayingSettings() {
        ensureComponentEnabled(MediaListenerService.class);
        if (hasNotificationAccess()) {
            Toast.makeText(this, "已授权，正在播放时会显示标题",
                    Toast.LENGTH_SHORT).show();
            updateNowPlaying();
            return;
        }
        new TrackedBuilder(this)
                .setTitle("正在播放标题")
                .setMessage("给「电视桌面」开通知使用权后，桌面能显示其他应用"
                        + "正在播放的标题（继续观看）。本桌面不读通知内容。"
                        + "不授权也不影响其他功能。")
                .setPositiveButton("去授权", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        try {
                            Intent i = new Intent(
                                    "android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS");
                            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            startActivity(i);
                        } catch (Exception e) {
                            Toast.makeText(MainActivity.this,
                                    "打不开系统授权页", Toast.LENGTH_SHORT).show();
                        }
                    }
                })
                .setNegativeButton("以后再说", null)
                .show();
    }

    /** 读正在播放的媒体标题；没通知使用权时静默跳过，绝不崩。 */
    private void updateNowPlaying() {
        if (nowPlayingView == null) return;
        try {
            MediaSessionManager msm = (MediaSessionManager)
                    getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (msm == null) {
                nowPlayingView.setVisibility(View.GONE);
                return;
            }
            List<MediaController> controllers = msm.getActiveSessions(
                    new ComponentName(this, MediaListenerService.class));
            MediaController best = null;
            String bestTitle = null;
            String bestArtist = null;
            for (MediaController c : controllers) {
                MediaMetadata md = c.getMetadata();
                if (md == null) continue;
                String title = md.getString(MediaMetadata.METADATA_KEY_TITLE);
                if (title == null || title.length() == 0) {
                    title = md.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
                }
                if (title == null || title.length() == 0) continue;
                PlaybackState state = c.getPlaybackState();
                boolean playing = state != null
                        && state.getState() == PlaybackState.STATE_PLAYING;
                if (best == null || playing) {
                    best = c;
                    bestTitle = title;
                    bestArtist = md.getString(MediaMetadata.METADATA_KEY_ARTIST);
                    if (playing) break;
                }
            }
            if (best == null) {
                nowPlayingPkg = null;
                nowPlayingView.setVisibility(View.GONE);
                return;
            }
            nowPlayingPkg = best.getPackageName();
            String text = "▶ 正在播放：" + bestTitle
                    + (bestArtist != null && bestArtist.length() > 0
                    ? " — " + bestArtist : "");
            if (!text.equals(nowPlayingView.getText().toString())) {
                nowPlayingView.setText(text);
            }
            nowPlayingView.setVisibility(View.VISIBLE);
        } catch (SecurityException e) {
            // 没有通知使用权：静默跳过
            nowPlayingView.setVisibility(View.GONE);
        } catch (Exception e) {
            nowPlayingView.setVisibility(View.GONE);
        }
    }

    // ------------------------------------------------------------ 小组件

    static final String[] CITY_NAMES = {
            "北京", "上海", "广州", "深圳", "成都", "杭州",
            "武汉", "西安", "南京", "重庆", "香港", "台北"
    };
    private static final double[][] CITY_COORDS = {
            {39.9042, 116.4074}, {31.2304, 121.4737}, {23.1291, 113.2644},
            {22.5431, 114.0579}, {30.5728, 104.0668}, {30.2741, 120.1551},
            {30.5928, 114.3055}, {34.3416, 108.9398}, {32.0603, 118.7969},
            {29.4316, 106.9123}, {22.3193, 114.1694}, {25.0330, 121.5654}
    };

    private int widgetsMask() {
        return getSharedPreferences(PREFS, MODE_PRIVATE)
                .getInt(KEY_WIDGETS_MASK, 0xF);
    }

    private void buildWidgetCard(FrameLayout home) {
        widgetCard = new LinearLayout(this);
        widgetCard.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable glass = new GradientDrawable();
        glass.setColor(0x2E0A1220);
        glass.setCornerRadius(dp(22));
        glass.setStroke(dp(1), 0x40FFFFFF);
        widgetCard.setBackground(glass);
        widgetCard.setPadding(dp(20), dp(14), dp(20), dp(14));
        weatherView = widgetLine(17, true);
        lunarView = widgetLine(15, false);
        networkView = widgetLine(15, false);
        storageView = widgetLine(15, false);
        widgetCard.addView(weatherView);
        widgetCard.addView(lunarView);
        widgetCard.addView(networkView);
        widgetCard.addView(storageView);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                dp(330), ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.TOP | Gravity.END;
        lp.rightMargin = dp(56);
        lp.topMargin = dp(92);
        home.addView(widgetCard, lp);
        updateWidgets();
    }

    private TextView widgetLine(int sizeSp, boolean bold) {
        TextView tv = new TextView(this);
        tv.setTextColor(bold ? Color.WHITE : 0xE6FFFFFF);
        tv.setTextSize(sizeSp);
        if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setShadowLayer(dp(4), 0, dp(1), 0x80000000);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(3);
        lp.bottomMargin = dp(3);
        tv.setLayoutParams(lp);
        return tv;
    }

    private void setWidgetText(TextView tv, String text) {
        if (tv == null) return;
        if (text == null || text.length() == 0) {
            tv.setVisibility(View.GONE);
            return;
        }
        tv.setVisibility(View.VISIBLE);
        if (!text.equals(tv.getText().toString())) {
            tv.setText(text);
        }
    }

    private void updateWidgets() {
        if (widgetCard == null) return;
        int mask = widgetsMask();
        widgetCard.setVisibility(mask == 0 ? View.GONE : View.VISIBLE);
        if (mask == 0) return;
        setWidgetText(weatherView, (mask & 1) != 0 ? weatherSummary() : null);
        setWidgetText(lunarView, (mask & 2) != 0 ? lunarSummary() : null);
        setWidgetText(networkView, (mask & 4) != 0 ? networkSummary() : null);
        setWidgetText(storageView, (mask & 8) != 0 ? storageSummary() : null);
    }

    private void showWidgetSettings() {
        final String[] labels = {"天气（Open-Meteo）", "农历日期", "网络状态", "存储空间"};
        final boolean[] checked = new boolean[4];
        int mask = widgetsMask();
        for (int i = 0; i < 4; i++) checked[i] = (mask & (1 << i)) != 0;
        new TrackedBuilder(this)
                .setTitle("小组件开关")
                .setMultiChoiceItems(labels, checked,
                        new DialogInterface.OnMultiChoiceClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which,
                                                boolean isChecked) {
                                checked[which] = isChecked;
                                int next = 0;
                                for (int i = 0; i < 4; i++) {
                                    if (checked[i]) next |= (1 << i);
                                }
                                getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                                        .putInt(KEY_WIDGETS_MASK, next).apply();
                                updateWidgets();
                                if ((next & 1) != 0) maybeFetchWeather();
                            }
                        })
                .setPositiveButton("完成", null)
                .show();
    }

    // ---- 天气（Open-Meteo，免费无 key，缓存 30 分钟，失败显示上次）

    private String weatherCityName() {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        int idx = prefs.getInt(KEY_WEATHER_CITY, 0);
        if (idx < 0 || idx >= CITY_NAMES.length) {
            String custom = prefs.getString(KEY_WEATHER_CUSTOM, "");
            return custom != null && custom.length() > 0
                    ? "自定义（" + custom + "）" : CITY_NAMES[0];
        }
        return CITY_NAMES[idx];
    }

    private double[] weatherCoords() {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        int idx = prefs.getInt(KEY_WEATHER_CITY, 0);
        if (idx >= 0 && idx < CITY_COORDS.length) return CITY_COORDS[idx];
        String custom = prefs.getString(KEY_WEATHER_CUSTOM, "");
        if (custom != null) {
            String[] f = custom.split(",");
            if (f.length == 2) {
                try {
                    return new double[]{
                            Double.parseDouble(f[0].trim()),
                            Double.parseDouble(f[1].trim())};
                } catch (Exception ignored) {
                }
            }
        }
        return CITY_COORDS[0];
    }

    private String weatherCityKey() {
        double[] c = weatherCoords();
        return c[0] + "," + c[1];
    }

    private String weatherSummary() {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        String summary = prefs.getString(KEY_WEATHER_SUMMARY, "");
        String key = prefs.getString(KEY_WEATHER_CITY_KEY, "");
        if (summary != null && summary.length() > 0
                && weatherCityKey().equals(key)) {
            return summary;
        }
        if (weatherFetchFailed && !weatherFetching) return null; // 失败且无缓存则不显示
        return weatherCityName() + " · 天气加载中…";
    }

    private void maybeFetchWeather() {
        if ((widgetsMask() & 1) == 0) return;
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        long time = prefs.getLong(KEY_WEATHER_TIME, 0);
        String key = prefs.getString(KEY_WEATHER_CITY_KEY, "");
        if (weatherFetching) return;
        if (weatherCityKey().equals(key)
                && System.currentTimeMillis() - time < WEATHER_CACHE_MS) {
            return;
        }
        weatherFetching = true;
        final double[] coords = weatherCoords();
        final String cityKey = weatherCityKey();
        final String cityName = weatherCityName();
        new Thread(new Runnable() {
            @Override
            public void run() {
                String summary = fetchWeather(coords, cityName);
                weatherFetching = false;
                if (summary == null) {
                    weatherFetchFailed = true; // 失败保留上次缓存，无缓存则隐藏该行
                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            updateWidgets();
                        }
                    });
                    return;
                }
                weatherFetchFailed = false;
                getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                        .putString(KEY_WEATHER_SUMMARY, summary)
                        .putString(KEY_WEATHER_CITY_KEY, cityKey)
                        .putLong(KEY_WEATHER_TIME, System.currentTimeMillis())
                        .apply();
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        updateWidgets();
                    }
                });
            }
        }).start();
    }

    private String fetchWeather(double[] coords, String cityName) {
        HttpURLConnection conn = null;
        try {
            String url = "https://api.open-meteo.com/v1/forecast?latitude="
                    + coords[0] + "&longitude=" + coords[1]
                    + "&current=temperature_2m,weather_code"
                    + "&daily=temperature_2m_max,temperature_2m_min"
                    + "&timezone=auto&forecast_days=1";
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(8000);
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(conn.getInputStream(), "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) sb.append(line);
            reader.close();
            JSONObject root = new JSONObject(sb.toString());
            JSONObject current = root.getJSONObject("current");
            double temp = current.getDouble("temperature_2m");
            int code = current.getInt("weather_code");
            JSONObject daily = root.getJSONObject("daily");
            double hi = daily.getJSONArray("temperature_2m_max").getDouble(0);
            double lo = daily.getJSONArray("temperature_2m_min").getDouble(0);
            return cityName + " " + Math.round(temp) + "° "
                    + weatherCodeText(code)
                    + " · " + Math.round(lo) + "°~" + Math.round(hi) + "°";
        } catch (Exception e) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private String weatherCodeText(int code) {
        switch (code) {
            case 0: return "晴";
            case 1: return "晴间多云";
            case 2: return "多云";
            case 3: return "阴";
            case 45:
            case 48: return "雾";
            case 51:
            case 53:
            case 55: return "毛毛雨";
            case 56:
            case 57: return "冻毛毛雨";
            case 61: return "小雨";
            case 63: return "中雨";
            case 65: return "大雨";
            case 66:
            case 67: return "冻雨";
            case 71: return "小雪";
            case 73: return "中雪";
            case 75: return "大雪";
            case 77: return "雪粒";
            case 80: return "阵雨";
            case 81: return "强阵雨";
            case 82: return "暴雨";
            case 85:
            case 86: return "阵雪";
            case 95: return "雷阵雨";
            case 96:
            case 99: return "雷阵雨伴冰雹";
            default: return "";
        }
    }

    private void showWeatherCitySettings() {
        String[] labels = new String[CITY_NAMES.length + 1];
        System.arraycopy(CITY_NAMES, 0, labels, 0, CITY_NAMES.length);
        labels[labels.length - 1] = "自定义经纬度…";
        int current = getSharedPreferences(PREFS, MODE_PRIVATE)
                .getInt(KEY_WEATHER_CITY, 0);
        int checked = current >= 0 && current < CITY_NAMES.length
                ? current : labels.length - 1;
        new TrackedBuilder(this)
                .setTitle("天气城市")
                .setSingleChoiceItems(labels, checked,
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                dialog.dismiss();
                                if (which == CITY_NAMES.length) {
                                    showCustomCoords();
                                    return;
                                }
                                getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                                        .putInt(KEY_WEATHER_CITY, which)
                                        .putLong(KEY_WEATHER_TIME, 0)
                                        .apply();
                                updateWidgets();
                                maybeFetchWeather();
                            }
                        })
                .show();
    }

    private void showCustomCoords() {
        final EditText input = new EditText(this);
        input.setHint("纬度,经度，如 31.23,121.47");
        input.setSingleLine(true);
        String saved = getSharedPreferences(PREFS, MODE_PRIVATE)
                .getString(KEY_WEATHER_CUSTOM, "");
        if (saved != null && saved.length() > 0) input.setText(saved);
        new TrackedBuilder(this)
                .setTitle("自定义经纬度")
                .setView(input)
                .setPositiveButton("保存", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String text = input.getText().toString().trim()
                                .replace("，", ",");
                        String[] f = text.split(",");
                        boolean ok = false;
                        if (f.length == 2) {
                            try {
                                double lat = Double.parseDouble(f[0].trim());
                                double lon = Double.parseDouble(f[1].trim());
                                ok = lat >= -90 && lat <= 90
                                        && lon >= -180 && lon <= 180;
                            } catch (Exception ignored) {
                            }
                        }
                        if (!ok) {
                            Toast.makeText(MainActivity.this,
                                    "格式不对，应为 纬度,经度", Toast.LENGTH_LONG).show();
                            return;
                        }
                        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                                .putInt(KEY_WEATHER_CITY, -1)
                                .putString(KEY_WEATHER_CUSTOM, text)
                                .putLong(KEY_WEATHER_TIME, 0)
                                .apply();
                        updateWidgets();
                        maybeFetchWeather();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // ---- 农历（系统 ICU ChineseCalendar，API 24+；旧系统静默不显示）

    private String lunarSummary() {
        if (Build.VERSION.SDK_INT < 24) return null;
        String today = new SimpleDateFormat("yyyyMMdd", Locale.CHINA)
                .format(new Date());
        if (today.equals(lunarCacheDay)) return lunarCacheText;
        try {
            Class<?> cc = Class.forName("android.icu.util.ChineseCalendar");
            Object cal = cc.newInstance();
            java.lang.reflect.Method get = cc.getMethod("get", int.class);
            int cyclicYear = (Integer) get.invoke(cal, java.util.Calendar.YEAR);
            int month = (Integer) get.invoke(cal, java.util.Calendar.MONTH);
            int day = (Integer) get.invoke(cal, java.util.Calendar.DAY_OF_MONTH);
            int leapField = cc.getField("IS_LEAP_MONTH").getInt(null);
            boolean leap = (Integer) get.invoke(cal, leapField) != 0;
            String[] stems = {"甲", "乙", "丙", "丁", "戊", "己", "庚", "辛", "壬", "癸"};
            String[] branches = {"子", "丑", "寅", "卯", "辰", "巳",
                    "午", "未", "申", "酉", "戌", "亥"};
            String[] zodiac = {"鼠", "牛", "虎", "兔", "龙", "蛇",
                    "马", "羊", "猴", "鸡", "狗", "猪"};
            String[] months = {"正月", "二月", "三月", "四月", "五月", "六月",
                    "七月", "八月", "九月", "十月", "冬月", "腊月"};
            String[] days = {"初一", "初二", "初三", "初四", "初五", "初六", "初七",
                    "初八", "初九", "初十", "十一", "十二", "十三", "十四", "十五",
                    "十六", "十七", "十八", "十九", "二十", "廿一", "廿二", "廿三",
                    "廿四", "廿五", "廿六", "廿七", "廿八", "廿九", "三十"};
            int idx = ((cyclicYear - 1) % 60 + 60) % 60;
            if (month < 0 || month > 11 || day < 1 || day > 30) return null;
            lunarCacheDay = today;
            lunarCacheText = "农历" + (leap ? "闰" : "") + months[month]
                    + days[day - 1]
                    + " · " + stems[idx % 10] + branches[idx % 12]
                    + zodiac[idx % 12] + "年";
            return lunarCacheText;
        } catch (Exception e) {
            return null;
        }
    }

    // ---- 网络状态 / 存储空间

    private String networkSummary() {
        String type = "未连接";
        try {
            ConnectivityManager cm = (ConnectivityManager)
                    getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm != null && Build.VERSION.SDK_INT >= 23) {
                android.net.Network network = cm.getActiveNetwork();
                NetworkCapabilities caps = network != null
                        ? cm.getNetworkCapabilities(network) : null;
                if (caps != null) {
                    if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                        type = "Wi-Fi";
                    } else if (caps.hasTransport(
                            NetworkCapabilities.TRANSPORT_ETHERNET)) {
                        type = "以太网";
                    } else if (caps.hasTransport(
                            NetworkCapabilities.TRANSPORT_CELLULAR)) {
                        type = "移动网络";
                    } else {
                        type = "已连接";
                    }
                }
            } else if (cm != null) {
                NetworkInfo ni = cm.getActiveNetworkInfo();
                if (ni != null && ni.isConnected()) {
                    type = ni.getType() == ConnectivityManager.TYPE_WIFI
                            ? "Wi-Fi" : "已连接";
                }
            }
        } catch (Exception ignored) {
        }
        String ip = localIpv4();
        return "网络 " + type + (ip != null ? " · " + ip : "");
    }

    static String localIpv4() {
        String fallback = null;
        try {
            Enumeration<NetworkInterface> ifaces =
                    NetworkInterface.getNetworkInterfaces();
            while (ifaces != null && ifaces.hasMoreElements()) {
                NetworkInterface iface = ifaces.nextElement();
                if (!iface.isUp() || iface.isLoopback()) continue;
                Enumeration<InetAddress> addrs = iface.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    if (addr instanceof Inet4Address && !addr.isLoopbackAddress()) {
                        String name = iface.getName();
                        if (name != null && (name.startsWith("wlan")
                                || name.startsWith("eth"))) {
                            return addr.getHostAddress();
                        }
                        if (fallback == null) fallback = addr.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return fallback;
    }

    private String storageSummary() {
        try {
            StatFs fs = new StatFs(Environment.getDataDirectory().getPath());
            long total = fs.getTotalBytes();
            long free = fs.getAvailableBytes();
            return String.format(Locale.CHINA, "存储 可用 %.1f GB / 共 %.1f GB",
                    free / 1073741824.0, total / 1073741824.0);
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------------ 隐私清理

    private void showPrivacyCleaner() {
        Toast.makeText(this, "正在扫描广告 / 推送 / 推荐 / 统计类系统应用…",
                Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<Privacy.Candidate> candidates = Privacy.scan(MainActivity.this);
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        showPrivacyCandidates(candidates);
                    }
                });
            }
        }).start();
    }

    private void showPrivacyCandidates(final List<Privacy.Candidate> candidates) {
        if (candidates.isEmpty()) {
            new TrackedBuilder(this)
                    .setTitle("隐私清理")
                    .setMessage("没扫描到广告 / 推送 / 推荐 / 统计类系统应用。\n\n"
                            + "说明：只列已知清单与包名关键词命中的系统应用；"
                            + "桌面本体、信号源、遥控器服务、设置、应用商店永不列出。")
                    .setPositiveButton("知道了", null)
                    .show();
            return;
        }
        String[] labels = new String[candidates.size()];
        final boolean[] checked = new boolean[candidates.size()];
        for (int i = 0; i < candidates.size(); i++) {
            Privacy.Candidate c = candidates.get(i);
            labels[i] = c.label + (c.enabled ? "" : "（已禁用）")
                    + "\n" + c.pkg + "\n" + c.reason;
            checked[i] = false; // 默认不勾选，用户逐个确认
        }
        new TrackedBuilder(this)
                .setTitle("隐私清理（勾选后确认，不会自动禁用）")
                .setMultiChoiceItems(labels, checked,
                        new DialogInterface.OnMultiChoiceClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which,
                                                boolean isChecked) {
                                checked[which] = isChecked;
                            }
                        })
                .setPositiveButton("尝试禁用所选",
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                List<Privacy.Candidate> selected =
                                        selectedCandidates(candidates, checked);
                                if (selected.isEmpty()) {
                                    Toast.makeText(MainActivity.this,
                                            "先勾选要禁用的应用", Toast.LENGTH_SHORT).show();
                                    return;
                                }
                                confirmDisable(selected);
                            }
                        })
                .setNeutralButton("生成 ADB 命令",
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                List<Privacy.Candidate> selected =
                                        selectedCandidates(candidates, checked);
                                if (selected.isEmpty()) {
                                    Toast.makeText(MainActivity.this,
                                            "先勾选应用再生成命令", Toast.LENGTH_SHORT).show();
                                    return;
                                }
                                showAdbCommands(selected, null);
                            }
                        })
                .setNegativeButton("取消", null)
                .show();
    }

    private List<Privacy.Candidate> selectedCandidates(
            List<Privacy.Candidate> candidates, boolean[] checked) {
        List<Privacy.Candidate> selected = new ArrayList<Privacy.Candidate>();
        for (int i = 0; i < candidates.size(); i++) {
            if (checked[i]) selected.add(candidates.get(i));
        }
        return selected;
    }

    private void confirmDisable(final List<Privacy.Candidate> selected) {
        StringBuilder sb = new StringBuilder();
        for (Privacy.Candidate c : selected) {
            sb.append("· ").append(c.label).append("（").append(c.pkg).append("）\n");
        }
        new TrackedBuilder(this)
                .setTitle("确认禁用 " + selected.size() + " 个应用？")
                .setMessage(sb.toString()
                        + "\n禁用可逆（恢复命令会一并给出）。普通应用权限大概率"
                        + "会被系统拒绝，失败时会生成 ADB 命令供电脑执行。")
                .setPositiveButton("确认尝试禁用",
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                tryDisable(selected);
                            }
                        })
                .setNegativeButton("取消", null)
                .show();
    }

    /** 尝试以本应用权限执行 pm disable-user；大概率被拒，失败生成 ADB 命令。 */
    private void tryDisable(final List<Privacy.Candidate> selected) {
        Toast.makeText(this, "正在尝试禁用…", Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<Privacy.Candidate> failed =
                        new ArrayList<Privacy.Candidate>();
                int ok = 0;
                for (Privacy.Candidate c : selected) {
                    if (execPmDisable(c.pkg)) {
                        ok++;
                    } else {
                        failed.add(c);
                    }
                }
                final int okCount = ok;
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        String note = okCount > 0
                                ? "已直接禁用 " + okCount + " 个。"
                                : "本应用权限不足，未能直接禁用（属正常情况）。";
                        if (!failed.isEmpty()) {
                            note += "\n以下 " + failed.size()
                                    + " 个请用电脑 ADB 执行禁用命令：";
                            showAdbCommands(failed, note);
                        } else {
                            showAdbCommands(selected, note
                                    + "\n如需恢复，用下面的恢复命令：");
                        }
                    }
                });
            }
        }).start();
    }

    private boolean execPmDisable(String pkg) {
        Process process = null;
        try {
            process = new ProcessBuilder(
                    "pm", "disable-user", "--user", "0", pkg)
                    .redirectErrorStream(true).start();
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), "UTF-8"));
            StringBuilder out = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) out.append(line);
            reader.close();
            int code = process.waitFor();
            return code == 0 && out.toString().contains("disabled");
        } catch (Exception e) {
            return false;
        } finally {
            if (process != null) process.destroy();
        }
    }

    private void showAdbCommands(List<Privacy.Candidate> list, String note) {
        final StringBuilder disable = new StringBuilder();
        final StringBuilder enable = new StringBuilder();
        for (Privacy.Candidate c : list) {
            disable.append("adb shell pm disable-user --user 0 ")
                    .append(c.pkg).append('\n');
            enable.append("adb shell pm enable ").append(c.pkg).append('\n');
        }
        TextView text = new TextView(this);
        text.setText((note != null ? note + "\n\n" : "")
                + "禁用命令（电脑与电视同网络，adb connect 电视IP:5555 后执行）：\n"
                + disable
                + "\n恢复命令（想还原时执行）：\n" + enable);
        text.setTextSize(13);
        text.setTextIsSelectable(true);
        text.setPadding(dp(24), dp(16), dp(24), dp(16));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(text);
        new TrackedBuilder(this)
                .setTitle("ADB 命令")
                .setView(scroll)
                .setPositiveButton("复制禁用命令",
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                copyToClipboard("禁用命令", disable.toString().trim());
                            }
                        })
                .setNeutralButton("复制恢复命令",
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                copyToClipboard("恢复命令", enable.toString().trim());
                            }
                        })
                .setNegativeButton("关闭", null)
                .show();
    }

    private void copyToClipboard(String label, String text) {
        try {
            ClipboardManager cm = (ClipboardManager)
                    getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText(label, text));
                Toast.makeText(this, label + "已复制", Toast.LENGTH_SHORT).show();
            }
        } catch (Exception e) {
            Toast.makeText(this, "复制失败，请长按文本手动复制",
                    Toast.LENGTH_SHORT).show();
        }
    }

    // ------------------------------------------------------------- Wallpaper

    /** 壁纸层：内置场景代码绘制或必应壁纸位图，均预渲染缓存、零滚动开销。 */
    static class WallpaperView extends View {
        private int sceneId = 0;
        private Bitmap bitmapOverride;
        private Bitmap cached;
        private boolean animated = false;
        private Bitmap particleBase;
        private final float[][] particles = new float[130][4]; // x,y,r,speed
        private final Paint particlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private long animStart;

        WallpaperView(Context context) {
            super(context);
            java.util.Random rnd = new java.util.Random(42L);
            for (int i = 0; i < particles.length; i++) {
                particles[i][0] = rnd.nextFloat();
                particles[i][1] = rnd.nextFloat();
                particles[i][2] = 0.8f + rnd.nextFloat() * 2.2f;
                particles[i][3] = 0.004f + rnd.nextFloat() * 0.014f;
            }
        }

        /** 星空粒子动态壁纸：Canvas 低功耗动画（约 30fps，失焦自动停）。 */
        void setAnimated(boolean on) {
            animated = on;
            if (on) {
                animStart = System.currentTimeMillis();
                particleBase = null;
                invalidate();
            }
        }

        /** 当前壁纸位图快照（供全部应用页虚化打底）；动态/系统壁纸返回 null。 */
        Bitmap snapshot() {
            if (animated) return null;
            if (cached != null) return cached;
            if (getWidth() > 0 && getHeight() > 0) {
                cached = compose(getWidth(), getHeight());
                return cached;
            }
            return null;
        }

        void setScene(int id) {
            sceneId = id;
            bitmapOverride = null;
            rebuild();
        }

        void setBitmap(Bitmap bmp) {
            bitmapOverride = bmp;
            rebuild();
        }

        private void rebuild() {
            int w = getWidth();
            int h = getHeight();
            if (w > 0 && h > 0) {
                cached = compose(w, h);
            } else {
                cached = null;
            }
            invalidate();
        }

        private Bitmap compose(int w, int h) {
            if (bitmapOverride == null) {
                return Wallpapers.render(sceneId, w, h);
            }
            // 必应图居中裁剪铺满 + 底部压暗保白字层次
            Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565);
            Canvas canvas = new Canvas(out);
            float scale = Math.max((float) w / bitmapOverride.getWidth(),
                    (float) h / bitmapOverride.getHeight());
            float dw = bitmapOverride.getWidth() * scale;
            float dh = bitmapOverride.getHeight() * scale;
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            canvas.drawBitmap(bitmapOverride, null,
                    new android.graphics.RectF((w - dw) / 2f, (h - dh) / 2f,
                            (w + dw) / 2f, (h + dh) / 2f), paint);
            paint.setShader(new LinearGradient(0, 0, 0, h,
                    new int[]{0x33000000, 0x00000000, 0x59000000},
                    new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, w, h, paint);
            return out;
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            if (w > 0 && h > 0) {
                cached = compose(w, h);
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (animated && getWidth() > 0 && getHeight() > 0) {
                drawParticles(canvas);
                if (isShown() && hasWindowFocus()) {
                    postInvalidateDelayed(33L);
                }
                return;
            }
            if (cached != null) {
                canvas.drawBitmap(cached, 0, 0, null);
            } else if (getWidth() > 0 && getHeight() > 0) {
                cached = compose(getWidth(), getHeight());
                canvas.drawBitmap(cached, 0, 0, null);
            }
        }

        private void drawParticles(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (particleBase == null
                    || particleBase.getWidth() != w
                    || particleBase.getHeight() != h) {
                particleBase = Wallpapers.render(4, w, h);
            }
            canvas.drawBitmap(particleBase, 0, 0, null);
            float t = (System.currentTimeMillis() - animStart) / 1000f;
            // 流动光晕
            for (int i = 0; i < 3; i++) {
                float cx = w * (0.5f + 0.36f
                        * (float) Math.sin(t * 0.11f + i * 2.1f));
                float cy = h * (0.45f + 0.30f
                        * (float) Math.cos(t * 0.09f + i * 1.7f));
                int[] cols = {0x2E0A84FF, 0x2EBF5AF2, 0x2430D158};
                particlePaint.setShader(new RadialGradient(cx, cy, h * 0.42f,
                        new int[]{cols[i], 0x00000000},
                        new float[]{0f, 1f}, Shader.TileMode.CLAMP));
                canvas.drawCircle(cx, cy, h * 0.42f, particlePaint);
            }
            particlePaint.setShader(null);
            // 上升星尘粒子（呼吸闪烁）
            for (int i = 0; i < particles.length; i++) {
                float[] pt = particles[i];
                float y = (pt[1] - t * pt[3]) % 1f;
                if (y < 0) y += 1f;
                float x = pt[0] + 0.012f
                        * (float) Math.sin(t * 0.5f + i);
                float twinkle = 0.45f + 0.55f
                        * (float) Math.abs(Math.sin(t * 0.9f + i * 1.3f));
                int a = (int) (twinkle * 220);
                particlePaint.setColor((a << 24) | 0xFFFFFF);
                canvas.drawCircle(x * w, y * h, pt[2], particlePaint);
            }
        }
    }
}
