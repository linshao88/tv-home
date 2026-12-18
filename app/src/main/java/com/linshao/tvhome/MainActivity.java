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
import android.media.MediaPlayer;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.Uri;
import android.os.Bundle;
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
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

import java.text.Collator;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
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
    private List<AppEntry> apps = new ArrayList<AppEntry>();
    private boolean appsDirty = true;
    private String lastFocusedPackage;
    private View lastFocusedView;
    private int lastFocusCenterX = -1;
    private int lastFocusCenterY = -1;
    private boolean firstRender = true;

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
    private static final String PREFS = "tvhome";
    private static final String KEY_IDLE_MINUTES = "idle_minutes";
    private static final String KEY_WALLPAPER = "wallpaper_id";
    private static final String KEY_BING_DATE = "bing_date";
    private static final String KEY_DYNAMIC = "dynamic_wallpaper";
    private static final String KEY_DOCK_PINS = "dock_pins";
    private static final long DYNAMIC_DELAY_MS = 10000L;
    private static final int DEFAULT_IDLE_MINUTES = 3;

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
        buildUi();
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
        handler.removeCallbacks(clockTick);
        handler.post(clockTick);
        if (appsDirty) {
            reloadApps();
        }
        resetIdleTimer();
        scheduleDynamicWallpaper();
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(clockTick);
        handler.removeCallbacks(idleRunnable);
        handler.removeCallbacks(dynamicRunnable);
        stopDynamicWallpaper();
        hideScreensaver();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        try {
            unregisterReceiver(packageReceiver);
        } catch (Exception ignored) {
        }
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
        final int[] options = {0, 1, 3, 5, 10};
        final String[] labels = {
                "关闭屏保", "闲置 1 分钟", "闲置 3 分钟（默认）",
                "闲置 5 分钟", "闲置 10 分钟", "立即预览航拍屏保"};
        int current = idleMinutes();
        int checked = 2;
        for (int i = 0; i < options.length; i++) {
            if (options[i] == current) checked = i;
        }
        new AlertDialog.Builder(this)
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
        return getSharedPreferences(PREFS, MODE_PRIVATE)
                .getInt(KEY_WALLPAPER, 0);
    }

    private boolean dynamicEnabled() {
        return getSharedPreferences(PREFS, MODE_PRIVATE)
                .getBoolean(KEY_DYNAMIC, true);
    }

    private void showSettings() {
        final String[] items = {
                "壁纸：" + Wallpapers.nameOf(wallpaperId()),
                "动态壁纸（停留 10 秒播放航拍）：" + (dynamicEnabled() ? "开" : "关"),
                "壁纸引擎（Wallpaper Engine）",
                "航拍屏保"
        };
        new AlertDialog.Builder(this)
                .setTitle("设置")
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) {
                            showWallpaperSettings();
                        } else if (which == 1) {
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
                        } else if (which == 2) {
                            showWallpaperEngine();
                        } else {
                            showScreensaverSettings();
                        }
                    }
                })
                .show();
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
        new AlertDialog.Builder(this)
                .setTitle("选择壁纸")
                .setSingleChoiceItems(labels, checked,
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                dialog.dismiss();
                                getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                                        .putInt(KEY_WALLPAPER, ids[which]).apply();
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
            new AlertDialog.Builder(this)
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
            new AlertDialog.Builder(this)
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
        hint.setText("↓ 全部应用 · 长按 OK 菜单 · 菜单键设置");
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
        dockLayout.removeAllViews();
        gridContent.removeAllViews();
        updateClock();

        if (apps.isEmpty()) {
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
        List<View> pageCells = gridShowing ? gridCells : dockCells;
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

    private List<String> dockPins() {
        String saved = getSharedPreferences(PREFS, MODE_PRIVATE)
                .getString(KEY_DOCK_PINS, "");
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
                .putString(KEY_DOCK_PINS, sb.toString()).apply();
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
        } catch (Exception e) {
            try {
                startActivity(intent);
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
        new AlertDialog.Builder(this)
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
