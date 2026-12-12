package org.telegram.messenger.tunnel;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * 节点列表的纯逻辑：多行文本 ↔ 链接列表。
 *
 * 刻意不碰 Android API（不用 String.join 之类 minSdk 26 才有的方法），
 * 这样能在纯 JDK 下跑单测 —— 存储格式错了是最难查的一类 bug。
 */
public final class VlessStore {

    private static final String PREFIX = "vless://";
    private static final String SEPARATOR = "\n";

    private VlessStore() {
    }

    /**
     * 把用户粘贴的多行文本解析成链接列表。
     *
     * 规则：逐行 trim、只保留以 {@code vless://} 开头的行、按出现顺序去重、
     * 忽略空行与无关文本（用户从别处复制时常带说明文字）。
     */
    public static List<String> parse(String raw) {
        LinkedHashSet<String> set = new LinkedHashSet<>();
        if (raw == null || raw.isEmpty()) {
            return new ArrayList<>();
        }
        for (String line : raw.split("\r?\n")) {
            String t = line.trim();
            if (t.length() <= PREFIX.length()) {
                continue;
            }
            if (!t.regionMatches(true, 0, PREFIX, 0, PREFIX.length())) {
                continue;
            }
            set.add(t);
        }
        return new ArrayList<>(set);
    }

    /** 列表 → 存储串。 */
    public static String join(List<String> links) {
        if (links == null || links.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (String l : links) {
            if (l == null || l.isEmpty()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(SEPARATOR);
            }
            sb.append(l);
        }
        return sb.toString();
    }

    /** 在已有串上追加新粘贴的内容，跨列表去重。 */
    public static List<String> add(String existing, String raw) {
        LinkedHashSet<String> set = new LinkedHashSet<>(parse(existing));
        set.addAll(parse(raw));
        return new ArrayList<>(set);
    }

    /** 删除某一条。 */
    public static List<String> remove(String existing, String link) {
        List<String> list = parse(existing);
        if (link != null) {
            list.remove(link.trim());
        }
        return list;
    }

    /**
     * 合并"手动"与"订阅"两组节点，用于展示与选择。
     *
     * 规则：手动在前、保持原顺序；订阅里与手动重复的链接直接丢弃（手动优先）。
     * 纯函数，方便单测断言"更新订阅不会动手动节点"。
     */
    public static List<String> merge(List<String> manual, List<String> subscription) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        if (manual != null) {
            out.addAll(manual);
        }
        if (subscription != null) {
            out.addAll(subscription); // 已存在的不会重复加入
        }
        return new ArrayList<>(out);
    }

    /** 判断某个链接是否在列表中（用于"当前节点是否还在新订阅里"）。 */
    public static boolean contains(List<String> links, String link) {
        return links != null && link != null && links.contains(link.trim());
    }

    /**
     * 解析别名表。存储格式：每行 {@code link<TAB>name}。
     * 链接里不会出现制表符，可以安全用 TAB 分隔。
     */
    public static java.util.Map<String, String> parseAliases(String raw) {
        java.util.LinkedHashMap<String, String> out = new java.util.LinkedHashMap<>();
        if (raw == null || raw.isEmpty()) {
            return out;
        }
        for (String line : raw.split("\n")) {
            int tab = line.indexOf('\t');
            if (tab <= 0) {
                continue;
            }
            String link = line.substring(0, tab).trim();
            String name = line.substring(tab + 1).trim();
            if (!link.isEmpty() && !name.isEmpty()) {
                out.put(link, name);
            }
        }
        return out;
    }

    /** 别名表 -> 存储串。 */
    public static String joinAliases(java.util.Map<String, String> aliases) {
        if (aliases == null || aliases.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (java.util.Map.Entry<String, String> e : aliases.entrySet()) {
            if (e.getKey() == null || e.getValue() == null || e.getValue().isEmpty()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(e.getKey()).append('\t').append(e.getValue());
        }
        return sb.toString();
    }

    /** 从一串链接里取第一条能解析的。 */
    public static String firstValid(String existing) {
        for (String l : parse(existing)) {
            try {
                VlessUriParser.parse(l);
                return l;
            } catch (VlessParseException ignore) {
            }
        }
        return null;
    }
}
