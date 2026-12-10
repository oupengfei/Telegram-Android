package org.telegram.messenger.tunnel;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.widget.Toast;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.BuildVars;
import org.telegram.messenger.FileLog;

/**
 * 通过 adb 广播控制隧道，给第一版提供免 UI 的入口。
 *
 * <pre>
 * # 写入链接并立即连接（debug 包）
 * adb shell am broadcast -a org.telegram.messenger.tunnel.SET_LINK \
 *     --es link 'vless://uuid@host:443?security=tls&flow=xtls-rprx-vision&sni=host#node'
 *
 * adb shell am broadcast -a org.telegram.messenger.tunnel.START
 * adb shell am broadcast -a org.telegram.messenger.tunnel.STOP
 * adb shell am broadcast -a org.telegram.messenger.tunnel.CLEAR
 * </pre>
 *
 * 安全：release 包直接忽略所有指令（只认 DEBUG_VERSION），避免被外部 App 注入节点链接。
 */
public class TunnelCommandReceiver extends BroadcastReceiver {

    public static final String ACTION_SET_LINK = "org.telegram.messenger.tunnel.SET_LINK";
    public static final String ACTION_START = "org.telegram.messenger.tunnel.START";
    public static final String ACTION_STOP = "org.telegram.messenger.tunnel.STOP";
    public static final String ACTION_CLEAR = "org.telegram.messenger.tunnel.CLEAR";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !BuildVars.DEBUG_VERSION) {
            return;
        }
        final String action = intent.getAction();
        if (action == null) {
            return;
        }
        try {
            switch (action) {
                case ACTION_SET_LINK: {
                    String link = intent.getStringExtra("link");
                    VlessConfig config = TunnelBootstrap.saveLink(link);
                    toast("已保存节点：" + config.describe());
                    TunnelBootstrap.startAsync();
                    break;
                }
                case ACTION_START:
                    TunnelBootstrap.startAsync();
                    toast("隧道启动中…");
                    break;
                case ACTION_STOP:
                    TunnelBootstrap.stop();
                    toast("隧道已停止");
                    break;
                case ACTION_CLEAR:
                    TunnelBootstrap.stop();
                    TunnelBootstrap.clear();
                    toast("已清除节点配置");
                    break;
                default:
                    break;
            }
        } catch (VlessParseException e) {
            // 字段级错误，直接告诉用户哪一项不对
            toast("链接有问题：" + e.getMessage());
            FileLog.e("tunnel link rejected: " + e.getMessage());
        } catch (Throwable t) {
            FileLog.e(t);
            toast("操作失败：" + t.getMessage());
        }
    }

    private void toast(final String text) {
        FileLog.d("tunnel: " + text);
        AndroidUtilities.runOnUIThread(() -> {
            try {
                Toast.makeText(
                        org.telegram.messenger.ApplicationLoader.applicationContext,
                        text, Toast.LENGTH_LONG).show();
            } catch (Throwable ignore) {
            }
        });
    }
}
