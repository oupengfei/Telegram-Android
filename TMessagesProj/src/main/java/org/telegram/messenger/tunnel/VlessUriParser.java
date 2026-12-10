package org.telegram.messenger.tunnel;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 把一条 {@code vless://} 链接解析成 {@link VlessConfig}。
 *
 * 只做"解析 + 校验"，不生成内核配置（那是 {@link KernelConfigBuilder} 的事）。
 * 所有错误都抛 {@link VlessParseException}，message 直接可以展示给用户。
 *
 * 支持形态：
 * <pre>
 * vless://uuid@host:port?encryption=none&security=reality|tls|none
 *        &type=tcp|ws|grpc&flow=xtls-rprx-vision&sni=&fp=&pbk=&sid=&spx=
 *        &path=&host=&serviceName=&alpn=&allowInsecure=#备注
 * </pre>
 */
public final class VlessUriParser {

    private static final String SCHEME = "vless://";

    private static final Pattern UUID_PATTERN = Pattern.compile(
            "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");
    private static final Pattern HEX32 = Pattern.compile("^[0-9a-fA-F]{32}$");

    private VlessUriParser() {
    }

    public static VlessConfig parse(String raw) throws VlessParseException {
        if (raw == null) {
            throw new VlessParseException("", "链接为空");
        }
        String s = raw.trim();
        if (s.isEmpty()) {
            throw new VlessParseException("", "链接为空");
        }
        if (!startsWithIgnoreCase(s, SCHEME)) {
            throw new VlessParseException("", "不是 vless 链接：应以 vless:// 开头，当前是「"
                    + head(s, 16) + "」");
        }
        s = s.substring(SCHEME.length());

        // ---------- fragment（备注） ----------
        String name = null;
        int hash = s.indexOf('#');
        if (hash >= 0) {
            name = percentDecode(s.substring(hash + 1));
            s = s.substring(0, hash);
        }

        // ---------- query ----------
        String query = "";
        int q = s.indexOf('?');
        if (q >= 0) {
            query = s.substring(q + 1);
            s = s.substring(0, q);
        }

        // ---------- uuid@host:port ----------
        int at = s.lastIndexOf('@');
        if (at < 0) {
            throw new VlessParseException("uuid",
                    "缺少 uuid：正确格式是 vless://<uuid>@<host>:<port>?…");
        }
        String uuid = normalizeUuid(percentDecode(s.substring(0, at)));
        String hostPart = s.substring(at + 1).trim();

        // ---------- host / port（兼容 IPv6 方括号） ----------
        String host;
        String portStr;
        if (hostPart.startsWith("[")) {
            int close = hostPart.indexOf(']');
            if (close < 0) {
                throw new VlessParseException("host", "IPv6 地址缺少右方括号：请写成 [2001:db8::1]:443");
            }
            host = hostPart.substring(1, close);
            String rest = hostPart.substring(close + 1);
            if (!rest.startsWith(":") || rest.length() < 2) {
                throw new VlessParseException("port", "缺少端口：IPv6 地址后面要跟 :<端口>");
            }
            portStr = rest.substring(1);
        } else {
            int colon = hostPart.lastIndexOf(':');
            if (colon < 0) {
                throw new VlessParseException("port", "缺少端口：正确格式是 <host>:<port>");
            }
            if (hostPart.indexOf(':') != colon) {
                throw new VlessParseException("host",
                        "IPv6 地址需要用方括号包裹，例如 [2001:db8::1]:443");
            }
            host = hostPart.substring(0, colon);
            portStr = hostPart.substring(colon + 1);
        }
        host = host.trim();
        if (host.isEmpty()) {
            throw new VlessParseException("host", "服务器地址为空");
        }
        int port = parsePort(portStr);

        // ---------- 参数 ----------
        Map<String, String> p = parseQuery(query);

        VlessConfig.Security security = parseSecurity(p.get("security"));
        VlessConfig.Network network = parseNetwork(p.get("type"));

        String flow = trimToEmpty(p.get("flow"));
        String sni = firstNonEmpty(p.get("sni"), p.get("peer"), p.get("serverName"));
        String fingerprint = firstNonEmpty(p.get("fp"), p.get("fingerprint"));
        String publicKey = trimToEmpty(p.get("pbk"));
        String shortId = trimToEmpty(p.get("sid"));
        String spiderX = trimToEmpty(p.get("spx"));
        String wsPath = trimToEmpty(p.get("path"));
        String wsHost = trimToEmpty(p.get("host"));
        String grpcService = firstNonEmpty(p.get("serviceName"), p.get("service"));
        boolean allowInsecure = isTrue(p.get("allowInsecure")) || isTrue(p.get("insecure"));

        if (fingerprint.isEmpty() && security != VlessConfig.Security.NONE) {
            fingerprint = "chrome";
        }

        List<String> alpn = new ArrayList<>();
        String alpnRaw = trimToEmpty(p.get("alpn"));
        if (!alpnRaw.isEmpty()) {
            for (String part : alpnRaw.split(",")) {
                String v = part.trim();
                if (!v.isEmpty()) {
                    alpn.add(v);
                }
            }
        }

        // ---------- 语义校验（这是"坏链接明确报错"的核心） ----------
        if (security == VlessConfig.Security.REALITY) {
            if (publicKey.isEmpty()) {
                throw new VlessParseException("pbk",
                        "缺少 pbk 参数：Reality 传输必须提供公钥（服务端 xray x25519 生成的那串）");
            }
            if (sni.isEmpty()) {
                throw new VlessParseException("sni",
                        "缺少 sni 参数：Reality 必须指定伪装域名（与 pbk 成对出现）");
            }
            if (network != VlessConfig.Network.TCP) {
                throw new VlessParseException("type",
                        "Reality 只支持 tcp 传输，当前是 " + network.name().toLowerCase(Locale.ROOT));
            }
        }
        if (security == VlessConfig.Security.TLS && sni.isEmpty()) {
            // 不报错：回落到服务器地址当 sni，这与主流客户端行为一致
            sni = host;
        }

        return VlessConfig.builder()
                .setUuid(uuid)
                .setServer(host)
                .setPort(port)
                .setFlow(flow)
                .setSecurity(security)
                .setNetwork(network)
                .setSni(sni)
                .setFingerprint(fingerprint)
                .setPublicKey(publicKey)
                .setShortId(shortId)
                .setSpiderX(spiderX)
                .setWsPath(wsPath)
                .setWsHost(wsHost)
                .setGrpcServiceName(grpcService)
                .setAlpn(alpn)
                .setAllowInsecure(allowInsecure)
                .setName(name == null || name.isEmpty() ? host + ":" + port : name)
                .build();
    }

    // ------------------------------------------------------------------
    // 参数解析
    // ------------------------------------------------------------------

    private static Map<String, String> parseQuery(String query) {
        Map<String, String> map = new HashMap<>();
        if (query == null || query.isEmpty()) {
            return map;
        }
        for (String pair : query.split("&")) {
            if (pair.isEmpty()) {
                continue;
            }
            int eq = pair.indexOf('=');
            String rawKey = eq >= 0 ? pair.substring(0, eq) : pair;
            String rawValue = eq >= 0 ? pair.substring(eq + 1) : "";
            String key = percentDecode(rawKey).trim();
            if (key.isEmpty()) {
                continue;
            }
            // 未知参数一律忽略：服务端/生成器未来加字段不应该让老客户端解不开
            map.put(key, percentDecode(rawValue).trim());
        }
        return map;
    }

    private static VlessConfig.Security parseSecurity(String raw) throws VlessParseException {
        String v = trimToEmpty(raw).toLowerCase(Locale.ROOT);
        if (v.isEmpty() || "none".equals(v)) {
            return VlessConfig.Security.NONE;
        }
        if ("tls".equals(v)) {
            return VlessConfig.Security.TLS;
        }
        if ("reality".equals(v)) {
            return VlessConfig.Security.REALITY;
        }
        throw new VlessParseException("security",
                "不支持的加密方式 security=" + v + "（支持 reality / tls / none）");
    }

    private static VlessConfig.Network parseNetwork(String raw) throws VlessParseException {
        String v = trimToEmpty(raw).toLowerCase(Locale.ROOT);
        if (v.isEmpty() || "tcp".equals(v)) {
            return VlessConfig.Network.TCP;
        }
        if ("ws".equals(v) || "websocket".equals(v)) {
            return VlessConfig.Network.WS;
        }
        if ("grpc".equals(v)) {
            return VlessConfig.Network.GRPC;
        }
        throw new VlessParseException("type",
                "暂不支持的传输方式 type=" + v + "（当前支持 tcp / ws / grpc）");
    }

    private static int parsePort(String raw) throws VlessParseException {
        String v = trimToEmpty(raw);
        if (v.isEmpty()) {
            throw new VlessParseException("port", "端口为空");
        }
        int port;
        try {
            port = Integer.parseInt(v);
        } catch (NumberFormatException e) {
            throw new VlessParseException("port", "端口不是数字：" + v);
        }
        if (port < 1 || port > 65535) {
            throw new VlessParseException("port", "端口超出范围（1-65535）：" + port);
        }
        return port;
    }

    private static String normalizeUuid(String raw) throws VlessParseException {
        String v = trimToEmpty(raw);
        if (v.isEmpty()) {
            throw new VlessParseException("uuid", "uuid 为空");
        }
        if (HEX32.matcher(v).matches()) {
            // 无连字符的 32 位十六进制，补成标准 UUID 形态
            return v.substring(0, 8) + "-" + v.substring(8, 12) + "-" + v.substring(12, 16)
                    + "-" + v.substring(16, 20) + "-" + v.substring(20);
        }
        if (!UUID_PATTERN.matcher(v).matches()) {
            throw new VlessParseException("uuid", "uuid 格式不正确：" + v);
        }
        return v.toLowerCase(Locale.ROOT);
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    /**
     * 只处理 %XX 的百分号解码，且必须按 UTF-8 还原多字节字符。
     *
     * 两个刻意的选择：
     * 1. 不用 URLDecoder —— 它会把 '+' 变成空格，会破坏 base64 公钥里的 '+'；
     * 2. 逐字节收集后统一按 UTF-8 解码 —— 直接 append(char) 会让中文节点名变成乱码。
     */
    static String percentDecode(String s) {
        if (s == null) {
            return "";
        }
        if (s.indexOf('%') < 0) {
            return s;
        }
        ByteArrayOutputStream buf = new ByteArrayOutputStream(s.length());
        for (int i = 0; i < s.length(); ) {
            char c = s.charAt(i);
            if (c == '%' && i + 2 < s.length()) {
                int hi = hexDigit(s.charAt(i + 1));
                int lo = hexDigit(s.charAt(i + 2));
                if (hi >= 0 && lo >= 0) {
                    buf.write((hi << 4) + lo);
                    i += 3;
                    continue;
                }
            }
            int cp = s.codePointAt(i);
            byte[] bytes = new String(Character.toChars(cp)).getBytes(StandardCharsets.UTF_8);
            buf.write(bytes, 0, bytes.length);
            i += Character.charCount(cp);
        }
        return new String(buf.toByteArray(), StandardCharsets.UTF_8);
    }

    private static int hexDigit(char c) {
        if (c >= '0' && c <= '9') return c - '0';
        if (c >= 'a' && c <= 'f') return c - 'a' + 10;
        if (c >= 'A' && c <= 'F') return c - 'A' + 10;
        return -1;
    }

    private static boolean startsWithIgnoreCase(String s, String prefix) {
        return s.regionMatches(true, 0, prefix, 0, prefix.length());
    }

    private static String head(String s, int n) {
        return s.length() <= n ? s : s.substring(0, n) + "…";
    }

    private static String trimToEmpty(String s) {
        return s == null ? "" : s.trim();
    }

    private static String firstNonEmpty(String... values) {
        for (String v : values) {
            String t = trimToEmpty(v);
            if (!t.isEmpty()) {
                return t;
            }
        }
        return "";
    }

    private static boolean isTrue(String v) {
        String t = trimToEmpty(v).toLowerCase(Locale.ROOT);
        return "1".equals(t) || "true".equals(t) || "yes".equals(t);
    }
}
