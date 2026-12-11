package org.telegram.messenger.tunnel;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Build;
import android.os.SystemClock;

import org.telegram.messenger.FileLog;

/**
 * 网络切换监听：Wi-Fi ↔ 移动网络切换后重建隧道内核。
 *
 * 为什么必须重建：内核里通往 VPS 的 socket 在切网后变成死连接，
 * 它**不会报错**，只是静默卡住 —— 表现出来就是"显示已连接，但消息发不出去"。
 * 这是自研隧道客户端最常见的坑，靠重连逻辑救不回来，只能重建。
 */
public final class NetworkWatcher extends ConnectivityManager.NetworkCallback {

    /** 两次重建的最小间隔，避免网络抖动导致频繁重启内核。 */
    private static final long MIN_INTERVAL_MS = 2000;

    private static NetworkWatcher instance;
    private static long lastRestartTime;

    private NetworkWatcher() {
    }

    public static synchronized void start(Context context) {
        if (instance != null || context == null) {
            return;
        }
        try {
            ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) {
                return;
            }
            NetworkWatcher watcher = new NetworkWatcher();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                cm.registerDefaultNetworkCallback(watcher);
            } else {
                // minSdk 23：没有 registerDefaultNetworkCallback，退回带 NetworkRequest 的旧接口
                NetworkRequest request = new NetworkRequest.Builder()
                        .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                        .build();
                cm.registerNetworkCallback(request, watcher);
            }
            instance = watcher;
            FileLog.d("tunnel: network watcher started");
        } catch (Throwable t) {
            FileLog.e(t);
        }
    }

    public static synchronized void stop(Context context) {
        NetworkWatcher watcher = instance;
        if (watcher == null || context == null) {
            return;
        }
        try {
            ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm != null) {
                cm.unregisterNetworkCallback(watcher);
            }
        } catch (Throwable t) {
            FileLog.e(t);
        }
        instance = null;
        FileLog.d("tunnel: network watcher stopped");
    }

    @Override
    public void onAvailable(Network network) {
        long now = SystemClock.elapsedRealtime();
        if (now - lastRestartTime < MIN_INTERVAL_MS) {
            return;
        }
        if (!LocalTunnelManager.isRunning()) {
            return;
        }
        lastRestartTime = now;
        FileLog.d("tunnel: network changed, rebuilding kernel");
        LocalTunnelManager.restart();
    }
}
