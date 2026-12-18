package com.linshao.tvhome;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;

import java.util.HashMap;
import java.util.Map;

/**
 * 图标库：给常用电视应用生成 16:9 磁贴图。
 * 全部运行时 Canvas 绘制（品牌色渐变 + 大字 + 简单几何图形），
 * 不使用任何第三方/版权图标素材，位图缓存复用，不增加 APK 体积。
 */
final class TileArt {

    private TileArt() {
    }

    // 图形母题
    private static final int MOTIF_PLAY = 0;    // 圆环 + 播放三角
    private static final int MOTIF_WAVE = 1;    // 波浪
    private static final int MOTIF_PEAK = 2;    // 山峰
    private static final int MOTIF_GEAR = 3;    // 齿轮
    private static final int MOTIF_FOLDER = 4;  // 文件夹
    private static final int MOTIF_NOTE = 5;    // 音符
    private static final int MOTIF_RING = 6;    // 同心圆环
    private static final int MOTIF_BOLT = 7;    // 闪电
    private static final int MOTIF_GRID = 8;    // 四宫格
    private static final int MOTIF_STAR = 9;    // 星形

    private static class Brand {
        final String name;
        final String sub;
        final int colorA;
        final int colorB;
        final int motif;

        Brand(String name, String sub, int colorA, int colorB, int motif) {
            this.name = name;
            this.sub = sub;
            this.colorA = colorA;
            this.colorB = colorB;
            this.motif = motif;
        }
    }

    private static final Map<String, Brand> BRANDS = new HashMap<String, Brand>();
    private static final Map<String, Bitmap> CACHE = new HashMap<String, Bitmap>();

    private static void put(Brand b, String... pkgs) {
        for (String p : pkgs) {
            BRANDS.put(p, b);
        }
    }

    static {
        put(new Brand("爱奇艺", "iQIYI", 0xFF00C853, 0xFF00796B, MOTIF_PLAY),
                "com.gitvvideo.qiyi.tv", "com.qiyi.video.pad", "com.qiyi.video",
                "com.qiyi.video.speaker");
        put(new Brand("腾讯视频", "Tencent Video", 0xFF0A84FF, 0xFF003087, MOTIF_PLAY),
                "com.ktcp.video", "com.tencent.qqlive", "com.tencent.qqlivepad");
        put(new Brand("优酷", "YOUKU", 0xFF1E88E5, 0xFF311B92, MOTIF_WAVE),
                "com.youku.tv", "com.youku.phone", "com.youku.pad");
        put(new Brand("哔哩哔哩", "bilibili", 0xFFFB7299, 0xFFD81B60, MOTIF_PLAY),
                "tv.danmaku.bili", "com.bilibili.tv", "com.xiaodianshi.tv.yst");
        put(new Brand("芒果TV", "Mango TV", 0xFFFF9800, 0xFFF4511E, MOTIF_STAR),
                "com.hunantv.imgo.activity", "com.mgtv.tv", "com.hunantv.imgo");
        put(new Brand("Netflix", "NETFLIX", 0xFF1A1A1A, 0xFF000000, MOTIF_BOLT),
                "com.netflix.ninja", "com.netflix.mediaclient");
        put(new Brand("YouTube", "YouTube", 0xFFFF0000, 0xFF8E0000, MOTIF_PLAY),
                "com.google.android.youtube.tv", "com.google.android.youtube",
                "com.google.android.youtube.tvmusic");
        put(new Brand("Disney+", "Disney+", 0xFF113CCF, 0xFF0B1E5B, MOTIF_STAR),
                "com.disney.disneyplus");
        put(new Brand("Emby", "Emby", 0xFF52B54B, 0xFF1B5E20, MOTIF_PLAY),
                "tv.emby.embyatv", "com.mb.android");
        put(new Brand("Plex", "Plex", 0xFF282A2D, 0xFF101214, MOTIF_PLAY),
                "com.plexapp.android");
        put(new Brand("Kodi", "Kodi", 0xFF17B2E7, 0xFF0D47A1, MOTIF_RING),
                "org.xbmc.kodi");
        put(new Brand("当贝市场", "Dangbei", 0xFFFF6D00, 0xFFBF360C, MOTIF_GRID),
                "com.dangbeimarket");
        put(new Brand("沙发管家", "Shafa", 0xFF26A69A, 0xFF00695C, MOTIF_GRID),
                "com.shafa.market");
        put(new Brand("Apple TV", "Apple TV", 0xFF2C2C2E, 0xFF000000, MOTIF_PLAY),
                "com.apple.atve.androidtv.appletv", "com.apple.android.music");
        put(new Brand("Prime Video", "prime video", 0xFF00A8E1, 0xFF003A5C, MOTIF_WAVE),
                "com.amazon.amazonvideo.livingroom", "com.amazon.avod.thirdpartyclient");
        put(new Brand("Spotify", "Spotify", 0xFF1DB954, 0xFF0B3D20, MOTIF_WAVE),
                "com.spotify.tv.android", "com.spotify.music");
        put(new Brand("Max", "Max", 0xFF002BE7, 0xFF000B4D, MOTIF_RING),
                "com.wbd.stream", "com.hbo.hbonow");
        put(new Brand("Twitch", "Twitch", 0xFF9146FF, 0xFF3B1470, MOTIF_BOLT),
                "tv.twitch.android.app", "com.twitch.android.app");
        put(new Brand("VLC", "VLC", 0xFFFF7900, 0xFFBF360C, MOTIF_PEAK),
                "com.videolan.vlc");
        put(new Brand("搜狐视频", "SOHU", 0xFFD32F2F, 0xFF7F0000, MOTIF_PLAY),
                "com.sohu.sohuvideo", "com.sohu.tv");
        put(new Brand("PPTV", "PPTV", 0xFF1565C0, 0xFF0D2A54, MOTIF_PLAY),
                "com.pptv.ott", "com.pplive.androidphone");
        put(new Brand("百视通", "BesTV", 0xFF00838F, 0xFF00363A, MOTIF_WAVE),
                "com.bestv.ott.bx", "com.bestv.ott");
        put(new Brand("酷狗音乐", "KuGou", 0xFF2979FF, 0xFF0D47A1, MOTIF_NOTE),
                "com.kugou.android.tv", "com.kugou.android");
        put(new Brand("QQ音乐", "QQ Music", 0xFF31C27C, 0xFF0B6E3F, MOTIF_NOTE),
                "com.tencent.qqmusic", "com.tencent.qqmusictv");
        put(new Brand("网易云音乐", "NetEase Music", 0xFFEC4141, 0xFF8E0E0E, MOTIF_NOTE),
                "com.netease.cloudmusic", "com.netease.cloudmusic.tv");
        put(new Brand("小米视频", "Mi Video", 0xFFFF6900, 0xFFB33C00, MOTIF_PLAY),
                "com.miui.video", "com.xiaomi.mitv.videoplayer");
        put(new Brand("文件管理", "Files", 0xFF5E7CE6, 0xFF243B8F, MOTIF_FOLDER),
                "com.tcl.filemanager", "com.estrongs.android.pop",
                "com.mixplorer", "com.android.documentsui",
                "com.google.android.documentsui", "com.cxinventor.file.explorer");
        put(new Brand("设置", "Settings", 0xFF636366, 0xFF2C2C2E, MOTIF_GEAR),
                "com.android.settings", "com.tcl.settings",
                "com.google.android.tv.settings", "com.android.tv.settings");
        put(new Brand("应用商店", "Store", 0xFF30B0C7, 0xFF0B5563, MOTIF_GRID),
                "com.android.vending", "com.tcl.appstore", "com.xiaomi.market");
        put(new Brand("浏览器", "Browser", 0xFF0A84FF, 0xFF0B3D91, MOTIF_RING),
                "com.android.chrome", "org.mozilla.firefox", "com.tcl.browser",
                "com.microsoft.emmx");
        put(new Brand("投屏", "Cast", 0xFF5E5CE6, 0xFF2B2A6E, MOTIF_WAVE),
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

        // 品牌色对角渐变
        p.setShader(new LinearGradient(0, 0, w, h,
                new int[]{b.colorA, b.colorB}, null, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);

        // 右上大光晕圆 + 右下小圆，营造层次
        p.setColor(0x22FFFFFF);
        c.drawCircle(w * 0.88f, h * 0.08f, h * 0.62f, p);
        p.setColor(0x16FFFFFF);
        c.drawCircle(w * 0.97f, h * 0.92f, h * 0.42f, p);
        p.setColor(0x12000000);
        c.drawCircle(w * 0.06f, h * 1.02f, h * 0.55f, p);

        // 底部压暗，保证白字可读
        p.setShader(new LinearGradient(0, h * 0.45f, 0, h,
                new int[]{0x00000000, 0x66000000}, null, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);

        // 图形母题（右侧偏上，半透明大图形）
        drawMotif(c, b.motif, w * 0.76f, h * 0.40f, h * 0.30f);

        // 品牌大字（左下）
        p.setColor(Color.WHITE);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        p.setTextSize(fitTextSize(p, b.name, w * 0.72f, 92f));
        p.setShadowLayer(10f, 0f, 4f, 0x88000000);
        c.drawText(b.name, 44f, h - 78f, p);
        p.clearShadowLayer();

        // 英文副标
        p.setTypeface(Typeface.DEFAULT);
        p.setTextSize(34f);
        p.setColor(0xD9FFFFFF);
        c.drawText(b.sub, 47f, h - 34f, p);

        return bmp;
    }

    private static float fitTextSize(Paint p, String text, float maxWidth, float start) {
        float size = start;
        p.setTextSize(size);
        while (p.measureText(text) > maxWidth && size > 36f) {
            size -= 4f;
            p.setTextSize(size);
        }
        return size;
    }

    private static void drawMotif(Canvas c, int motif, float cx, float cy, float r) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0xE6FFFFFF);
        switch (motif) {
            case MOTIF_PLAY: {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(r * 0.14f);
                c.drawCircle(cx, cy, r * 0.92f, p);
                p.setStyle(Paint.Style.FILL);
                Path tri = new Path();
                tri.moveTo(cx - r * 0.34f, cy - r * 0.48f);
                tri.lineTo(cx - r * 0.34f, cy + r * 0.48f);
                tri.lineTo(cx + r * 0.52f, cy);
                tri.close();
                c.drawPath(tri, p);
                break;
            }
            case MOTIF_WAVE: {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(r * 0.16f);
                p.setStrokeCap(Paint.Cap.ROUND);
                for (int i = -1; i <= 1; i++) {
                    Path wave = new Path();
                    float y = cy + i * r * 0.52f;
                    wave.moveTo(cx - r * 1.05f, y);
                    wave.cubicTo(cx - r * 0.5f, y - r * 0.42f,
                            cx + r * 0.1f, y + r * 0.42f,
                            cx + r * 0.55f, y);
                    wave.cubicTo(cx + r * 0.8f, y - r * 0.24f,
                            cx + r * 0.95f, y - r * 0.1f,
                            cx + r * 1.1f, y);
                    c.drawPath(wave, p);
                }
                break;
            }
            case MOTIF_PEAK: {
                Path peak = new Path();
                peak.moveTo(cx - r * 1.1f, cy + r * 0.75f);
                peak.lineTo(cx - r * 0.25f, cy - r * 0.75f);
                peak.lineTo(cx + r * 0.28f, cy + r * 0.05f);
                peak.lineTo(cx + r * 0.58f, cy - r * 0.38f);
                peak.lineTo(cx + r * 1.1f, cy + r * 0.75f);
                peak.close();
                c.drawPath(peak, p);
                break;
            }
            case MOTIF_GEAR: {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(r * 0.30f);
                for (int i = 0; i < 8; i++) {
                    double a = Math.PI / 4 * i;
                    float x1 = cx + (float) Math.cos(a) * r * 0.62f;
                    float y1 = cy + (float) Math.sin(a) * r * 0.62f;
                    float x2 = cx + (float) Math.cos(a) * r * 0.95f;
                    float y2 = cy + (float) Math.sin(a) * r * 0.95f;
                    c.drawLine(x1, y1, x2, y2, p);
                }
                p.setStrokeWidth(r * 0.20f);
                c.drawCircle(cx, cy, r * 0.55f, p);
                break;
            }
            case MOTIF_FOLDER: {
                RectF back = new RectF(cx - r * 1.05f, cy - r * 0.55f,
                        cx + r * 1.05f, cy + r * 0.72f);
                c.drawRoundRect(back, r * 0.16f, r * 0.16f, p);
                p.setColor(0x66000000);
                RectF tab = new RectF(cx - r * 1.05f, cy - r * 0.78f,
                        cx - r * 0.1f, cy - r * 0.42f);
                c.drawRoundRect(tab, r * 0.14f, r * 0.14f, p);
                break;
            }
            case MOTIF_NOTE: {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(r * 0.14f);
                p.setStrokeCap(Paint.Cap.ROUND);
                c.drawLine(cx + r * 0.42f, cy - r * 0.85f, cx + r * 0.42f, cy + r * 0.55f, p);
                c.drawLine(cx - r * 0.42f, cy - r * 0.55f, cx - r * 0.42f, cy + r * 0.82f, p);
                Path beam = new Path();
                beam.moveTo(cx - r * 0.42f, cy - r * 0.55f);
                beam.lineTo(cx + r * 0.42f, cy - r * 0.85f);
                beam.lineTo(cx + r * 0.42f, cy - r * 0.48f);
                beam.lineTo(cx - r * 0.42f, cy - r * 0.18f);
                beam.close();
                p.setStyle(Paint.Style.FILL);
                c.drawPath(beam, p);
                c.save();
                c.rotate(-18f, cx - r * 0.58f, cy + r * 0.82f);
                c.drawOval(new RectF(cx - r * 0.86f, cy + r * 0.60f,
                        cx - r * 0.30f, cy + r * 1.02f), p);
                c.restore();
                c.save();
                c.rotate(-18f, cx + r * 0.26f, cy + r * 0.55f);
                c.drawOval(new RectF(cx - r * 0.02f, cy + r * 0.33f,
                        cx + r * 0.54f, cy + r * 0.75f), p);
                c.restore();
                break;
            }
            case MOTIF_RING: {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(r * 0.13f);
                c.drawCircle(cx, cy, r * 0.95f, p);
                c.drawCircle(cx, cy, r * 0.62f, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(cx, cy, r * 0.26f, p);
                break;
            }
            case MOTIF_BOLT: {
                Path bolt = new Path();
                bolt.moveTo(cx + r * 0.28f, cy - r * 1.0f);
                bolt.lineTo(cx - r * 0.55f, cy + r * 0.18f);
                bolt.lineTo(cx - r * 0.02f, cy + r * 0.18f);
                bolt.lineTo(cx - r * 0.28f, cy + r * 1.0f);
                bolt.lineTo(cx + r * 0.58f, cy - r * 0.18f);
                bolt.lineTo(cx + r * 0.02f, cy - r * 0.18f);
                bolt.close();
                c.drawPath(bolt, p);
                break;
            }
            case MOTIF_GRID: {
                float s = r * 0.82f;
                float gap = r * 0.18f;
                float rad = r * 0.18f;
                c.drawRoundRect(new RectF(cx - s - gap / 2, cy - s - gap / 2,
                        cx - gap / 2, cy - gap / 2), rad, rad, p);
                p.setColor(0x99FFFFFF);
                c.drawRoundRect(new RectF(cx + gap / 2, cy - s - gap / 2,
                        cx + s + gap / 2, cy - gap / 2), rad, rad, p);
                c.drawRoundRect(new RectF(cx - s - gap / 2, cy + gap / 2,
                        cx - gap / 2, cy + s + gap / 2), rad, rad, p);
                p.setColor(0xE6FFFFFF);
                c.drawRoundRect(new RectF(cx + gap / 2, cy + gap / 2,
                        cx + s + gap / 2, cy + s + gap / 2), rad, rad, p);
                break;
            }
            case MOTIF_STAR: {
                Path star = new Path();
                for (int i = 0; i < 10; i++) {
                    double a = -Math.PI / 2 + i * Math.PI / 5;
                    float rad = (i % 2 == 0) ? r * 1.0f : r * 0.45f;
                    float x = cx + (float) Math.cos(a) * rad;
                    float y = cy + (float) Math.sin(a) * rad;
                    if (i == 0) star.moveTo(x, y);
                    else star.lineTo(x, y);
                }
                star.close();
                c.drawPath(star, p);
                break;
            }
            default:
                break;
        }
    }
}
