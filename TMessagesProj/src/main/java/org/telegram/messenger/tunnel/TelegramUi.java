package org.telegram.messenger.tunnel;

import android.content.Context;
import android.graphics.drawable.Drawable;

import org.telegram.ui.ActionBar.Theme;

/**
 * 取主题色的小包装。
 *
 * 单独放一个类，是为了让 UI 代码不去直接 import Theme 的一大堆 key ——
 * 也方便以后主题 API 变化时只改这里。
 */
final class TelegramUi {

    private TelegramUi() {
    }

    static int textColor(Context context) {
        return Theme.getColor(Theme.key_windowBackgroundWhiteBlackText);
    }

    static int hintColor(Context context) {
        return Theme.getColor(Theme.key_windowBackgroundWhiteGrayText);
    }

    static int errorColor(Context context) {
        return Theme.getColor(Theme.key_text_RedRegular);
    }

    static Drawable getSelectableBackground(Context context) {
        return Theme.getSelectorDrawable(false);
    }
}
