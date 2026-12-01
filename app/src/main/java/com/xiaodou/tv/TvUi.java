package com.xiaodou.tv;

import android.view.SoundEffectConstants;
import android.view.View;
import android.view.ViewGroup;

/**
 * 电视遥控器没有鼠标，全靠焦点。所有可聚焦控件统一加"放大 + 提示音"，
 * 让你一眼看到现在停在哪一个按钮上。
 */
public class TvUi {

    public static void bindFocus(View root) {
        walk(root);
    }

    private static void walk(View v) {
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) walk(g.getChildAt(i));
        }
        if (v.isFocusable()) {
            v.setOnFocusChangeListener((view, has) -> {
                float s = has ? 1.06f : 1f;
                view.animate().scaleX(s).scaleY(s).setDuration(120).start();
                if (has) view.playSoundEffect(SoundEffectConstants.NAVIGATION_DOWN);
            });
        }
    }
}
