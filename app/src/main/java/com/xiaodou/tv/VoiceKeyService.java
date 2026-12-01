package com.xiaodou.tv;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.Intent;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.List;

/**
 * 无障碍服务：两条关键作用
 * 1) 全局拦截遥控器语音键，把唤醒事件抢过来交给小豆
 * 2) 提供按键注入、文字输入能力
 *
 * 重要：这个服务被系统开启后，开机会被系统自动重新绑定，
 * 因此它同时是我们最可靠的自启动通道。
 */
public class VoiceKeyService extends AccessibilityService {

    private static VoiceKeyService INSTANCE;

    public static VoiceKeyService get() {
        return INSTANCE;
    }

    public static boolean injectKey(KeyEvent down, KeyEvent up) {
        return false;
    }

    public static boolean globalAction(int action) {
        VoiceKeyService s = INSTANCE;
        return s != null && s.performGlobalAction(action);
    }

    /** 点一下当前获得焦点的控件 */
    public static boolean clickFocused() {
        VoiceKeyService s = INSTANCE;
        if (s == null) return false;
        try {
            AccessibilityNodeInfo root = s.getRootInActiveWindow();
            if (root == null) return false;
            AccessibilityNodeInfo f = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
            if (f == null) f = root.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY);
            if (f == null) return false;
            AccessibilityNodeInfo clickable = f;
            while (clickable != null && !clickable.isClickable()) {
                clickable = clickable.getParent();
            }
            if (clickable == null) clickable = f;
            return clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        } catch (Exception e) {
            return false;
        }
    }

    /** 翻页/滚动：替代无法注入的方向键 */
    public static boolean scroll(boolean forward) {
        VoiceKeyService s = INSTANCE;
        if (s == null) return false;
        try {
            AccessibilityNodeInfo root = s.getRootInActiveWindow();
            if (root == null) return false;
            AccessibilityNodeInfo target = root.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY);
            if (target == null) {
                if (root.getChildCount() > 0) target = root.getChild(0);
                else target = root;
            }
            return target.performAction(forward
                    ? AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                    : AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean inputToFocus(String text) {
        VoiceKeyService s = INSTANCE;
        if (s == null || text == null) return false;
        try {
            AccessibilityNodeInfo root = s.getRootInActiveWindow();
            if (root == null) return false;
            AccessibilityNodeInfo focus = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
            if (focus == null) return false;
            Bundle args = new Bundle();
            args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
            return focus.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        INSTANCE = this;
        AccessibilityServiceInfo info = getServiceInfo();
        if (info != null) {
            info.flags |= AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS;
            setServiceInfo(info);
        }
        // 系统启动后自动拉起常驻监听
        if (Config.getBool(this, Config.K_AUTO_BOOT, true)) {
            WakeService.start(this);
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // 不需要监听页面内容变化，留空
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        int code = event.getKeyCode();
        int learn = Config.getInt(this, Config.K_KEYCODE, -1);
        int trigger = learn > 0 ? learn : KeyEvent.KEYCODE_VOICE_ASSIST;

        boolean isVoiceKey = code == trigger
                || code == KeyEvent.KEYCODE_VOICE_ASSIST
                || code == KeyEvent.KEYCODE_SEARCH
                || code == KeyEvent.KEYCODE_ASSIST;

        if (isVoiceKey && event.getAction() == KeyEvent.ACTION_DOWN) {
            Launch.wake(this, "key");
            return true; // 吞掉，不再传给系统小爱
        }
        if (isVoiceKey && event.getAction() == KeyEvent.ACTION_UP) {
            return true;
        }
        return false;
    }

    @Override
    public boolean onUnbind(Intent intent) {
        INSTANCE = null;
        return super.onUnbind(intent);
    }
}
