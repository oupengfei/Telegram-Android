package org.telegram.messenger.tunnel;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.List;

/**
 * {@link VlessConfig} -> 隧道内核 JSON（Xray 风格，libv2ray 直接吃）。
 *
 * 只生成"本地 SOCKS5 入站 + VLESS 出站"这两段，不做复杂路由 ——
 * 我们的目标是让 Telegram 的一个 SOCKS5 连接出去，不需要分流规则。
 *
 * 注意：本地入站刻意关掉 UDP。Telegram 的 SOCKS5 也只走 TCP，
 * 开着 UDP 只会让通话类流量走到一个不可用的路径上。
 */
public final class KernelConfigBuilder {

    /** 本地入站端口占位符，保存配置时用它，启动时替换成真实端口。 */
    public static final String PORT_PLACEHOLDER = "{{PORT}}";

    private KernelConfigBuilder() {
    }

    /**
     * 生成可用的内核配置。
     *
     * @param config    已解析的 vless 配置
     * @param localPort 本地 SOCKS5 端口（1-65535）
     */
    public static String build(VlessConfig config, int localPort) throws VlessParseException {
        if (localPort < 1 || localPort > 65535) {
            throw new VlessParseException("localPort", "本地端口不合法：" + localPort);
        }
        try {
            return toJson(config, localPort).toString(2);
        } catch (JSONException e) {
            throw new VlessParseException("json", "生成内核配置失败：" + e.getMessage());
        }
    }

    /**
     * 生成带 {@link #PORT_PLACEHOLDER} 的模板，用于持久化。
     *
     * 模板里端口是<b>带引号的字符串</b> {@code "{{PORT}}"}，启动时替换成数字即可：
     * <pre>
     *   template.replace("\"" + PORT_PLACEHOLDER + "\"", String.valueOf(port))
     * </pre>
     * 这样避免用魔法数字占位，替换结果一定是合法 JSON。
     */
    public static String buildTemplate(VlessConfig config) throws VlessParseException {
        try {
            return toJson(config, PORT_PLACEHOLDER).toString(2);
        } catch (JSONException e) {
            throw new VlessParseException("json", "生成内核配置模板失败：" + e.getMessage());
        }
    }

    private static JSONObject toJson(VlessConfig c, Object localPort) throws JSONException {
        JSONObject root = new JSONObject();
        root.put("log", new JSONObject().put("loglevel", "warning"));

        JSONObject inbound = new JSONObject()
                .put("listen", "127.0.0.1")
                .put("port", localPort)
                .put("protocol", "socks")
                .put("settings", new JSONObject()
                        .put("auth", "noauth")
                        .put("udp", false))
                .put("sniffing", new JSONObject()
                        .put("enabled", true)
                        .put("destOverride", new JSONArray().put("http").put("tls"))
                        .put("routeOnly", true));

        JSONObject user = new JSONObject()
                .put("id", c.getUuid())
                .put("encryption", "none");
        if (!c.getFlow().isEmpty()) {
            user.put("flow", c.getFlow());
        }

        JSONObject vnext = new JSONObject()
                .put("address", c.getServer())
                .put("port", c.getPort())
                .put("users", new JSONArray().put(user));

        JSONObject outbound = new JSONObject()
                .put("protocol", "vless")
                .put("tag", "proxy")
                .put("settings", new JSONObject().put("vnext", new JSONArray().put(vnext)))
                .put("streamSettings", streamSettings(c));

        root.put("inbounds", new JSONArray().put(inbound));
        root.put("outbounds", new JSONArray().put(outbound));
        return root;
    }

    private static JSONObject streamSettings(VlessConfig c) throws JSONException {
        JSONObject ss = new JSONObject();

        // ---- 传输层 ----
        switch (c.getNetwork()) {
            case WS: {
                ss.put("network", "ws");
                JSONObject ws = new JSONObject()
                        .put("path", c.getWsPath().isEmpty() ? "/" : c.getWsPath());
                if (!c.getWsHost().isEmpty()) {
                    ws.put("headers", new JSONObject().put("Host", c.getWsHost()));
                }
                ss.put("wsSettings", ws);
                break;
            }
            case GRPC: {
                ss.put("network", "grpc");
                JSONObject grpc = new JSONObject();
                if (!c.getGrpcServiceName().isEmpty()) {
                    grpc.put("serviceName", c.getGrpcServiceName());
                }
                ss.put("grpcSettings", grpc);
                break;
            }
            case TCP:
            default:
                ss.put("network", "tcp");
                break;
        }

        // ---- 安全层 ----
        switch (c.getSecurity()) {
            case REALITY: {
                ss.put("security", "reality");
                JSONObject reality = new JSONObject()
                        .put("serverName", c.getSni())
                        .put("fingerprint", c.getFingerprint())
                        .put("publicKey", c.getPublicKey());
                if (!c.getShortId().isEmpty()) {
                    reality.put("shortId", c.getShortId());
                }
                if (!c.getSpiderX().isEmpty()) {
                    reality.put("spiderX", c.getSpiderX());
                }
                ss.put("realitySettings", reality);
                break;
            }
            case TLS: {
                ss.put("security", "tls");
                JSONObject tls = new JSONObject()
                        .put("serverName", c.getSni().isEmpty() ? c.getServer() : c.getSni())
                        .put("allowInsecure", c.isAllowInsecure());
                if (!c.getFingerprint().isEmpty()) {
                    tls.put("fingerprint", c.getFingerprint());
                }
                List<String> alpn = c.getAlpn();
                if (!alpn.isEmpty()) {
                    JSONArray arr = new JSONArray();
                    for (String a : alpn) {
                        arr.put(a);
                    }
                    tls.put("alpn", arr);
                }
                ss.put("tlsSettings", tls);
                break;
            }
            case NONE:
            default:
                ss.put("security", "none");
                break;
        }
        return ss;
    }
}
