package org.telegram.messenger.tunnel;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.utils.proxy.ProxySettings;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 本地隧道生命周期：起内核 → 把 tgnet 接到 127.0.0.1 → 守护 → 可回退。
 *
 * <p>接线只用一个官方公开方法：
 * <pre>
 *   ConnectionsManager.setProxySettings(boolean enabled, ProxySettings settings)
 * </pre>
 * 传 {@code ProxySettings.Type.SOCKS5} + {@code 127.0.0.1:<本地端口>}。
 *
 * <p><b>注意：</b>本文件依赖 Android SDK 与 Telegram 内部类，需随工程编译验证。
 */
public final class LocalTunnelManager {

    public static final int STATE_STOPPED = 0;
    public static final int STATE_STARTING = 1;
    public static final int STATE_RUNNING = 2;
    public static final int STATE_ERROR = 3;

    public interface Listener {
        void onStateChanged(int state, String message);
    }

    private static volatile int state = STATE_STOPPED;
    private static volatile int localPort;
    private static final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private static volatile String lastError;
    private static volatile VlessConfig lastConfig;
    private static volatile String lastEnvPath;
    /** 起隧道前用户自己的代理开关状态，退出时还原 */
    private static volatile boolean savedProxyEnabled;

    private LocalTunnelManager() {
    }

    public static void addListener(Listener l) {
        if (l != null && !listeners.contains(l)) {
            listeners.add(l);
        }
    }

    public static void removeListener(Listener l) {
        listeners.remove(l);
    }

    public static int getState() {
        return state;
    }

    public static int getLocalPort() {
        return localPort;
    }

    public static boolean isRunning() {
        return state == STATE_RUNNING && localPort != 0 && TunnelCore.isRunning();
    }

    /**
     * 启动隧道。调用方负责在后台线程执行（内核启动会阻塞几百毫秒）。
     */
    public static synchronized boolean start(VlessConfig config, String envPath) {
        if (isRunning()) {
            return true;
        }
        setState(STATE_STARTING, null);
        int port = 0;
        try {
            port = pickFreeLoopbackPort();
            String json = KernelConfigBuilder.build(config, port);
            if (!TunnelCore.start(envPath, json)) {
                lastError = "内核启动失败";
                setState(STATE_ERROR, lastError);
                return false;
            }
            localPort = port;
            lastConfig = config;
            lastEnvPath = envPath;
            attachToTelegram(port);
            NetworkWatcher.start(ApplicationLoader.applicationContext);
            lastError = null;
            setState(STATE_RUNNING, null);
            return true;
        } catch (VlessParseException e) {
            FileLog.e(e);
            lastError = e.getMessage();
            setState(STATE_ERROR, lastError);
            return false;
        } catch (IOException e) {
            FileLog.e(e);
            lastError = "找不到可用的本地端口";
            setState(STATE_ERROR, lastError);
            return false;
        }
    }

    public static synchronized void stop() {
        NetworkWatcher.stop(ApplicationLoader.applicationContext);
        TunnelCore.stop();
        localPort = 0;
        detachFromTelegram();
        setState(STATE_STOPPED, null);
    }

    /**
     * 用 Telegram 自带的 checkProxy 做健康检查 —— 量的是"能不能连上 Telegram DC"，
     * 而不是随便 ping 一个网站。
     */
    public static void checkHealth(final long timeoutMs) {
        final int port = localPort;
        if (port == 0) {
            return;
        }
        final ProxySettings settings = ProxySettings.builder()
                .setType(ProxySettings.Type.SOCKS5)
                .setAddress("127.0.0.1")
                .setPort(port)
                .build();
        // time == -1 表示不可用，否则是真实 ping 值
        ConnectionsManager.getInstance(UserConfig.selectedAccount)
                .checkProxy(settings, time -> {
                    if (time == -1) {
                        FileLog.e("tunnel health check failed");
                        setState(STATE_ERROR, "隧道已断开");
                    }
                });
    }

    // ------------------------------------------------------------------

    private static void attachToTelegram(int port) {
        ProxySettings settings = ProxySettings.builder()
                .setType(ProxySettings.Type.SOCKS5)
                .setAddress("127.0.0.1")
                .setPort(port)
                .build();
        // 互斥：隧道接管期间把官方代理开关置为关闭，
        // 否则 Telegram 启动时（ConnectionsManager.init）会用官方代理覆盖我们。
        try {
            savedProxyEnabled = MessagesController.getGlobalMainSettings().getBoolean("proxy_enabled", false);
            if (savedProxyEnabled) {
                MessagesController.getGlobalMainSettings().edit().putBoolean("proxy_enabled", false).apply();
            }
        } catch (Throwable t) {
            FileLog.e(t);
        }
        ConnectionsManager.setProxySettings(true, settings);
        // 注意：这里只切了 tgnet。UI 上的"当前代理"（SharedConfig.currentProxy）
        // 要不要同步，取决于后续任务 4 的互斥策略，先不擅自改。
    }

    /**
     * 退出隧道时还原用户原来的代理状态。
     *
     * 直接 setProxySettings(false) 会顺手把用户自己配的官方代理也关掉 ——
     * 用户会觉得"我一关隧道，代理设置怎么没了"。
     */
    private static void detachFromTelegram() {
        try {
            if (savedProxyEnabled) {
                MessagesController.getGlobalMainSettings().edit().putBoolean("proxy_enabled", true).apply();
            }
            boolean proxyEnabled = MessagesController.getGlobalMainSettings().getBoolean("proxy_enabled", false);
            if (proxyEnabled && SharedConfig.currentProxy != null) {
                ConnectionsManager.setProxySettings(true, SharedConfig.currentProxy.settings);
            } else {
                ConnectionsManager.setProxySettings(false, null);
            }
        } catch (Throwable t) {
            FileLog.e(t);
        }
    }

    /**
     * 切换到另一个节点。若正在运行，先停掉旧内核再起新的 ——
     * start() 里有"已在运行就直接返回"的短路，不能直接拿它做切换，
     * 否则界面显示新节点、实际流量还走旧节点。
     */
    public static synchronized boolean switchTo(VlessConfig config, String envPath) {
        if (isRunning()) {
            stop();
        }
        return start(config, envPath);
    }

    /**
     * 被官方代理顶掉时调用：停掉内核但**保留选中的节点**，
     * 等官方代理关掉后再自动恢复（见 TunnelBootstrap.resumeIfSuspended）。
     */
    public static synchronized void suspendForProxy() {
        VlessPreferences.setSuspended(true);
        stop();
    }

    /**
     * 重建隧道：切网后旧 socket 已成死连接，必须换新端口重新拉起内核。
     * 对上层完全透明，UI 状态不闪断。
     */
    public static synchronized void restart() {
        VlessConfig config = lastConfig;
        String envPath = lastEnvPath;
        if (config == null || envPath == null) {
            return;
        }
        FileLog.d("tunnel: restarting kernel");
        NetworkWatcher.stop(ApplicationLoader.applicationContext);
        TunnelCore.stop();
        localPort = 0;
        start(config, envPath);
    }

    /**
     * 主动广播一次当前状态。
     * 用于"偏好已经变了但状态没变"的场景（比如连接失败回滚 active），
     * 否则界面会停在旧显示上。
     */
    public static void notifyState() {
        setState(state, lastError);
    }

    /** 最近一次失败的可读原因，供 UI 展示。 */
    public static String getLastError() {
        return lastError;
    }

    /** 先 bind 0 让系统挑一个空闲端口，再释放给内核用。 */
    private static int pickFreeLoopbackPort() throws IOException {
        try (ServerSocket s = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            return s.getLocalPort();
        }
    }

    private static void setState(final int newState, final String message) {
        state = newState;
        if (listeners.isEmpty()) {
            return;
        }
        AndroidUtilities.runOnUIThread(() -> {
            for (Listener l : listeners) {
                try {
                    l.onStateChanged(newState, message);
                } catch (Throwable t) {
                    FileLog.e(t);
                }
            }
        });
    }
}
