package com.linshao.tvhome;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;

import java.util.HashMap;
import java.util.Map;

/**
 * 图标库 2.0：tvOS 式 16:9 品牌磁贴。
 * 设计：深邃多层渐变底（对角三段 + 径向高光）+ 居中品牌标志图形
 * + 克制的字标排版（中文名 + 字距拉开的英文小字）+ 顶部玻璃高光 + 底部暗角。
 * 标志图形均为 Canvas 路径画的神似抽象图形，不描摹任何商标图文件，
 * 不使用第三方素材；运行时绘制并缓存位图，不增加 APK 体积。
 */
final class TileArt {

    private TileArt() {
    }

    // 品牌标志图形
    private static final int G_RING_PLAY = 0;   // 圆环 + 播放三角（爱奇艺）
    private static final int G_SQUIRCLE_PLAY = 1; // 圆角方 + 播放三角
    private static final int G_SWOOSH_PLAY = 2; // 弧线环绕播放三角（优酷/搜狐）
    private static final int G_TV_FACE = 3;     // 电视机小脸（哔哩哔哩）
    private static final int G_MANGO = 4;       // 芒果形 + 叶子
    private static final int G_RIBBON_N = 5;    // N 形丝带（Netflix）
    private static final int G_TUBE = 6;        // 圆角矩形播放键（YouTube）
    private static final int G_CASTLE_ARC = 7;  // 弧线 + 城堡尖塔（Disney+）
    private static final int G_FACET_PLAY = 8;  // 双色切面播放三角（Emby）
    private static final int G_CHEVRON = 9;     // 人字播放形（Plex）
    private static final int G_DIAMOND_K = 10;  // 菱形 K 切面（Kodi）
    private static final int G_BAG = 11;        // 购物袋
    private static final int G_SOFA = 12;       // 沙发剪影
    private static final int G_SMILE_ARROW = 13; // 微笑弧箭头（Prime）
    private static final int G_SOUND_CIRCLE = 14; // 圆 + 声波弧（Spotify）
    private static final int G_WORDMARK = 15;   // 纯字标大字（Max）
    private static final int G_BUBBLE = 16;     // 对话气泡双眼（Twitch）
    private static final int G_CONE = 17;       // 路锥（VLC）
    private static final int G_DISC_NOTE = 18;  // 唱片 + 音符
    private static final int G_FOLDER = 19;     // 文件夹
    private static final int G_GEAR = 20;       // 齿轮
    private static final int G_GLOBE = 21;      // 地球经纬线
    private static final int G_CAST = 22;       // 投屏
    private static final int G_PLAY_CIRCLE = 23; // 实心圆 + 播放三角

    private static class Brand {
        final String name;
        final String sub;
        final int c0;      // 渐变左上
        final int c1;      // 渐变中段
        final int c2;      // 渐变右下
        final int glow;    // 径向高光色（带 alpha）
        final int glyph;   // 标志主色
        final int accent;  // 标志辅色
        final int text;    // 字标颜色
        final int glyphId;

        Brand(String name, String sub, int c0, int c1, int c2, int glow,
              int glyph, int accent, int text, int glyphId) {
            this.name = name;
            this.sub = sub;
            this.c0 = c0;
            this.c1 = c1;
            this.c2 = c2;
            this.glow = glow;
            this.glyph = glyph;
            this.accent = accent;
            this.text = text;
            this.glyphId = glyphId;
        }
    }

    private static final Map<String, Brand> BRANDS = new HashMap<String, Brand>();
    private static final Map<String, Bitmap> CACHE = new HashMap<String, Bitmap>();

    private static void put(Brand b, String... pkgs) {
        for (String p : pkgs) {
            BRANDS.put(p, b);
        }
    }

    private static final int W = 0xFFFFFFFF;

    static {
        put(new Brand("爱奇艺", "IQIYI",
                        0xFF0A5C3F, 0xFF00A862, 0xFF04301F, 0x66A7F3C9,
                        W, 0xFFB9FFD9, W, G_RING_PLAY),
                "com.gitvvideo.qiyi.tv", "com.qiyi.video.pad", "com.qiyi.video",
                "com.qiyi.video.speaker");
        put(new Brand("腾讯视频", "TENCENT VIDEO",
                        0xFF0B3D91, 0xFF0A6CFF, 0xFF041E4D, 0x668FCBFF,
                        W, 0xFFFF9F0A, W, G_SQUIRCLE_PLAY),
                "com.ktcp.video", "com.tencent.qqlive", "com.tencent.qqlivepad");
        put(new Brand("优酷", "YOUKU",
                        0xFF123A8F, 0xFF2E7CF6, 0xFF1B1050, 0x669FC2FF,
                        W, 0xFF7FE7FF, W, G_SWOOSH_PLAY),
                "com.youku.tv", "com.youku.phone", "com.youku.pad");
        put(new Brand("哔哩哔哩", "BILIBILI",
                        0xFFFF8FAB, 0xFFFB7299, 0xFFC93A63, 0x66FFE3EC,
                        W, 0xFFFFD9E4, W, G_TV_FACE),
                "tv.danmaku.bili", "com.bilibili.tv", "com.xiaodianshi.tv.yst");
        put(new Brand("芒果TV", "MANGO TV",
                        0xFFFFB03A, 0xFFFF7A1A, 0xFFC23A04, 0x66FFE9B8,
                        W, 0xFF7BC950, W, G_MANGO),
                "com.hunantv.imgo.activity", "com.mgtv.tv", "com.hunantv.imgo");
        put(new Brand("Netflix", "",
                        0xFF2B2B2E, 0xFF141416, 0xFF000000, 0x55E50914,
                        0xFFE50914, 0xFF8E060D, W, G_RIBBON_N),
                "com.netflix.ninja", "com.netflix.mediaclient");
        put(new Brand("YouTube", "",
                        0xFFFFFFFF, 0xFFF2F2F4, 0xFFD9D9DE, 0x33FF3B30,
                        0xFFFF0033, W, 0xFF1C1C1E, G_TUBE),
                "com.google.android.youtube.tv", "com.google.android.youtube",
                "com.google.android.youtube.tvmusic");
        put(new Brand("Disney+", "",
                        0xFF1B3FA0, 0xFF113CCF, 0xFF060F3D, 0x668FB4FF,
                        W, 0xFF9FD8FF, W, G_CASTLE_ARC),
                "com.disney.disneyplus");
        put(new Brand("Emby", "",
                        0xFF14401F, 0xFF2E7D46, 0xFF071F0E, 0x669FE8A8,
                        0xFF6FE36B, 0xFF2FA8C9, W, G_FACET_PLAY),
                "tv.emby.embyatv", "com.mb.android");
        put(new Brand("Plex", "",
                        0xFF33373C, 0xFF1F2226, 0xFF0C0E10, 0x55E5A00D,
                        0xFFE5A00D, 0xFFB97A08, W, G_CHEVRON),
                "com.plexapp.android");
        put(new Brand("Kodi", "",
                        0xFF0B4F7C, 0xFF17A8DE, 0xFF062A4A, 0x66BDEBFF,
                        W, 0xFFBDEBFF, W, G_DIAMOND_K),
                "org.xbmc.kodi");
        put(new Brand("当贝市场", "DANGBEI",
                        0xFF8F2D04, 0xFFF45D0C, 0xFF571B02, 0x66FFD9A8,
                        W, 0xFFFFE3C2, W, G_BAG),
                "com.dangbeimarket");
        put(new Brand("沙发管家", "SHAFA",
                        0xFF075E57, 0xFF12A594, 0xFF03332F, 0x66A8F0E2,
                        W, 0xFFC9FFF2, W, G_SOFA),
                "com.shafa.market");
        put(new Brand("Apple TV", "",
                        0xFF3A3A3C, 0xFF1C1C1E, 0xFF000000, 0x44FFFFFF,
                        W, 0xFFC7C7CC, W, G_SQUIRCLE_PLAY),
                "com.apple.atve.androidtv.appletv", "com.apple.android.music");
        put(new Brand("Prime Video", "",
                        0xFF063A5C, 0xFF0A6FA8, 0xFF02182B, 0x6600C2FF,
                        W, 0xFF00C2FF, W, G_SMILE_ARROW),
                "com.amazon.amazonvideo.livingroom", "com.amazon.avod.thirdpartyclient");
        put(new Brand("Spotify", "",
                        0xFF1A2B20, 0xFF0E1F14, 0xFF050D08, 0x551DB954,
                        0xFF1ED760, 0xFF0E1F14, W, G_SOUND_CIRCLE),
                "com.spotify.tv.android", "com.spotify.music");
        put(new Brand("max", "",
                        0xFF0A2AD6, 0xFF002BE7, 0xFF000A45, 0x668FB4FF,
                        W, W, W, G_WORDMARK),
                "com.wbd.stream", "com.hbo.hbonow");
        put(new Brand("Twitch", "",
                        0xFF5B2BC4, 0xFF9146FF, 0xFF2A0A5E, 0x66D9C2FF,
                        W, 0xFFD9C2FF, W, G_BUBBLE),
                "tv.twitch.android.app", "com.twitch.android.app");
        put(new Brand("VLC", "",
                        0xFF3D2A1E, 0xFF241812, 0xFF0F0906, 0x55FF7900,
                        0xFFFF8A2A, W, W, G_CONE),
                "com.videolan.vlc");
        put(new Brand("搜狐视频", "SOHU VIDEO",
                        0xFF8F1212, 0xFFD92323, 0xFF4A0505, 0x66FFB3A8,
                        W, 0xFFFFD9A8, W, G_SWOOSH_PLAY),
                "com.sohu.sohuvideo", "com.sohu.tv");
        put(new Brand("PPTV", "",
                        0xFF0B3D91, 0xFF1565C0, 0xFF041E4D, 0x668FCBFF,
                        W, 0xFF64D2FF, W, G_PLAY_CIRCLE),
                "com.pptv.ott", "com.pplive.androidphone");
        put(new Brand("百视通", "BESTV",
                        0xFF04565E, 0xFF0E8A96, 0xFF02282C, 0x66A8F0F2,
                        W, 0xFFC9FBFF, W, G_SWOOSH_PLAY),
                "com.bestv.ott.bx", "com.bestv.ott");
        put(new Brand("酷狗音乐", "KUGOU MUSIC",
                        0xFF0B3D91, 0xFF2E7CF6, 0xFF041E4D, 0x669FC2FF,
                        W, 0xFF9FD8FF, W, G_DISC_NOTE),
                "com.kugou.android.tv", "com.kugou.android");
        put(new Brand("QQ音乐", "QQ MUSIC",
                        0xFF0B5C3A, 0xFF22B573, 0xFF04301F, 0x66B9FFD9,
                        0xFFFFE14D, W, W, G_DISC_NOTE),
                "com.tencent.qqmusic", "com.tencent.qqmusictv");
        put(new Brand("网易云音乐", "NETEASE MUSIC",
                        0xFF6E0E14, 0xFFC81E2B, 0xFF38050A, 0x66FFB3A8,
                        W, 0xFFFFD9D9, W, G_DISC_NOTE),
                "com.netease.cloudmusic", "com.netease.cloudmusic.tv");
        put(new Brand("小米视频", "MI VIDEO",
                        0xFF8F3400, 0xFFFF6900, 0xFF571F00, 0x66FFD9A8,
                        W, 0xFFFFE3C2, W, G_SQUIRCLE_PLAY),
                "com.miui.video", "com.xiaomi.mitv.videoplayer");
        put(new Brand("文件管理", "FILES",
                        0xFF243B8F, 0xFF5E7CE6, 0xFF101E4D, 0x66B9C9FF,
                        0xFFFFC94D, 0xFFFFE3A8, W, G_FOLDER),
                "com.tcl.filemanager", "com.estrongs.android.pop",
                "com.mixplorer", "com.android.documentsui",
                "com.google.android.documentsui", "com.cxinventor.file.explorer");
        put(new Brand("设置", "SETTINGS",
                        0xFF48484A, 0xFF636366, 0xFF1C1C1E, 0x44FFFFFF,
                        0xFFE8E8EC, 0xFFAEAEB2, W, G_GEAR),
                "com.android.settings", "com.tcl.settings",
                "com.google.android.tv.settings", "com.android.tv.settings");
        put(new Brand("应用商店", "STORE",
                        0xFF0B5563, 0xFF12A5BC, 0xFF04262C, 0x66A8F0F2,
                        W, 0xFFC9FBFF, W, G_BAG),
                "com.android.vending", "com.tcl.appstore", "com.xiaomi.market");
        put(new Brand("浏览器", "BROWSER",
                        0xFF0B3D91, 0xFF0A84FF, 0xFF041E4D, 0x668FCBFF,
                        W, 0xFF9FD8FF, W, G_GLOBE),
                "com.android.chrome", "org.mozilla.firefox", "com.tcl.browser",
                "com.microsoft.emmx");
        put(new Brand("投屏", "CAST",
                        0xFF2B2A6E, 0xFF5E5CE6, 0xFF12113D, 0x66C2C2FF,
                        W, 0xFFC2C2FF, W, G_CAST),
                "com.tcl.cast", "com.google.android.apps.chromecast.app");
    }

    static boolean has(String packageName) {
        return BRANDS.containsKey(packageName);
    }

    /** 返回缓存的 640x360 磁贴位图；无品牌匹配返回 null。 */
    static Bitmap tileFor(String packageName) {
        Brand b = BRANDS.get(packageName);
        if (b == null) return null;
        Bitmap cached = CACHE.get(packageName);
        if (cached != null) return cached;
        Bitmap bmp = render(b);
        CACHE.put(packageName, bmp);
        return bmp;
    }

    private static Bitmap render(Brand b) {
        int w = 640;
        int h = 360;
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        // 1) 对角三段渐变底
        p.setShader(new LinearGradient(0, 0, w, h,
                new int[]{b.c0, b.c1, b.c2},
                new float[]{0f, 0.52f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);

        // 2) 左上径向高光 + 右下暗角
        p.setShader(new RadialGradient(w * 0.22f, h * 0.08f, w * 0.72f,
                new int[]{b.glow, 0x00000000},
                new float[]{0f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(new RadialGradient(w * 1.02f, h * 1.08f, w * 0.78f,
                new int[]{0x47000000, 0x00000000},
                new float[]{0f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);

        // 3) 右侧超大标志水印（极淡，营造景深）
        c.save();
        c.translate(w * 0.86f, h * 0.30f);
        c.scale(2.6f, 2.6f);
        drawGlyph(c, b, 0f, 0f, 62f, 0x14FFFFFF, 0x0FFFFFFF);
        c.restore();

        // 4) 居中品牌标志（带柔和投影）
        c.save();
        c.translate(0f, 6f);
        drawGlyph(c, b, w / 2f, h * 0.37f, 62f, 0x40000000, 0x40000000);
        c.restore();
        drawGlyph(c, b, w / 2f, h * 0.37f, 62f, b.glyph, b.accent);

        // 5) 字标：居中、克制字重；英文副标字距拉开
        boolean wordmarkOnly = b.glyphId == G_WORDMARK;
        if (!wordmarkOnly) {
            p.setColor(b.text);
            p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            p.setTextAlign(Paint.Align.CENTER);
            p.setLetterSpacing(0.04f);
            p.setTextSize(fitTextSize(p, b.name, w * 0.78f, 54f));
            if (b.text == W) {
                p.setShadowLayer(12f, 0f, 4f, 0x66000000);
            }
            c.drawText(b.name, w / 2f, h * 0.785f, p);
            p.clearShadowLayer();
            if (b.sub.length() > 0) {
                p.setTypeface(Typeface.DEFAULT);
                p.setTextSize(21f);
                p.setLetterSpacing(0.42f);
                p.setColor(withAlpha(b.text, 0xB8));
                // 字距会让居中偏右半个字距，左移补偿
                c.drawText(b.sub, w / 2f - 21f * 0.42f / 2f, h * 0.87f, p);
            }
            p.setLetterSpacing(0f);
            p.setTextAlign(Paint.Align.LEFT);
        }

        // 6) 顶部玻璃高光（斜切柔光带）+ 底部暗角
        p.setShader(new LinearGradient(0, 0, 0, h * 0.52f,
                new int[]{0x2EFFFFFF, 0x00FFFFFF},
                new float[]{0f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h * 0.52f, p);
        p.setShader(new LinearGradient(0, h * 0.62f, 0, h,
                new int[]{0x00000000, 0x38000000},
                new float[]{0f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);

        // 7) 内描边，模拟 tvOS 磁贴的玻璃边缘
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2f);
        p.setColor(b.text == W ? 0x2EFFFFFF : 0x1A000000);
        c.drawRoundRect(new RectF(1f, 1f, w - 1f, h - 1f), 26f, 26f, p);

        return bmp;
    }

    private static int withAlpha(int color, int alpha) {
        return (alpha << 24) | (color & 0x00FFFFFF);
    }

    private static float fitTextSize(Paint p, String text, float maxWidth, float start) {
        float size = start;
        p.setTextSize(size);
        while (p.measureText(text) > maxWidth && size > 30f) {
            size -= 3f;
            p.setTextSize(size);
        }
        return size;
    }

    /**
     * 画品牌标志。s 为半尺寸单位（标志约占 2s 见方）。
     * main/accent 由调用方传入，水印与投影时传半透明色复用同一路径。
     */
    private static void drawGlyph(Canvas c, Brand b, float cx, float cy, float s,
                                  int main, int accent) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(main);
        switch (b.glyphId) {
            case G_RING_PLAY: {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(s * 0.20f);
                p.setStrokeCap(Paint.Cap.ROUND);
                c.drawArc(new RectF(cx - s, cy - s, cx + s, cy + s),
                        -38f, 318f, false, p);
                p.setStyle(Paint.Style.FILL);
                p.setColor(accent);
                Path tri = new Path();
                tri.moveTo(cx - s * 0.30f, cy - s * 0.44f);
                tri.lineTo(cx - s * 0.30f, cy + s * 0.44f);
                tri.lineTo(cx + s * 0.50f, cy);
                tri.close();
                c.drawPath(tri, p);
                break;
            }
            case G_SQUIRCLE_PLAY: {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(s * 0.17f);
                c.drawRoundRect(new RectF(cx - s, cy - s, cx + s, cy + s),
                        s * 0.42f, s * 0.42f, p);
                p.setStyle(Paint.Style.FILL);
                Path tri = new Path();
                tri.moveTo(cx - s * 0.28f, cy - s * 0.42f);
                tri.lineTo(cx - s * 0.28f, cy + s * 0.42f);
                tri.lineTo(cx + s * 0.48f, cy);
                tri.close();
                c.drawPath(tri, p);
                p.setColor(accent);
                c.drawCircle(cx + s * 0.98f, cy - s * 0.98f, s * 0.16f, p);
                break;
            }
            case G_SWOOSH_PLAY: {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(s * 0.16f);
                p.setStrokeCap(Paint.Cap.ROUND);
                c.drawArc(new RectF(cx - s * 1.12f, cy - s * 1.12f,
                                cx + s * 1.12f, cy + s * 1.12f),
                        118f, 252f, false, p);
                p.setColor(accent);
                c.drawArc(new RectF(cx - s * 0.78f, cy - s * 0.78f,
                                cx + s * 0.78f, cy + s * 0.78f),
                        -64f, 150f, false, p);
                p.setStyle(Paint.Style.FILL);
                p.setColor(main);
                Path tri = new Path();
                tri.moveTo(cx - s * 0.30f, cy - s * 0.46f);
                tri.lineTo(cx - s * 0.30f, cy + s * 0.46f);
                tri.lineTo(cx + s * 0.52f, cy);
                tri.close();
                c.drawPath(tri, p);
                break;
            }
            case G_TV_FACE: {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(s * 0.15f);
                p.setStrokeCap(Paint.Cap.ROUND);
                // 天线
                c.drawLine(cx - s * 0.55f, cy - s * 0.62f, cx - s * 0.95f, cy - s * 1.22f, p);
                c.drawLine(cx + s * 0.55f, cy - s * 0.62f, cx + s * 0.95f, cy - s * 1.22f, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(cx - s * 0.95f, cy - s * 1.22f, s * 0.13f, p);
                c.drawCircle(cx + s * 0.95f, cy - s * 1.22f, s * 0.13f, p);
                // 机身
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(s * 0.17f);
                c.drawRoundRect(new RectF(cx - s * 1.18f, cy - s * 0.62f,
                                cx + s * 1.18f, cy + s * 0.95f),
                        s * 0.34f, s * 0.34f, p);
                // 眼睛 + 微笑
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(cx - s * 0.42f, cy - s * 0.02f, s * 0.14f, p);
                c.drawCircle(cx + s * 0.42f, cy - s * 0.02f, s * 0.14f, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(s * 0.14f);
                c.drawArc(new RectF(cx - s * 0.34f, cy + s * 0.02f,
                                cx + s * 0.34f, cy + s * 0.62f),
                        24f, 132f, false, p);
                break;
            }
            case G_MANGO: {
                Path mango = new Path();
                mango.moveTo(cx + s * 0.18f, cy - s * 0.92f);
                mango.cubicTo(cx + s * 0.95f, cy - s * 0.78f,
                        cx + s * 1.02f, cy + s * 0.28f,
                        cx + s * 0.52f, cy + s * 0.82f);
                mango.cubicTo(cx + s * 0.05f, cy + s * 1.28f,
                        cx - s * 0.85f, cy + s * 1.02f,
                        cx - s * 0.92f, cy + s * 0.18f);
                mango.cubicTo(cx - s * 0.98f, cy - s * 0.62f,
                        cx - s * 0.38f, cy - s * 1.02f,
                        cx + s * 0.18f, cy - s * 0.92f);
                mango.close();
                c.drawPath(mango, p);
                // 高光
                p.setColor(withAlpha(accent == main ? main : 0xFFFFFFFF, 0x55));
                c.save();
                c.rotate(-24f, cx - s * 0.38f, cy - s * 0.30f);
                c.drawOval(new RectF(cx - s * 0.62f, cy - s * 0.78f,
                        cx - s * 0.14f, cy + s * 0.18f), p);
                c.restore();
                // 叶子
                p.setColor(accent);
                Path leaf = new Path();
                leaf.moveTo(cx + s * 0.20f, cy - s * 0.94f);
                leaf.cubicTo(cx + s * 0.42f, cy - s * 1.42f,
                        cx + s * 0.95f, cy - s * 1.44f,
                        cx + s * 1.08f, cy - s * 1.40f);
                leaf.cubicTo(cx + s * 0.96f, cy - s * 0.98f,
                        cx + s * 0.55f, cy - s * 0.82f,
                        cx + s * 0.20f, cy - s * 0.94f);
                leaf.close();
                c.drawPath(leaf, p);
                break;
            }
            case G_RIBBON_N: {
                float bw = s * 0.52f;
                float top = cy - s * 1.08f;
                float bot = cy + s * 1.08f;
                // 左竖（暗）/ 对角丝带（亮）/ 右竖（中）
                p.setColor(accent);
                Path left = new Path();
                left.moveTo(cx - s * 0.86f, top);
                left.lineTo(cx - s * 0.86f + bw, top);
                left.lineTo(cx - s * 0.86f + bw, bot);
                left.lineTo(cx - s * 0.86f, bot);
                left.close();
                c.drawPath(left, p);
                Path right = new Path();
                right.moveTo(cx + s * 0.86f - bw, top);
                right.lineTo(cx + s * 0.86f, top);
                right.lineTo(cx + s * 0.86f, bot);
                right.lineTo(cx + s * 0.86f - bw, bot);
                right.close();
                p.setColor(withAlpha(main, 0xC8));
                c.drawPath(right, p);
                Path diag = new Path();
                diag.moveTo(cx - s * 0.86f, top);
                diag.lineTo(cx - s * 0.86f + bw, top);
                diag.lineTo(cx + s * 0.86f, bot);
                diag.lineTo(cx + s * 0.86f - bw, bot);
                diag.close();
                p.setColor(main);
                c.drawPath(diag, p);
                break;
            }
            case G_TUBE: {
                c.drawRoundRect(new RectF(cx - s * 1.22f, cy - s * 0.84f,
                                cx + s * 1.22f, cy + s * 0.84f),
                        s * 0.44f, s * 0.44f, p);
                p.setColor(accent);
                Path tri = new Path();
                tri.moveTo(cx - s * 0.30f, cy - s * 0.44f);
                tri.lineTo(cx - s * 0.30f, cy + s * 0.44f);
                tri.lineTo(cx + s * 0.54f, cy);
                tri.close();
                c.drawPath(tri, p);
                break;
            }
            case G_CASTLE_ARC: {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(s * 0.13f);
                p.setStrokeCap(Paint.Cap.ROUND);
                c.drawArc(new RectF(cx - s * 1.30f, cy - s * 1.02f,
                                cx + s * 1.30f, cy + s * 0.72f),
                        196f, 148f, false, p);
                // 星
                p.setStyle(Paint.Style.FILL);
                p.setColor(accent);
                drawStar(c, p, cx + s * 1.06f, cy - s * 0.86f, s * 0.22f);
                // 城堡剪影：三塔
                p.setColor(main);
                Path castle = new Path();
                float base = cy + s * 1.02f;
                castle.moveTo(cx - s * 0.92f, base);
                castle.lineTo(cx - s * 0.92f, cy + s * 0.28f);
                castle.lineTo(cx - s * 0.70f, cy - s * 0.06f);
                castle.lineTo(cx - s * 0.48f, cy + s * 0.28f);
                castle.lineTo(cx - s * 0.34f, cy + s * 0.28f);
                castle.lineTo(cx - s * 0.34f, cy - s * 0.30f);
                castle.lineTo(cx, cy - s * 0.78f);
                castle.lineTo(cx + s * 0.34f, cy - s * 0.30f);
                castle.lineTo(cx + s * 0.34f, cy + s * 0.28f);
                castle.lineTo(cx + s * 0.48f, cy + s * 0.28f);
                castle.lineTo(cx + s * 0.70f, cy - s * 0.06f);
                castle.lineTo(cx + s * 0.92f, cy + s * 0.28f);
                castle.lineTo(cx + s * 0.92f, base);
                castle.close();
                c.drawPath(castle, p);
                // 城门（透出底色感的深色拱门）
                p.setColor(0xFF0B2566);
                Path door = new Path();
                door.moveTo(cx - s * 0.18f, base);
                door.lineTo(cx - s * 0.18f, cy + s * 0.52f);
                door.arcTo(new RectF(cx - s * 0.18f, cy + s * 0.34f,
                        cx + s * 0.18f, cy + s * 0.70f), 180f, 180f);
                door.lineTo(cx + s * 0.18f, base);
                door.close();
                c.drawPath(door, p);
                break;
            }
            case G_FACET_PLAY: {
                Path upper = new Path();
                upper.moveTo(cx - s * 0.72f, cy - s * 0.98f);
                upper.lineTo(cx + s * 0.95f, cy);
                upper.lineTo(cx - s * 0.72f, cy);
                upper.close();
                c.drawPath(upper, p);
                p.setColor(accent);
                Path lower = new Path();
                lower.moveTo(cx - s * 0.72f, cy);
                lower.lineTo(cx + s * 0.95f, cy);
                lower.lineTo(cx - s * 0.72f, cy + s * 0.98f);
                lower.close();
                c.drawPath(lower, p);
                break;
            }
            case G_CHEVRON: {
                Path chev = new Path();
                chev.moveTo(cx - s * 0.78f, cy - s * 1.02f);
                chev.lineTo(cx + s * 0.28f, cy - s * 1.02f);
                chev.lineTo(cx + s * 1.02f, cy);
                chev.lineTo(cx + s * 0.28f, cy + s * 1.02f);
                chev.lineTo(cx - s * 0.78f, cy + s * 1.02f);
                chev.lineTo(cx - s * 0.04f, cy);
                chev.close();
                c.drawPath(chev, p);
                break;
            }
            case G_DIAMOND_K: {
                Path dia = new Path();
                dia.moveTo(cx, cy - s * 1.08f);
                dia.lineTo(cx + s * 0.92f, cy);
                dia.lineTo(cx, cy + s * 1.08f);
                dia.lineTo(cx - s * 0.92f, cy);
                dia.close();
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(s * 0.16f);
                p.setStrokeJoin(Paint.Join.ROUND);
                c.drawPath(dia, p);
                // K 切面
                p.setStyle(Paint.Style.FILL);
                Path k = new Path();
                k.moveTo(cx - s * 0.34f, cy - s * 0.52f);
                k.lineTo(cx - s * 0.10f, cy - s * 0.52f);
                k.lineTo(cx - s * 0.10f, cy - s * 0.10f);
                k.lineTo(cx + s * 0.30f, cy - s * 0.52f);
                k.lineTo(cx + s * 0.54f, cy - s * 0.52f);
                k.lineTo(cx + s * 0.08f, cy + s * 0.02f);
                k.lineTo(cx + s * 0.56f, cy + s * 0.52f);
                k.lineTo(cx + s * 0.28f, cy + s * 0.52f);
                k.lineTo(cx - s * 0.10f, cy + s * 0.12f);
                k.lineTo(cx - s * 0.10f, cy + s * 0.52f);
                k.lineTo(cx - s * 0.34f, cy + s * 0.52f);
                k.close();
                c.drawPath(k, p);
                break;
            }
            case G_BAG: {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(s * 0.16f);
                p.setStrokeCap(Paint.Cap.ROUND);
                c.drawArc(new RectF(cx - s * 0.42f, cy - s * 1.06f,
                                cx + s * 0.42f, cy - s * 0.22f),
                        180f, 180f, false, p);
                p.setStyle(Paint.Style.FILL);
                Path bag = new Path();
                bag.moveTo(cx - s * 0.82f, cy - s * 0.52f);
                bag.lineTo(cx + s * 0.82f, cy - s * 0.52f);
                bag.lineTo(cx + s * 0.68f, cy + s * 0.98f);
                bag.quadTo(cx + s * 0.66f, cy + s * 1.10f, cx + s * 0.52f, cy + s * 1.10f);
                bag.lineTo(cx - s * 0.52f, cy + s * 1.10f);
                bag.quadTo(cx - s * 0.66f, cy + s * 1.10f, cx - s * 0.68f, cy + s * 0.98f);
                bag.close();
                c.drawPath(bag, p);
                // 袋面播放三角（透底）
                p.setColor(accent);
                Path tri = new Path();
                tri.moveTo(cx - s * 0.24f, cy - s * 0.02f);
                tri.lineTo(cx - s * 0.24f, cy + s * 0.62f);
                tri.lineTo(cx + s * 0.36f, cy + s * 0.30f);
                tri.close();
                c.drawPath(tri, p);
                break;
            }
            case G_SOFA: {
                // 靠背
                c.drawRoundRect(new RectF(cx - s * 0.98f, cy - s * 0.72f,
                                cx + s * 0.98f, cy + s * 0.30f),
                        s * 0.30f, s * 0.30f, p);
                // 扶手
                c.drawRoundRect(new RectF(cx - s * 1.26f, cy - s * 0.18f,
                                cx - s * 0.78f, cy + s * 0.72f),
                        s * 0.22f, s * 0.22f, p);
                c.drawRoundRect(new RectF(cx + s * 0.78f, cy - s * 0.18f,
                                cx + s * 1.26f, cy + s * 0.72f),
                        s * 0.22f, s * 0.22f, p);
                // 坐垫（辅色区分）
                p.setColor(accent);
                c.drawRoundRect(new RectF(cx - s * 0.80f, cy + s * 0.18f,
                                cx + s * 0.80f, cy + s * 0.72f),
                        s * 0.18f, s * 0.18f, p);
                // 脚
                p.setColor(main);
                c.drawRect(cx - s * 1.02f, cy + s * 0.80f, cx - s * 0.86f, cy + s * 1.02f, p);
                c.drawRect(cx + s * 0.86f, cy + s * 0.80f, cx + s * 1.02f, cy + s * 1.02f, p);
                break;
            }
            case G_SMILE_ARROW: {
                Path tri = new Path();
                tri.moveTo(cx - s * 0.42f, cy - s * 0.96f);
                tri.lineTo(cx - s * 0.42f, cy + s * 0.18f);
                tri.lineTo(cx + s * 0.62f, cy - s * 0.39f);
                tri.close();
                c.drawPath(tri, p);
                p.setColor(accent);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(s * 0.17f);
                p.setStrokeCap(Paint.Cap.ROUND);
                c.drawArc(new RectF(cx - s * 1.05f, cy - s * 0.30f,
                                cx + s * 1.05f, cy + s * 1.30f),
                        28f, 124f, false, p);
                // 箭头
                p.setStyle(Paint.Style.FILL);
                Path head = new Path();
                float hx = cx + s * 0.98f;
                float hy = cy + s * 0.72f;
                head.moveTo(hx + s * 0.30f, hy - s * 0.06f);
                head.lineTo(hx - s * 0.18f, hy - s * 0.30f);
                head.lineTo(hx - s * 0.06f, hy + s * 0.28f);
                head.close();
                c.drawPath(head, p);
                break;
            }
            case G_SOUND_CIRCLE: {
                c.drawCircle(cx, cy, s * 1.02f, p);
                p.setColor(accent);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeCap(Paint.Cap.ROUND);
                float[] radii = {0.68f, 0.50f, 0.33f};
                float[] widths = {0.15f, 0.14f, 0.13f};
                for (int i = 0; i < 3; i++) {
                    p.setStrokeWidth(s * widths[i]);
                    float r = s * radii[i];
                    c.drawArc(new RectF(cx - r, cy - r + s * 0.34f,
                                    cx + r, cy + r + s * 0.34f),
                            205f, 130f, false, p);
                }
                break;
            }
            case G_WORDMARK: {
                p.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
                p.setTextAlign(Paint.Align.CENTER);
                p.setLetterSpacing(-0.02f);
                p.setTextSize(s * 1.72f);
                c.drawText(b.name, cx, cy + s * 0.60f, p);
                p.setLetterSpacing(0f);
                p.setTextAlign(Paint.Align.LEFT);
                break;
            }
            case G_BUBBLE: {
                Path bubble = new Path();
                float l = cx - s * 0.92f, t = cy - s * 1.02f;
                float r = cx + s * 0.92f, bot = cy + s * 0.62f;
                bubble.moveTo(l + s * 0.18f, t);
                bubble.lineTo(r - s * 0.18f, t);
                bubble.quadTo(r, t, r, t + s * 0.18f);
                bubble.lineTo(r, bot - s * 0.18f);
                bubble.quadTo(r, bot, r - s * 0.18f, bot);
                bubble.lineTo(cx - s * 0.10f, bot);
                bubble.lineTo(cx - s * 0.52f, cy + s * 1.08f);
                bubble.lineTo(cx - s * 0.52f, bot);
                bubble.lineTo(l + s * 0.18f, bot);
                bubble.quadTo(l, bot, l, bot - s * 0.18f);
                bubble.lineTo(l, t + s * 0.18f);
                bubble.quadTo(l, t, l + s * 0.18f, t);
                bubble.close();
                c.drawPath(bubble, p);
                p.setColor(accent);
                c.drawRoundRect(new RectF(cx - s * 0.46f, cy - s * 0.62f,
                                cx - s * 0.24f, cy - s * 0.02f),
                        s * 0.10f, s * 0.10f, p);
                c.drawRoundRect(new RectF(cx + s * 0.24f, cy - s * 0.62f,
                                cx + s * 0.46f, cy - s * 0.02f),
                        s * 0.10f, s * 0.10f, p);
                break;
            }
            case G_CONE: {
                // 锥体
                Path cone = new Path();
                cone.moveTo(cx - s * 0.16f, cy - s * 1.10f);
                cone.quadTo(cx, cy - s * 1.22f, cx + s * 0.16f, cy - s * 1.10f);
                cone.lineTo(cx + s * 0.78f, cy + s * 0.78f);
                cone.lineTo(cx - s * 0.78f, cy + s * 0.78f);
                cone.close();
                c.drawPath(cone, p);
                // 白色反光带（裁剪在锥体内）
                c.save();
                c.clipPath(cone);
                p.setColor(accent);
                Path band = new Path();
                band.moveTo(cx - s * 0.55f, cy - s * 0.28f);
                band.lineTo(cx + s * 0.55f, cy - s * 0.28f);
                band.lineTo(cx + s * 0.68f, cy + s * 0.14f);
                band.lineTo(cx - s * 0.68f, cy + s * 0.14f);
                band.close();
                c.drawPath(band, p);
                Path band2 = new Path();
                band2.moveTo(cx - s * 0.34f, cy - s * 0.82f);
                band2.lineTo(cx + s * 0.34f, cy - s * 0.82f);
                band2.lineTo(cx + s * 0.42f, cy - s * 0.56f);
                band2.lineTo(cx - s * 0.42f, cy - s * 0.56f);
                band2.close();
                c.drawPath(band2, p);
                c.restore();
                // 底座
                p.setColor(main);
                c.drawRoundRect(new RectF(cx - s * 1.02f, cy + s * 0.78f,
                                cx + s * 1.02f, cy + s * 1.04f),
                        s * 0.10f, s * 0.10f, p);
                break;
            }
            case G_DISC_NOTE: {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(s * 0.15f);
                c.drawCircle(cx - s * 0.28f, cy + s * 0.18f, s * 0.82f, p);
                p.setStrokeWidth(s * 0.08f);
                p.setColor(withAlpha(main, 0x99));
                c.drawCircle(cx - s * 0.28f, cy + s * 0.18f, s * 0.56f, p);
                p.setStyle(Paint.Style.FILL);
                p.setColor(accent);
                c.drawCircle(cx - s * 0.28f, cy + s * 0.18f, s * 0.20f, p);
                // 音符
                p.setColor(main);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(s * 0.14f);
                p.setStrokeCap(Paint.Cap.ROUND);
                c.drawLine(cx + s * 0.78f, cy - s * 0.98f, cx + s * 0.78f, cy + s * 0.42f, p);
                p.setStyle(Paint.Style.FILL);
                Path flag = new Path();
                flag.moveTo(cx + s * 0.78f, cy - s * 0.98f);
                flag.cubicTo(cx + s * 1.14f, cy - s * 0.84f,
                        cx + s * 1.16f, cy - s * 0.44f,
                        cx + s * 0.98f, cy - s * 0.20f);
                flag.cubicTo(cx + s * 1.02f, cy - s * 0.52f,
                        cx + s * 0.92f, cy - s * 0.66f,
                        cx + s * 0.78f, cy - s * 0.70f);
                flag.close();
                c.drawPath(flag, p);
                c.save();
                c.rotate(-18f, cx + s * 0.56f, cy + s * 0.52f);
                c.drawOval(new RectF(cx + s * 0.28f, cy + s * 0.32f,
                        cx + s * 0.84f, cy + s * 0.72f), p);
                c.restore();
                break;
            }
            case G_FOLDER: {
                // 后层
                p.setColor(accent);
                Path back = new Path();
                back.moveTo(cx - s * 1.08f, cy - s * 0.62f);
                back.lineTo(cx - s * 0.34f, cy - s * 0.62f);
                back.lineTo(cx - s * 0.14f, cy - s * 0.34f);
                back.lineTo(cx + s * 1.08f, cy - s * 0.34f);
                back.lineTo(cx + s * 1.08f, cy + s * 0.86f);
                back.quadTo(cx + s * 1.08f, cy + s * 1.02f, cx + s * 0.92f, cy + s * 1.02f);
                back.lineTo(cx - s * 0.92f, cy + s * 1.02f);
                back.quadTo(cx - s * 1.08f, cy + s * 1.02f, cx - s * 1.08f, cy + s * 0.86f);
                back.close();
                c.drawPath(back, p);
                // 前层（略倾斜的翻盖感）
                p.setColor(main);
                Path front = new Path();
                front.moveTo(cx - s * 1.14f, cy - s * 0.10f);
                front.lineTo(cx + s * 1.02f, cy - s * 0.10f);
                front.lineTo(cx + s * 0.88f, cy + s * 0.88f);
                front.quadTo(cx + s * 0.86f, cy + s * 1.02f, cx + s * 0.72f, cy + s * 1.02f);
                front.lineTo(cx - s * 0.98f, cy + s * 1.02f);
                front.quadTo(cx - s * 1.12f, cy + s * 1.02f, cx - s * 1.14f, cy + s * 0.88f);
                front.close();
                c.drawPath(front, p);
                break;
            }
            case G_GEAR: {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setStrokeWidth(s * 0.34f);
                for (int i = 0; i < 8; i++) {
                    double a = Math.PI / 4 * i + Math.PI / 8;
                    float x1 = cx + (float) Math.cos(a) * s * 0.66f;
                    float y1 = cy + (float) Math.sin(a) * s * 0.66f;
                    float x2 = cx + (float) Math.cos(a) * s * 0.98f;
                    float y2 = cy + (float) Math.sin(a) * s * 0.98f;
                    c.drawLine(x1, y1, x2, y2, p);
                }
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(cx, cy, s * 0.72f, p);
                p.setColor(accent);
                c.drawCircle(cx, cy, s * 0.34f, p);
                break;
            }
            case G_GLOBE: {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(s * 0.13f);
                c.drawCircle(cx, cy, s * 1.02f, p);
                c.drawOval(new RectF(cx - s * 0.46f, cy - s * 1.02f,
                        cx + s * 0.46f, cy + s * 1.02f), p);
                c.drawLine(cx - s * 1.02f, cy, cx + s * 1.02f, cy, p);
                p.setColor(withAlpha(accent, 0xB8));
                c.drawArc(new RectF(cx - s * 0.90f, cy - s * 1.30f,
                                cx + s * 0.90f, cy - s * 0.18f),
                        24f, 132f, false, p);
                c.drawArc(new RectF(cx - s * 0.90f, cy + s * 0.18f,
                                cx + s * 0.90f, cy + s * 1.30f),
                        204f, 132f, false, p);
                break;
            }
            case G_CAST: {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(s * 0.15f);
                p.setStrokeCap(Paint.Cap.ROUND);
                c.drawRoundRect(new RectF(cx - s * 1.14f, cy - s * 0.92f,
                                cx + s * 1.14f, cy + s * 0.92f),
                        s * 0.24f, s * 0.24f, p);
                // 左下扇形波纹
                p.setColor(accent);
                float ox = cx - s * 0.78f;
                float oy = cy + s * 0.58f;
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(ox, oy, s * 0.13f, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(s * 0.14f);
                c.drawArc(new RectF(ox - s * 0.42f, oy - s * 0.42f,
                                ox + s * 0.42f, oy + s * 0.42f),
                        -88f, 86f, false, p);
                c.drawArc(new RectF(ox - s * 0.74f, oy - s * 0.74f,
                                ox + s * 0.74f, oy + s * 0.74f),
                        -88f, 86f, false, p);
                break;
            }
            case G_PLAY_CIRCLE: {
                c.drawCircle(cx, cy, s * 1.02f, p);
                p.setColor(accent);
                Path tri = new Path();
                tri.moveTo(cx - s * 0.30f, cy - s * 0.46f);
                tri.lineTo(cx - s * 0.30f, cy + s * 0.46f);
                tri.lineTo(cx + s * 0.54f, cy);
                tri.close();
                c.drawPath(tri, p);
                break;
            }
            default:
                break;
        }
    }

    private static void drawStar(Canvas c, Paint p, float cx, float cy, float r) {
        Path star = new Path();
        for (int i = 0; i < 10; i++) {
            double a = -Math.PI / 2 + i * Math.PI / 5;
            float rad = (i % 2 == 0) ? r : r * 0.45f;
            float x = cx + (float) Math.cos(a) * rad;
            float y = cy + (float) Math.sin(a) * rad;
            if (i == 0) star.moveTo(x, y);
            else star.lineTo(x, y);
        }
        star.close();
        c.drawPath(star, p);
    }
}
