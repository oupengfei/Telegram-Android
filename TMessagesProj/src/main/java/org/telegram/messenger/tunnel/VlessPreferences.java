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
    /** 订阅来源的节点，独立存放：更新订阅只写这个键，永远不碰 vless_links */
    private static final String KEY_SUB_LINKS = "vless_sub_links";
    /** 订阅地址（只保留一条） */
    private static final String KEY_SUB_URL = "vless_sub_url";
    /** 自定义节点名：每行 link<TAB>name */
    private static final String KEY_ALIASES = "vless_aliases";
    /** 被用户从订阅里删除的节点（墓碑），下次更新时过滤掉，避免又冒出来 */
    private static final String KEY_SUB_DELETED = "vless_sub_deleted";
    private static final String KEY_ACTIVE = "vless_active";
    /** 被官方代理临时顶掉的节点：保留 active，等代理关掉后自动恢复 */
    private static final String KEY_SUSPENDED = "vless_suspended";

    private VlessPreferences() {
    }

    public static List<String> getLinks() {
        return VlessStore.parse(MessagesController.getGlobalMainSettings().getString(KEY_LINKS, ""));
    }

    /** 手动添加的节点（历史键名保持不变，已有用户的节点不会被当成订阅节点） */
    public static List<String> getManualLinks() {
        return getLinks();
    }

    public static void setManualLinks(List<String> links) {
        setLinks(links);
    }

    /** 订阅来源的节点。 */
    public static List<String> getSubLinks() {
        return VlessStore.parse(MessagesController.getGlobalMainSettings().getString(KEY_SUB_LINKS, ""));
    }

    public static void setSubLinks(List<String> links) {
        MessagesController.getGlobalMainSettings()
                .edit()
                .putString(KEY_SUB_LINKS, VlessStore.join(links))
                .apply();
    }

    public static String getSubUrl() {
        String v = MessagesController.getGlobalMainSettings().getString(KEY_SUB_URL, "");
        return v == null || v.isEmpty() ? null : v;
    }

    public static void setSubUrl(String url) {
        MessagesController.getGlobalMainSettings()
                .edit()
                .putString(KEY_SUB_URL, url == null ? "" : url.trim())
                .apply();
    }

    /** 清除订阅：地址与订阅节点一起清掉，手动节点不受影响。 */
    public static void clearSubscription() {
        MessagesController.getGlobalMainSettings()
                .edit()
                .remove(KEY_SUB_URL)
                .remove(KEY_SUB_LINKS)
                .apply();
    }

    // ---------------- 节点名（别名） ----------------

    public static java.util.Map<String, String> getAliases() {
        return VlessStore.parseAliases(
                MessagesController.getGlobalMainSettings().getString(KEY_ALIASES, ""));
    }

    public static void setAliases(java.util.Map<String, String> aliases) {
        MessagesController.getGlobalMainSettings()
                .edit()
                .putString(KEY_ALIASES, VlessStore.joinAliases(aliases))
                .apply();
    }

    /** 设置/清除别名：name 为空即恢复默认名。 */
    public static void setAlias(String link, String name) {
        if (link == null) {
            return;
        }
        java.util.Map<String, String> aliases = getAliases();
        String trimmed = name == null ? "" : name.trim();
        if (trimmed.isEmpty()) {
            aliases.remove(link);
        } else {
            aliases.put(link, trimmed);
        }
        setAliases(aliases);
    }

    /** 展示用名字：自定义名 > URI 里的备注 > 地址。 */
    public static String getDisplayName(String link) {
        if (link == null) {
            return "";
        }
        String alias = getAliases().get(link);
        if (alias != null && !alias.isEmpty()) {
            return alias;
        }
        try {
            return VlessUriParser.parse(link).getName();
        } catch (Throwable ignore) {
            return VlessUiUtils.maskUrl(link);
        }
    }

    // ---------------- 订阅节点删除墓碑 ----------------

    public static List<String> getDeletedSubLinks() {
        return VlessStore.parse(
                MessagesController.getGlobalMainSettings().getString(KEY_SUB_DELETED, ""));
    }

    public static void setDeletedSubLinks(List<String> links) {
        MessagesController.getGlobalMainSettings()
                .edit()
                .putString(KEY_SUB_DELETED, VlessStore.join(links))
                .apply();
    }

    public static void markSubLinkDeleted(String link) {
        if (link == null) {
            return;
        }
        List<String> deleted = getDeletedSubLinks();
        if (!VlessStore.contains(deleted, link)) {
            deleted.add(link.trim());
            setDeletedSubLinks(deleted);
        }
    }

    /** 更新订阅后清掉已经不在订阅里的墓碑，避免无限增长。 */
    public static void pruneDeletedSubLinks(List<String> currentSubLinks) {
        List<String> deleted = getDeletedSubLinks();
        java.util.List<String> kept = new java.util.ArrayList<>();
        for (String d : deleted) {
            if (VlessStore.contains(currentSubLinks, d)) {
                kept.add(d);
            }
        }
        if (kept.size() != deleted.size()) {
            setDeletedSubLinks(kept);
        }
    }

    /** 展示/选择用的合并列表：手动在前，订阅在后，重复项以手动为准。 */
    public static List<String> getAllLinks() {
        return VlessStore.merge(getLinks(), getSubLinks());
    }

    /** 这条链接是否来自订阅（用于 UI 区分可否单独删除）。 */
    public static boolean isSubscriptionLink(String link) {
        return link != null && VlessStore.contains(getSubLinks(), link)
                && !VlessStore.contains(getLinks(), link);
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
        return getDisplayName(active);
    }
}
