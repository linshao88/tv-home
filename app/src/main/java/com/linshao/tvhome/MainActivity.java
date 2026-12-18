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
    private TextView focusNameView;
    private TextView focusSubView;
    private LinearLayout contentLayout;
    private ScrollView scrollView;
    private List<AppEntry> apps = new ArrayList<AppEntry>();
    private boolean appsDirty = true;
    private String lastFocusedPackage;
    private View lastFocusedView;
    private int lastFocusCenterX = -1;
    private int lastFocusCenterY = -1;
    private boolean firstRender = true;
    private FrameLayout rootLayout;
    private ScreensaverView screensaverView;
    private boolean screensaverShowing = false;
    private static final String PREFS = "tvhome";
    private static final String KEY_IDLE_MINUTES = "idle_minutes";
    private static final int DEFAULT_IDLE_MINUTES = 3;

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
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(clockTick);
        handler.removeCallbacks(idleRunnable);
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

    /** 作为桌面时按返回键不退出。 */
    @Override
    public void onBackPressed() {
        // no-op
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
            if (event.getKeyCode() == KeyEvent.KEYCODE_MENU) {
                showScreensaverSettings();
                return true;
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

    // ------------------------------------------------------------------ UI

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        rootLayout = root;
        root.addView(new WallpaperView(this),
                new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT));

        scrollView = new SmoothScrollView(this);
        scrollView.setFillViewport(true);
        scrollView.setVerticalScrollBarEnabled(false);
        scrollView.setOverScrollMode(View.OVER_SCROLL_NEVER);

        contentLayout = new LinearLayout(this);
        contentLayout.setOrientation(LinearLayout.VERTICAL);
        int side = dp(56);
        contentLayout.setPadding(side, dp(28), side, dp(40));
        scrollView.addView(contentLayout, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scrollView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);
    }

    private void reloadApps() {
        appsDirty = false;
        apps = loadApps();
        renderApps();
    }

    private void renderApps() {
        contentLayout.removeAllViews();

        // ---- 顶部区域：左侧焦点应用名，右侧时钟 ----
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.TOP);

        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        focusNameView = new TextView(this);
        focusNameView.setTextColor(Color.WHITE);
        focusNameView.setTextSize(34);
        focusNameView.setTypeface(Typeface.DEFAULT_BOLD);
        focusNameView.setSingleLine(true);
        focusNameView.setEllipsize(TextUtils.TruncateAt.END);
        focusNameView.setText("电视桌面");
        focusSubView = new TextView(this);
        focusSubView.setTextColor(0xB3FFFFFF);
        focusSubView.setTextSize(14);
        focusSubView.setText("方向键移动 · OK 打开 · 长按 OK 菜单 · 菜单键屏保设置");
        titleBox.addView(focusNameView);
        titleBox.addView(focusSubView);
        topBar.addView(titleBox, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout clockBox = new LinearLayout(this);
        clockBox.setOrientation(LinearLayout.VERTICAL);
        clockBox.setGravity(Gravity.END);
        clockView = new TextView(this);
        clockView.setTextColor(Color.WHITE);
        clockView.setTextSize(40);
        clockView.setTypeface(Typeface.DEFAULT_BOLD);
        clockView.setGravity(Gravity.END);
        dateView = new TextView(this);
        dateView.setTextColor(0xB3FFFFFF);
        dateView.setTextSize(14);
        dateView.setGravity(Gravity.END);
        clockBox.addView(clockView);
        clockBox.addView(dateView);
        topBar.addView(clockBox);
        contentLayout.addView(topBar);
        updateClock();

        addSpacer(dp(26));

        if (apps.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setTextColor(0xCCFFFFFF);
            empty.setTextSize(18);
            empty.setText("没有找到可启动的应用");
            contentLayout.addView(empty);
            return;
        }

        // ---- 计算列数与磁贴尺寸 ----
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int widthDp = Math.round(dm.widthPixels / dm.density);
        int available = widthDp - 112; // 左右边距
        int spacing = 16;
        int cols = Math.max(4, Math.min(8, available / 140));
        int tileW = (available - (cols - 1) * spacing) / cols;
        int tileH = tileW * 9 / 16;

        // ---- Dock：玻璃底板一排常用应用 ----
        int dockCount = Math.min(cols, apps.size());
        LinearLayout dock = new LinearLayout(this);
        dock.setOrientation(LinearLayout.HORIZONTAL);
        dock.setGravity(Gravity.CENTER);
        GradientDrawable glass = new GradientDrawable();
        glass.setColor(0x2EFFFFFF);
        glass.setCornerRadius(dp(26));
        glass.setStroke(dp(1), 0x40FFFFFF);
        dock.setBackground(glass);
        dock.setPadding(dp(18), dp(16), dp(18), dp(10));
        for (int i = 0; i < dockCount; i++) {
            View cell = makeCell(apps.get(i), tileW, tileH, i);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    dp(tileW), ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.leftMargin = dp(spacing);
            dock.addView(cell, lp);
        }
        contentLayout.addView(dock);

        addSpacer(dp(30));

        TextView allLabel = new TextView(this);
        allLabel.setTextColor(0xE6FFFFFF);
        allLabel.setTextSize(19);
        allLabel.setTypeface(Typeface.DEFAULT_BOLD);
        allLabel.setText("全部应用");
        contentLayout.addView(allLabel);
        addSpacer(dp(14));

        // ---- 全部应用网格 ----
        for (int start = 0; start < apps.size(); start += cols) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            int end = Math.min(start + cols, apps.size());
            for (int i = start; i < end; i++) {
                View cell = makeCell(apps.get(i), tileW, tileH, i);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        dp(tileW), ViewGroup.LayoutParams.WRAP_CONTENT);
                if (i > start) lp.leftMargin = dp(spacing);
                row.addView(cell, lp);
            }
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            rowLp.bottomMargin = dp(20);
            contentLayout.addView(row, rowLp);
        }

        // 初始焦点：优先恢复上次焦点，否则 Dock 第一个
        View target = null;
        if (lastFocusedPackage != null) {
            target = contentLayout.findViewWithTag(lastFocusedPackage);
        }
        if (target == null && dock.getChildCount() > 0) {
            target = dock.getChildAt(0);
        }
        firstRender = false;
        if (target != null) {
            final View t = target;
            t.post(new Runnable() {
                @Override
                public void run() {
                    t.requestFocus();
                }
            });
        }
    }

    private void addSpacer(int h) {
        View v = new View(this);
        contentLayout.addView(v, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, h));
    }

    private View makeCell(final AppEntry app, int tileWDp, int tileHDp, int index) {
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

        final FrameLayout tile = new FrameLayout(this);
        int baseColor = TILE_COLORS[Math.abs(app.packageName.hashCode()) % TILE_COLORS.length];
        tile.setBackground(tileBackground(baseColor, false));
        tile.setClipToOutline(true);
        tile.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View view, android.graphics.Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(14));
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

        final TextView name = new TextView(this);
        name.setText(app.label);
        name.setTextColor(0xCCFFFFFF);
        name.setTextSize(13);
        name.setGravity(Gravity.CENTER);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                dp(tileWDp), ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.topMargin = dp(7);
        cell.addView(name, nlp);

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
                    if (focusNameView != null
                            && !app.label.equals(focusNameView.getText().toString())) {
                        focusNameView.setText(app.label);
                        focusNameView.setAlpha(0.25f);
                        focusNameView.setTranslationY(dp(8));
                        focusNameView.animate().alpha(1f).translationY(0f)
                                .setDuration(200).setInterpolator(SMOOTH_EASE).start();
                    }
                    if (focusSubView != null) {
                        focusSubView.setText(app.packageName);
                    }
                    name.setTextColor(Color.WHITE);
                    name.setTypeface(Typeface.DEFAULT_BOLD);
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
                    name.setTextColor(0xCCFFFFFF);
                    name.setTypeface(Typeface.DEFAULT);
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
        // 开机入场：前 30 个图标依次淡入上浮，其余直接显示保性能
        if (firstRender && index < 30) {
            cell.setAlpha(0f);
            cell.setTranslationY(dp(28));
            cell.animate().alpha(1f).translationY(0f)
                    .setStartDelay(80 + index * 35L)
                    .setDuration(380)
                    .setInterpolator(SMOOTH_EASE)
                    .start();
        }
        return cell;
    }

    private GradientDrawable focusRingBackground(boolean focused) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(0x00000000);
        gd.setCornerRadius(dp(14));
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
        gd.setCornerRadius(dp(14));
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
        if (clockView == null) return;
        Date now = new Date();
        clockView.setText(new SimpleDateFormat("HH:mm", Locale.CHINA).format(now));
        dateView.setText(new SimpleDateFormat("M月d日 EEEE", Locale.CHINA).format(now));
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

    /** 深色渐变 + 光晕壁纸，tvOS 氛围。 */
    static class WallpaperView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private Bitmap cached;

        WallpaperView(Context context) {
            super(context);
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            if (w > 0 && h > 0) {
                // 壁纸只渲染一次成位图，滚动时零重绘开销
                cached = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565);
                drawScene(new Canvas(cached), w, h);
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (cached != null) {
                canvas.drawBitmap(cached, 0, 0, null);
            } else {
                drawScene(canvas, getWidth(), getHeight());
            }
        }

        private void drawScene(Canvas canvas, int w, int h) {
            if (w == 0 || h == 0) return;
            LinearGradient bg = new LinearGradient(0, 0, w * 0.35f, h,
                    new int[]{0xFF0B1026, 0xFF1B2A5E, 0xFF3B1D5E},
                    new float[]{0f, 0.55f, 1f},
                    Shader.TileMode.CLAMP);
            paint.setShader(bg);
            canvas.drawRect(0, 0, w, h, paint);

            drawGlow(canvas, w * 0.86f, h * 0.10f, h * 0.55f, 0x550A84FF);
            drawGlow(canvas, w * 0.08f, h * 0.95f, h * 0.50f, 0x44BF5AF2);
            drawGlow(canvas, w * 0.45f, h * 0.75f, h * 0.40f, 0x3330D158);
            paint.setShader(null);
        }

        private void drawGlow(Canvas canvas, float cx, float cy, float r, int color) {
            RadialGradient g = new RadialGradient(cx, cy, r,
                    new int[]{color, 0x00000000},
                    new float[]{0f, 1f},
                    Shader.TileMode.CLAMP);
            paint.setShader(g);
            canvas.drawCircle(cx, cy, r, paint);
        }
    }
}
