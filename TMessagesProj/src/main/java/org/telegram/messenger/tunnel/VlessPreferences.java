package org.telegram.messenger.tunnel;

import org.telegram.messenger.MessagesController;

import java.util.List;

/**
 * 节点列表与当前选中项的持久化。
 *
 * 故意存在 Telegram 自己的主设置里（与 "proxy_enabled" 同一个文件），
 * 不新增 SharedPreferences 文件，也不动 SharedConfig 的代理序列化格式 ——
 * 那是 v2 schema，改它会影响官方代理的兼容性。
 */
public final class VlessPreferences {

    private static final String KEY_LINKS = "vless_links";
    private static final String KEY_ACTIVE = "vless_active";
    /** 被官方代理临时顶掉的节点：保留 active，等代理关掉后自动恢复 */
    private static final String KEY_SUSPENDED = "vless_suspended";

    private VlessPreferences() {
    }

    public static List<String> getLinks() {
        return VlessStore.parse(MessagesController.getGlobalMainSettings().getString(KEY_LINKS, ""));
    }

    public static void setLinks(List<String> links) {
        MessagesController.getGlobalMainSettings()
                .edit()
                .putString(KEY_LINKS, VlessStore.join(links))
                .apply();
    }

    /** 当前被选中的节点链接，没有则为 null。 */
    public static String getActive() {
        String v = MessagesController.getGlobalMainSettings().getString(KEY_ACTIVE, "");
        return v == null || v.isEmpty() ? null : v;
    }

    public static void setActive(String link) {
        MessagesController.getGlobalMainSettings()
                .edit()
                .putString(KEY_ACTIVE, link == null ? "" : link)
                .apply();
    }

    public static boolean isSuspended() {
        return MessagesController.getGlobalMainSettings().getBoolean(KEY_SUSPENDED, false);
    }

    public static void setSuspended(boolean suspended) {
        MessagesController.getGlobalMainSettings()
                .edit()
                .putBoolean(KEY_SUSPENDED, suspended)
                .apply();
    }

    /** 已连接节点的显示名，未连接返回 null。 */
    public static String getActiveName() {
        String active = getActive();
        if (active == null || !LocalTunnelManager.isRunning()) {
            return null;
        }
        try {
            return VlessUriParser.parse(active).getName();
        } catch (VlessParseException e) {
            return null;
        }
    }
}
