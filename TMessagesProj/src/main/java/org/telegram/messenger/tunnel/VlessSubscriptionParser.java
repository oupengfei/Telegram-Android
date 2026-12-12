package org.telegram.messenger.tunnel;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/**
 * 订阅内容解析：把一段订阅体变成 vless 链接列表。
 *
 * 订阅体可能是：
 * <ul>
 *   <li>base64 编码的文本（绝大多数机场都是这种），里面一堆链接换行分隔；</li>
 *   <li>直接的明文链接列表（少数服务端）；</li>
 *   <li>上面两种里夹着 ss:// / vmess:// / trojan:// / hysteria2:// 等其它协议。</li>
 * </ul>
 * 本类只挑出 {@code vless://}，其它协议计入 ignored 供 UI 提示，不报错。
 */
public final class VlessSubscriptionParser {

    private static final String VLESS_SCHEME = "vless://";

    private VlessSubscriptionParser() {
    }

    public static final class Result {
        /** 解析出的 vless 链接（已去重、保持出现顺序）。 */
        public final List<String> links;
        /** 被忽略的其它协议链接条数。 */
        public final int ignored;
        /** 内容是否为 base64（供 UI/日志说明，不参与逻辑）。 */
        public final boolean base64;

        Result(List<String> links, int ignored, boolean base64) {
            this.links = links;
            this.ignored = ignored;
            this.base64 = base64;
        }
    }

    /**
     * @param body 订阅接口返回的原始响应体
     */
    public static Result parse(String body) {
        if (body == null) {
            return new Result(new ArrayList<>(), 0, false);
        }
        String trimmed = body.trim();
        if (trimmed.isEmpty()) {
            return new Result(new ArrayList<>(), 0, false);
        }

        boolean isBase64 = false;
        String text = trimmed;
        if (!containsVless(trimmed)) {
            // 不含明文的 vless:// → 大概率是 base64
            String decoded = Base64Codec.decodeToString(trimmed);
            if (decoded != null && containsVless(decoded)) {
                text = decoded;
                isBase64 = true;
            }
            // 解码失败或不含 vless → 退回明文处理（可能真的没有节点）
        }

        LinkedHashSet<String> vless = new LinkedHashSet<>();
        int ignored = 0;
        for (String line : text.split("\r?\n")) {
            String t = line.trim();
            if (t.isEmpty()) {
                continue;
            }
            if (startsWithIgnoreCase(t, VLESS_SCHEME) && t.length() > VLESS_SCHEME.length()) {
                vless.add(t);
            } else if (looksLikeUri(t)) {
                // 其它协议：ss:// vmess:// trojan:// hysteria2:// …，只计数不报错
                ignored++;
            }
            // 其余的是说明文字，完全忽略
        }
        return new Result(new ArrayList<>(vless), ignored, isBase64);
    }

    private static boolean containsVless(String s) {
        return s.toLowerCase(Locale.ROOT).contains(VLESS_SCHEME);
    }

    private static boolean startsWithIgnoreCase(String s, String prefix) {
        return s.regionMatches(true, 0, prefix, 0, prefix.length());
    }

    /** 形如 `xxx://` 视为"某种代理协议"，用来统计被忽略的节点数。 */
    private static boolean looksLikeUri(String s) {
        int i = s.indexOf("://");
        if (i <= 0) {
            return false;
        }
        for (int k = 0; k < i; k++) {
            char c = s.charAt(k);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '+' || c == '-' || c == '.';
            if (!ok) {
                return false;
            }
        }
        return true;
    }
}
