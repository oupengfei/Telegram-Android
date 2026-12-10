package org.telegram.messenger.tunnel;

import android.content.SharedPreferences;
import android.text.TextUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessagesController;

/**
 * 隧道配置的保存与自动启动。
 *
 * 第一版刻意不做设置页 UI：链接通过 adb 广播写入（见 {@link TunnelCommandReceiver}），
 * 启动时自动连接。这样能用最小改动先验证"App 内建隧道"这条链路是否成立，
 * UI 等链路跑通再做，避免一开始就陷进 Telegram 的 UI 体系。
 */
public final class TunnelBootstrap {

    /** 存在 Telegram 自己的主设置里，不额外开 SharedPreferences 文件。 */
    private static final String KEY_LINK = "tunnel_vless_link";
    private static final String KEY_ENABLED = "tunnel_vless_enabled";

    /** 启动延迟：等 ConnectionsManager / native 层初始化完成，否则代理设置会被覆盖。 */
    private static final long AUTOSTART_DELAY_MS = 4000;

    private TunnelBootstrap() {
    }

    private static SharedPreferences prefs() {
        return MessagesController.getGlobalMainSettings();
    }

    public static String getLink() {
        return prefs().getString(KEY_LINK, "");
    }

    public static boolean isEnabled() {
        return prefs().getBoolean(KEY_ENABLED, false) && !TextUtils.isEmpty(getLink());
    }

    /** 写入链接并开启自动连接。返回解析结果，解析失败时异常信息可直接展示。 */
    public static VlessConfig saveLink(String link) throws VlessParseException {
        VlessConfig config = VlessUriParser.parse(link); // 先解析，坏链接不落盘
        prefs().edit()
                .putString(KEY_LINK, link.trim())
                .putBoolean(KEY_ENABLED, true)
                .apply();
        return config;
    }

    public static void setEnabled(boolean enabled) {
        prefs().edit().putBoolean(KEY_ENABLED, enabled).apply();
    }

    public static void clear() {
        prefs().edit().remove(KEY_LINK).putBoolean(KEY_ENABLED, false).apply();
    }

    /** 由 ApplicationLoader 调用。异常一律吞掉：隧道起不来也不能影响 App 启动。 */
    public static void scheduleAutoStart() {
        if (!isEnabled()) {
            return;
        }
        AndroidUtilities.runOnUIThread(TunnelBootstrap::startAsync, AUTOSTART_DELAY_MS);
    }

    public static void startAsync() {
        if (!isEnabled() || LocalTunnelManager.isRunning()) {
            return;
        }
        final String link = getLink();
        new Thread(() -> {
            try {
                VlessConfig config = VlessUriParser.parse(link);
                String envPath = ApplicationLoader.applicationContext.getFilesDir().getAbsolutePath();
                boolean ok = LocalTunnelManager.start(config, envPath);
                FileLog.d("tunnel autostart: " + (ok ? "ok" : "failed"));
            } catch (Throwable t) {
                FileLog.e(t);
            }
        }, "tunnel-autostart").start();
    }

    public static void stop() {
        try {
            LocalTunnelManager.stop();
        } catch (Throwable t) {
            FileLog.e(t);
        }
    }
}
