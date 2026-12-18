package com.linshao.tvhome;

import android.service.dreams.DreamService;

/**
 * 系统屏保服务：在电视「屏保」设置里选中「航拍屏保」后，
 * 系统闲置时自动进入；任意键退出（系统处理）。
 */
public class AerialDreamService extends DreamService {

    private ScreensaverView screensaverView;

    @Override
    public void onAttachedToWindow() {
        super.onAttachedToWindow();
        setInteractive(false);
        setFullscreen(true);
        screensaverView = new ScreensaverView(this);
        setContentView(screensaverView);
    }

    @Override
    public void onDreamingStarted() {
        super.onDreamingStarted();
        if (screensaverView != null) {
            screensaverView.start();
        }
    }

    @Override
    public void onDreamingStopped() {
        if (screensaverView != null) {
            screensaverView.stop();
        }
        super.onDreamingStopped();
    }

    @Override
    public void onDetachedFromWindow() {
        if (screensaverView != null) {
            screensaverView.stop();
            screensaverView = null;
        }
        super.onDetachedFromWindow();
    }
}
