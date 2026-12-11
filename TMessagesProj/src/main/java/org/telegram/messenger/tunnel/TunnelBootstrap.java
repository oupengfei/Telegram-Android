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

    /** 启动延迟：等 ConnectionsManager / native 层初始化完成，否则代理设置会被覆盖。 */
    private static final long AUTOSTART_DELAY_MS = 4000;

    private TunnelBootstrap() {
    }

    /**
     * 是否已选中节点 —— 直接以 {@link VlessPreferences#getActive()} 为准。
     *
     * 这里曾经用独立的 "tunnel_vless_enabled" 开关，结果 UI 走的是 active 字段，
     * 两者对不上，导致"重启 App 后不会自动连接"。统一成一个来源，以后不会再分叉。
     */
    public static boolean isEnabled() {
        return VlessPreferences.getActive() != null;
    }

    public static String getLink() {
        String link = VlessPreferences.getActive();
        return link == null ? "" : link;
    }

    /** 写入链接并选中（供 adb 广播入口使用）。返回解析结果，解析失败时异常信息可直接展示。 */
    public static VlessConfig saveLink(String link) throws VlessParseException {
        VlessConfig config = VlessUriParser.parse(link); // 先解析，坏链接不落盘
        VlessPreferences.setLinks(VlessStore.add(VlessStore.join(VlessPreferences.getLinks()), link));
        VlessPreferences.setActive(link.trim());
        return config;
    }

    public static void setEnabled(boolean enabled) {
        if (!enabled) {
            VlessPreferences.setActive(null);
        }
    }

    public static void clear() {
        VlessPreferences.setLinks(java.util.Collections.<String>emptyList());
        VlessPreferences.setActive(null);
    }

    /** 由 ApplicationLoader 调用。异常一律吞掉：隧道起不来也不能影响 App 启动。 */
    public static void scheduleAutoStart() {
        if (!isEnabled()) {
            return;
        }
        AndroidUtilities.runOnUIThread(TunnelBootstrap::startAsync, AUTOSTART_DELAY_MS);
    }

    private static volatile boolean starting;
    private static volatile int retries;
    private static final int MAX_RETRIES = 2;

    public static void startAsync() {
        if (!isEnabled() || LocalTunnelManager.isRunning() || starting || VlessPreferences.isSuspended()) {
            return;
        }
        starting = true;
        final String link = getLink();
        new Thread(() -> {
            try {
                VlessConfig config = VlessUriParser.parse(link);
                String envPath = ApplicationLoader.applicationContext.getFilesDir().getAbsolutePath();
                boolean ok = LocalTunnelManager.start(config, envPath);
                FileLog.d("tunnel autostart: " + (ok ? "ok" : "failed: " + LocalTunnelManager.getLastError()));
                if (!ok) {
                    // 开机首次启动时网络/内核可能还没就绪，10 秒后重试；最多 3 次，
                    // 不能无限重试 —— 那会变成每 10 秒唤醒一次的后台耗电大户
                    if (retries++ < MAX_RETRIES) {
                        AndroidUtilities.runOnUIThread(() -> {
                            starting = false;
                            if (!LocalTunnelManager.isRunning()) {
                                startAsync();
                            }
                        }, 10000);
                        return;
                    }
                    FileLog.e("tunnel autostart: giving up after " + retries + " attempts");
                } else {
                    retries = 0;
                }
            } catch (Throwable t) {
                FileLog.e(t);
            }
            starting = false;
        }, "tunnel-autostart").start();
    }

    /** 官方代理关掉后调用：如果之前是被顶掉的，重新连上 */
    public static void resumeIfSuspended() {
        if (!VlessPreferences.isSuspended()) {
            return;
        }
        VlessPreferences.setSuspended(false);
        startAsync();
    }

    public static void stop() {
        try {
            LocalTunnelManager.stop();
        } catch (Throwable t) {
            FileLog.e(t);
        }
    }
}
