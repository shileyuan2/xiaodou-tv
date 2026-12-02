package com.xiaodou.tv;

import android.inputmethodservice.InputMethodService;
import android.view.View;
import android.view.ViewGroup;

/**
 * 无界面输入法：作为"当前输入法"存在，让小爱识别出来的文字有地方可落，
 * 但自己一个像素都不画——屏幕上永远不会出现键盘。
 * 同时把识别结果直接转交给 App，避免输入框失焦时丢字。
 */
public class SilentIme extends InputMethodService {

    @Override
    public View onCreateInputView() {
        View v = new View(this);
        v.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1));
        v.setAlpha(0f);
        return v;
    }

    @Override
    public boolean onEvaluateInputViewShown() {
        return false;
    }

}
