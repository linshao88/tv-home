package com.linshao.tvhome;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Random;

/**
 * 壁纸系统：6 张代码生成的内置壁纸（运行时绘制、位图缓存，不占 APK 体积）
 * + 必应每日壁纸（流式下载缓存到 cacheDir，失败回退内置）。
 * 选择通过 SharedPreferences 持久化（见 MainActivity）。
 */
final class Wallpapers {

    private Wallpapers() {
    }

    static final int BING = 100;
    static final int SYSTEM_LIVE = 101;  // 系统动态壁纸（壁纸引擎对接）
    static final int PARTICLES = 102;    // 自带星空粒子动态壁纸

    static final String[] NAMES = {
            "深空", "极光", "落日", "山峦", "星空", "海浪"
    };

    static String nameOf(int id) {
        if (id == BING) return "必应每日壁纸";
        if (id == SYSTEM_LIVE) return "系统动态壁纸";
        if (id == PARTICLES) return "星空粒子（动态）";
        if (id < 0 || id >= NAMES.length) return NAMES[0];
        return NAMES[id];
    }

    /** 渲染内置壁纸场景到 w×h 位图。 */
    static Bitmap render(int id, int w, int h) {
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        switch (id) {
            case 1:
                drawAurora(c, p, w, h);
                break;
            case 2:
                drawSunset(c, p, w, h);
                break;
            case 3:
                drawMountains(c, p, w, h);
                break;
            case 4:
                drawStarfield(c, p, w, h);
                break;
            case 5:
                drawOcean(c, p, w, h);
                break;
            case 0:
            default:
                drawDeepSpace(c, p, w, h);
                break;
        }
        // 统一底部压暗，保证磁贴与白字层次
        p.setShader(new LinearGradient(0, h * 0.55f, 0, h,
                new int[]{0x00000000, 0x40000000}, null, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);
        return bmp;
    }

    // ------------------------------------------------------------ 场景

    private static void drawDeepSpace(Canvas c, Paint p, int w, int h) {
        p.setShader(new LinearGradient(0, 0, w * 0.35f, h,
                new int[]{0xFF0B1026, 0xFF1B2A5E, 0xFF3B1D5E},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        glow(c, p, w * 0.86f, h * 0.10f, h * 0.55f, 0x550A84FF);
        glow(c, p, w * 0.08f, h * 0.95f, h * 0.50f, 0x44BF5AF2);
        glow(c, p, w * 0.45f, h * 0.75f, h * 0.40f, 0x2E30D158);
        p.setShader(null);
        stars(c, p, w, h, 90, 7L, 0.55f);
    }

    private static void drawAurora(Canvas c, Paint p, int w, int h) {
        p.setShader(new LinearGradient(0, 0, 0, h,
                new int[]{0xFF02141C, 0xFF06303A, 0xFF0A1F33},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);
        stars(c, p, w, h, 160, 21L, 0.7f);
        // 极光丝带：多层正弦带，绿→青→紫
        int[] colors = {0x5530FF9E, 0x402ED3C6, 0x338A6CFF, 0x2E30FF9E};
        for (int band = 0; band < colors.length; band++) {
            float baseY = h * (0.16f + band * 0.085f);
            float amp = h * (0.075f + band * 0.018f);
            float thick = h * (0.16f - band * 0.022f);
            Path path = new Path();
            path.moveTo(-w * 0.05f, baseY);
            for (int i = 0; i <= 24; i++) {
                float x = w * i / 24f;
                float y = baseY + (float) Math.sin(i / 24f * Math.PI * 2.2 + band * 1.1) * amp
                        - h * 0.10f * (i / 24f);
                path.lineTo(x, y);
            }
            for (int i = 24; i >= 0; i--) {
                float x = w * i / 24f;
                float y = baseY + thick
                        + (float) Math.sin(i / 24f * Math.PI * 2.2 + band * 1.1) * amp
                        - h * 0.10f * (i / 24f);
                path.lineTo(x, y);
            }
            path.close();
            p.setShader(new LinearGradient(0, baseY - amp, 0, baseY + thick + amp,
                    new int[]{colors[band], 0x00000000},
                    new float[]{0f, 1f}, Shader.TileMode.CLAMP));
            c.drawPath(path, p);
        }
        p.setShader(null);
        // 远山剪影
        ridge(c, p, w, h, 0.86f, 0xFF04141F, 5L, 0.05f);
        ridge(c, p, w, h, 0.93f, 0xFF020B12, 9L, 0.035f);
    }

    private static void drawSunset(Canvas c, Paint p, int w, int h) {
        p.setShader(new LinearGradient(0, 0, 0, h,
                new int[]{0xFF2B1055, 0xFF7597DE, 0xFFFF9A56, 0xFFFF5E3A},
                new float[]{0f, 0.42f, 0.72f, 1f}, Shader.TileMode.CLAMP));
        // 上半天空压深一点，保白字可读
        c.drawRect(0, 0, w, h, p);
        p.setShader(new LinearGradient(0, 0, 0, h * 0.6f,
                new int[]{0x66000000, 0x00000000}, null, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h * 0.6f, p);
        p.setShader(null);
        // 落日
        float sx = w * 0.72f;
        float sy = h * 0.66f;
        glow(c, p, sx, sy, h * 0.52f, 0x88FFB347);
        p.setShader(null);
        p.setColor(0xFFFFE3B3);
        c.drawCircle(sx, sy, h * 0.105f, p);
        p.setColor(0xFFFFC46B);
        c.drawCircle(sx, sy, h * 0.088f, p);
        // 山峦层叠
        ridge(c, p, w, h, 0.74f, 0xFF5B2A6E, 3L, 0.06f);
        ridge(c, p, w, h, 0.83f, 0xFF3A1C52, 6L, 0.05f);
        ridge(c, p, w, h, 0.92f, 0xFF1E1033, 11L, 0.04f);
    }

    private static void drawMountains(Canvas c, Paint p, int w, int h) {
        p.setShader(new LinearGradient(0, 0, 0, h,
                new int[]{0xFF0A1633, 0xFF1D3461, 0xFF35507E},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);
        stars(c, p, w, h, 130, 33L, 0.65f);
        // 月亮 + 光晕
        float mx = w * 0.82f;
        float my = h * 0.20f;
        glow(c, p, mx, my, h * 0.30f, 0x55DCE9FF);
        p.setShader(null);
        p.setColor(0xFFF4F7FF);
        c.drawCircle(mx, my, h * 0.052f, p);
        p.setColor(0xFFD9E4F5);
        c.drawCircle(mx - h * 0.018f, my - h * 0.012f, h * 0.011f, p);
        c.drawCircle(mx + h * 0.020f, my + h * 0.018f, h * 0.008f, p);
        // 雪山层叠（远→近渐深）
        ridge(c, p, w, h, 0.58f, 0xFF48679C, 4L, 0.10f);
        ridge(c, p, w, h, 0.70f, 0xFF2C4A78, 8L, 0.09f);
        ridge(c, p, w, h, 0.82f, 0xFF18304F, 13L, 0.07f);
        ridge(c, p, w, h, 0.93f, 0xFF0A1A2E, 17L, 0.05f);
    }

    private static void drawStarfield(Canvas c, Paint p, int w, int h) {
        p.setShader(new LinearGradient(0, 0, w, h,
                new int[]{0xFF02040C, 0xFF0A1030, 0xFF14082E},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);
        // 银河带：斜向多层柔光
        c.save();
        c.rotate(-24f, w / 2f, h / 2f);
        for (int i = 0; i < 5; i++) {
            float cy = h * (0.34f + i * 0.075f);
            int alpha = 0x30 - i * 0x07;
            p.setShader(new LinearGradient(0, cy - h * 0.10f, 0, cy + h * 0.10f,
                    new int[]{0x00000000, (alpha << 24) | 0xB9C9FF, 0x00000000},
                    new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
            c.drawRect(-w * 0.3f, cy - h * 0.10f, w * 1.3f, cy + h * 0.10f, p);
        }
        c.restore();
        p.setShader(null);
        stars(c, p, w, h, 420, 99L, 1f);
        glow(c, p, w * 0.18f, h * 0.82f, h * 0.42f, 0x335E5CE6);
        p.setShader(null);
    }

    private static void drawOcean(Canvas c, Paint p, int w, int h) {
        p.setShader(new LinearGradient(0, 0, 0, h,
                new int[]{0xFF032B3A, 0xFF065A6E, 0xFF0A8FA3},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);
        glow(c, p, w * 0.80f, h * 0.14f, h * 0.44f, 0x557FE7FF);
        p.setShader(null);
        // 海浪层：正弦波带由远及近
        int[] colors = {0xFF0B7E94, 0xFF096A84, 0xFF075468, 0xFF043E52, 0xFF022A3A};
        for (int i = 0; i < colors.length; i++) {
            float baseY = h * (0.52f + i * 0.11f);
            float amp = h * (0.020f + i * 0.008f);
            Path path = new Path();
            path.moveTo(0, h);
            path.lineTo(0, baseY);
            for (int x = 0; x <= 32; x++) {
                float px = w * x / 32f;
                float py = baseY + (float) Math.sin(x / 32f * Math.PI * (2.4 + i * 0.5)
                        + i * 1.7) * amp;
                path.lineTo(px, py);
            }
            path.lineTo(w, h);
            path.close();
            p.setColor(colors[i]);
            c.drawPath(path, p);
            // 波峰高光线
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(2f, h * 0.0035f));
            p.setColor(0x55C9F6FF);
            Path crest = new Path();
            for (int x = 0; x <= 32; x++) {
                float px = w * x / 32f;
                float py = baseY + (float) Math.sin(x / 32f * Math.PI * (2.4 + i * 0.5)
                        + i * 1.7) * amp;
                if (x == 0) crest.moveTo(px, py);
                else crest.lineTo(px, py);
            }
            c.drawPath(crest, p);
            p.setStyle(Paint.Style.FILL);
        }
    }

    // ------------------------------------------------------------ 工具

    private static void glow(Canvas c, Paint p, float cx, float cy, float r, int color) {
        p.setShader(new RadialGradient(cx, cy, r,
                new int[]{color, 0x00000000},
                new float[]{0f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, r, p);
    }

    /** 确定性星点（种子固定，每次渲染一致）。 */
    private static void stars(Canvas c, Paint p, int w, int h, int count,
                              long seed, float maxAlpha) {
        Random rnd = new Random(seed);
        for (int i = 0; i < count; i++) {
            float x = rnd.nextFloat() * w;
            float y = rnd.nextFloat() * h * 0.85f;
            float r = 0.8f + rnd.nextFloat() * 1.9f;
            int a = (int) ((0.25f + rnd.nextFloat() * 0.75f) * maxAlpha * 255);
            p.setColor((a << 24) | 0xFFFFFF);
            c.drawCircle(x, y, r, p);
        }
    }

    /** 山峦剪影：随机折线山脊（种子固定）。 */
    private static void ridge(Canvas c, Paint p, int w, int h, float baseRatio,
                              int color, long seed, float ampRatio) {
        Random rnd = new Random(seed);
        int peaks = 9;
        Path path = new Path();
        path.moveTo(0, h);
        path.lineTo(0, h * baseRatio);
        for (int i = 0; i <= peaks; i++) {
            float x = w * i / (float) peaks;
            float y = h * baseRatio - rnd.nextFloat() * h * ampRatio;
            if (i == 0) {
                path.lineTo(x, y);
            } else {
                float prevX = w * (i - 1) / (float) peaks;
                path.quadTo((prevX + x) / 2f, y - h * ampRatio * 0.35f, x, y);
            }
        }
        path.lineTo(w, h);
        path.close();
        p.setColor(color);
        c.drawPath(path, p);
    }

    // ------------------------------------------------------------ 必应每日

    private static File bingFile(Context ctx) {
        return new File(ctx.getCacheDir(), "bing_wallpaper.jpg");
    }

    /** 已缓存的必应壁纸（可能为昨天），无缓存返回 null。按目标尺寸采样解码。 */
    static Bitmap cachedBing(Context ctx, int reqW, int reqH) {
        File f = bingFile(ctx);
        if (!f.exists() || f.length() == 0) return null;
        return decodeSampled(f.getAbsolutePath(), reqW, reqH);
    }

    static String today() {
        return new SimpleDateFormat("yyyyMMdd", Locale.CHINA).format(new Date());
    }

    /**
     * 后台下载今日必应壁纸并缓存。成功返回解码位图，失败返回 null（调用方回退内置）。
     * 必须在后台线程调用。
     */
    static Bitmap fetchBing(Context ctx, int reqW, int reqH) {
        try {
            String api = "https://www.bing.com/HPImageArchive.aspx"
                    + "?format=js&idx=0&n=1&mkt=zh-CN";
            String json = httpGetString(api);
            if (json == null) return null;
            JSONArray images = new JSONObject(json).optJSONArray("images");
            if (images == null || images.length() == 0) return null;
            String url = images.getJSONObject(0).optString("url", "");
            if (url.length() == 0) return null;
            // 换 UHD 大图，失败时再试原图
            String uhd = url.replaceAll("_\\d+x\\d+\\.jpg", "_UHD.jpg");
            byte[] data = httpGetBytes("https://www.bing.com" + uhd);
            if (data == null || data.length < 20000) {
                data = httpGetBytes("https://www.bing.com" + url);
            }
            if (data == null || data.length == 0) return null;
            File f = bingFile(ctx);
            FileOutputStream out = new FileOutputStream(f);
            out.write(data);
            out.close();
            return decodeSampled(f.getAbsolutePath(), reqW, reqH);
        } catch (Exception e) {
            return null;
        }
    }

    private static Bitmap decodeSampled(String path, int reqW, int reqH) {
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, opts);
            int sample = 1;
            while (opts.outWidth / (sample * 2) >= reqW
                    && opts.outHeight / (sample * 2) >= reqH) {
                sample *= 2;
            }
            opts.inJustDecodeBounds = false;
            opts.inSampleSize = sample;
            opts.inPreferredConfig = Bitmap.Config.RGB_565;
            return BitmapFactory.decodeFile(path, opts);
        } catch (Exception e) {
            return null;
        }
    }

    private static String httpGetString(String url) {
        byte[] data = httpGetBytes(url);
        if (data == null) return null;
        try {
            return new String(data, "UTF-8");
        } catch (Exception e) {
            return null;
        }
    }

    private static byte[] httpGetBytes(String url) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(20000);
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android TV)");
            if (conn.getResponseCode() != 200) return null;
            InputStream in = conn.getInputStream();
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] chunk = new byte[16384];
            int n;
            while ((n = in.read(chunk)) > 0) {
                buf.write(chunk, 0, n);
                if (buf.size() > 24 * 1024 * 1024) break;
            }
            in.close();
            return buf.toByteArray();
        } catch (Exception e) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }
}
