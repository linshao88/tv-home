package com.linshao.tvhome;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.View;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

/**
 * 可选的无障碍按键注入服务（手机遥控用）。
 *
 * 普通应用没有 INJECT_EVENTS 权限，其他应用在前台时无法用 input 命令
 * 注入方向键（大概率被系统拒绝）。用户在系统设置里手动开启本服务后，
 * 遥控按键改走无障碍通道：返回/主页用全局动作，方向键用焦点搜索
 * （focusSearch + ACTION_FOCUS），OK 用焦点节点的点击动作，文字用
 * ACTION_SET_TEXT 写入当前输入框。不开启也不影响桌面内遥控、音量、
 * 应用启动和剪贴板传字。
 *
 * 本服务不读取屏幕内容做任何记录/上报，只在收到遥控指令时找焦点节点。
 */
public class RemoteKeysService extends AccessibilityService {

    static volatile RemoteKeysService instance;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
    }

    @Override
    public boolean onUnbind(android.content.Intent intent) {
        if (instance == this) instance = null;
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        if (instance == this) instance = null;
        super.onDestroy();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // 不处理事件内容，仅借无障碍通道注入按键
    }

    @Override
    public void onInterrupt() {
    }

    /** 系统设置里是否已开启本服务（实例可能还没连上，以设置值为准）。 */
    static boolean isEnabledInSettings(Context context) {
        try {
            String enabled = Settings.Secure.getString(
                    context.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            return enabled != null && enabled.contains(
                    context.getPackageName() + "/" + RemoteKeysService.class.getName());
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * 注入一个按键。返回 true 表示无障碍通道已处理；
     * false 表示处理不了（无焦点节点、菜单键无对应动作等），调用方应提示用户。
     */
    boolean injectKey(int keyCode) {
        try {
            switch (keyCode) {
                case KeyEvent.KEYCODE_BACK:
                    return performGlobalAction(GLOBAL_ACTION_BACK);
                case KeyEvent.KEYCODE_HOME:
                    return performGlobalAction(GLOBAL_ACTION_HOME);
                case KeyEvent.KEYCODE_DPAD_UP:
                    return moveFocus(View.FOCUS_UP);
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    return moveFocus(View.FOCUS_DOWN);
                case KeyEvent.KEYCODE_DPAD_LEFT:
                    return moveFocus(View.FOCUS_LEFT);
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                    return moveFocus(View.FOCUS_RIGHT);
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                    return clickFocused();
                default:
                    // 菜单键等没有无障碍等价动作
                    return false;
            }
        } catch (Exception e) {
            return false;
        }
    }

    private AccessibilityNodeInfo focusedNode() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return null;
        AccessibilityNodeInfo focused = root.findFocus(
                AccessibilityNodeInfo.FOCUS_INPUT);
        if (focused == null) {
            focused = root.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY);
        }
        if (focused == null) {
            // 没有焦点时把根节点当起点做焦点搜索
            return root;
        }
        recycleQuietly(root);
        return focused;
    }

    private boolean moveFocus(int direction) {
        AccessibilityNodeInfo current = focusedNode();
        if (current == null) return false;
        AccessibilityNodeInfo target = null;
        try {
            target = current.focusSearch(direction);
            if (target == null) return false;
            if (target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)) {
                return true;
            }
            return target.performAction(
                    AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS);
        } finally {
            recycleQuietly(target);
            recycleQuietly(current);
        }
    }

    private boolean clickFocused() {
        AccessibilityNodeInfo node = focusedNode();
        // 焦点节点本身不可点击时逐级找可点击的父节点
        for (int depth = 0; node != null && depth < 6; depth++) {
            if (node.isClickable()
                    && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                recycleQuietly(node);
                return true;
            }
            AccessibilityNodeInfo parent = node.getParent();
            recycleQuietly(node);
            node = parent;
        }
        recycleQuietly(node);
        return false;
    }

    /**
     * 把文字写入当前输入框（追加到已有内容后）。当前焦点不是可编辑
     * 节点时返回 false，调用方改走剪贴板 + 提示。
     */
    boolean injectText(String text) {
        AccessibilityNodeInfo node = null;
        try {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root == null) return false;
            node = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
            recycleQuietly(root);
            if (node == null || !node.isEditable()) return false;
            CharSequence existing = node.getText();
            // 输入框为空时 getText 可能返回提示文字（hint），不能当已有内容
            if (Build.VERSION.SDK_INT >= 26 && node.isShowingHintText()) {
                existing = null;
            }
            String combined = (existing != null ? existing.toString() : "")
                    + text;
            Bundle args = new Bundle();
            args.putCharSequence(
                    AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                    combined);
            return node.performAction(
                    AccessibilityNodeInfo.ACTION_SET_TEXT, args);
        } catch (Exception e) {
            return false;
        } finally {
            recycleQuietly(node);
        }
    }

    private static void recycleQuietly(AccessibilityNodeInfo node) {
        if (node == null) return;
        if (Build.VERSION.SDK_INT >= 33) return; // 33+ 已废弃回收
        try {
            node.recycle();
        } catch (Exception ignored) {
        }
    }
}
