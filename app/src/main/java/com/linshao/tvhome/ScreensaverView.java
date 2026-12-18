package com.linshao.tvhome;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.VideoView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Random;

/**
 * 航拍屏保：4K 航拍视频流全屏轮播（Q9K 为 4K 面板，8K 无法解码显示，故用 4K 源）。
 * 视频为 Pexels 免费素材直链（Pexels License，可免费使用），流式播放不打包进 APK。
 * 网络不可用/全部失败时回退壁纸 + 大时钟，不黑屏。
 */
class ScreensaverView extends FrameLayout {

    static class Clip {
        final String title;
        final String url;

        Clip(String title, String url) {
            this.title = title;
            this.url = url;
        }
    }

    // 2026-12-18 逐个验证可达，均为 H.264 3840x2160
    static final Clip[] CLIPS = {
            new Clip("热带海岸",
                    "https://videos.pexels.com/video-files/2169880/2169880-uhd_3840_2160_30fps.mp4"),
            new Clip("达吉斯坦群山",
                    "https://videos.pexels.com/video-files/9676322/9676322-uhd_3840_2160_25fps.mp4"),
            new Clip("椰林",
                    "https://videos.pexels.com/video-files/10017698/10017698-uhd_3840_2160_30fps.mp4"),
            new Clip("碧海沙滩",
                    "https://videos.pexels.com/video-files/3546903/3546903-uhd_3840_2160_30fps.mp4"),
            new Clip("海浪",
                    "https://videos.pexels.com/video-files/9806390/9806390-uhd_3840_2160_25fps.mp4"),
    };

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final VideoView videoView;
    private final View fallbackView;
    private final TextView clockView;
    private final TextView placeView;
    private final TextView bigClockView;
    private int index;
    private int failures;
    private boolean running;

    private final Runnable clockTick = new Runnable() {
        @Override
        public void run() {
            updateClock();
            handler.postDelayed(this, 10000);
        }
    };

    ScreensaverView(Context context) {
        super(context);
        setBackgroundColor(Color.BLACK);

        // 回退层：壁纸 + 大时钟（视频没起来之前也先显示它，不黑屏）
        fallbackView = new FrameLayout(context);
        fallbackView.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF0B1026, 0xFF1B2A5E, 0xFF3B1D5E}));
        bigClockView = new TextView(context);
        bigClockView.setTextColor(Color.WHITE);
        bigClockView.setTextSize(88);
        bigClockView.setTypeface(Typeface.DEFAULT_BOLD);
        bigClockView.setGravity(Gravity.CENTER);
        ((FrameLayout) fallbackView).addView(bigClockView,
                new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER));
        addView(fallbackView, new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        videoView = new VideoView(context);
        videoView.setVisibility(View.INVISIBLE);
        addView(videoView, new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        // 底部压暗 + 左下时钟/地点
        View scrim = new View(context);
        scrim.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x00000000, 0x99000000}));
        LayoutParams scrimLp = new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(190));
        scrimLp.gravity = Gravity.BOTTOM;
        addView(scrim, scrimLp);

        LinearLayout info = new LinearLayout(context);
        info.setOrientation(LinearLayout.VERTICAL);
        clockView = new TextView(context);
        clockView.setTextColor(Color.WHITE);
        clockView.setTextSize(44);
        clockView.setTypeface(Typeface.DEFAULT_BOLD);
        clockView.setShadowLayer(8f, 0f, 3f, 0xAA000000);
        placeView = new TextView(context);
        placeView.setTextColor(0xE6FFFFFF);
        placeView.setTextSize(17);
        placeView.setShadowLayer(6f, 0f, 2f, 0xAA000000);
        info.addView(clockView);
        info.addView(placeView);
        LayoutParams infoLp = new LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        infoLp.gravity = Gravity.BOTTOM | Gravity.START;
        infoLp.leftMargin = dp(56);
        infoLp.bottomMargin = dp(40);
        addView(info, infoLp);

        videoView.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
            @Override
            public void onPrepared(MediaPlayer mp) {
                mp.setVolume(0f, 0f);
                mp.setLooping(false);
                failures = 0;
                videoView.setVisibility(View.VISIBLE);
                fallbackView.setVisibility(View.GONE);
                videoView.start();
            }
        });
        videoView.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
            @Override
            public void onCompletion(MediaPlayer mp) {
                if (running) playNext();
            }
        });
        videoView.setOnErrorListener(new MediaPlayer.OnErrorListener() {
            @Override
            public boolean onError(MediaPlayer mp, int what, int extra) {
                if (!running) return true;
                failures++;
                if (failures >= CLIPS.length) {
                    // 全部失败（多半没网）：停在壁纸+时钟回退层
                    videoView.setVisibility(View.INVISIBLE);
                    fallbackView.setVisibility(View.VISIBLE);
                    placeView.setText("航拍屏保 · 网络不可用");
                } else {
                    handler.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            if (running) playNext();
                        }
                    }, 1200);
                }
                return true;
            }
        });
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    void start() {
        if (running) return;
        running = true;
        failures = 0;
        index = new Random().nextInt(CLIPS.length);
        fallbackView.setVisibility(View.VISIBLE);
        videoView.setVisibility(View.INVISIBLE);
        updateClock();
        handler.removeCallbacks(clockTick);
        handler.post(clockTick);
        playCurrent();
    }

    void stop() {
        running = false;
        handler.removeCallbacksAndMessages(null);
        try {
            videoView.stopPlayback();
        } catch (Exception ignored) {
        }
    }

    private void playNext() {
        index = (index + 1) % CLIPS.length;
        playCurrent();
    }

    private void playCurrent() {
        Clip clip = CLIPS[index];
        placeView.setText(clip.title + " · 航拍屏保");
        try {
            videoView.setVideoURI(Uri.parse(clip.url));
            videoView.requestFocus();
        } catch (Exception e) {
            failures++;
            if (failures < CLIPS.length) {
                handler.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (running) playNext();
                    }
                }, 800);
            }
        }
    }

    private void updateClock() {
        Date now = new Date();
        String time = new SimpleDateFormat("HH:mm", Locale.CHINA).format(now);
        String date = new SimpleDateFormat("M月d日 EEEE", Locale.CHINA).format(now);
        clockView.setText(time);
        bigClockView.setText(time + "\n" + date);
    }
}
