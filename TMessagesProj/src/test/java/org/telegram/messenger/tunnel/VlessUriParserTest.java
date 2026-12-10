package org.telegram.messenger.tunnel;

import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * 解析层回归测试。
 *
 * 这些样例覆盖了真实世界里会遇到的链接形态（Reality / TLS+WS / gRPC+IPv6 /
 * 明文 / 32 位无连字符 uuid / 百分号编码备注），以及 9 类坏链接。
 */
public class VlessUriParserTest {

    private static final String PBK = "abcdefghijklmnopqrstuvwxyz0123456789ABCDEFG"; // 43 字符，贴近真实形态

    private static final String REALITY =
            "vless://11111111-2222-3333-4444-555555555555@example.com:443"
                    + "?encryption=none&flow=xtls-rprx-vision&security=reality"
                    + "&sni=www.microsoft.com&fp=chrome&pbk=" + PBK + "&sid=a1b2c3d4&type=tcp"
                    + "#%E6%88%91%E7%9A%84%E8%8A%82%E7%82%B9"; // "我的节点"

    // ------------------------------------------------------------------
    // 正常链接
    // ------------------------------------------------------------------

    @Test
    public void parsesReality() throws Exception {
        VlessConfig c = VlessUriParser.parse(REALITY);
        assertEquals("11111111-2222-3333-4444-555555555555", c.getUuid());
        assertEquals("example.com", c.getServer());
        assertEquals(443, c.getPort());
        assertEquals("xtls-rprx-vision", c.getFlow());
        assertEquals(VlessConfig.Security.REALITY, c.getSecurity());
        assertEquals(VlessConfig.Network.TCP, c.getNetwork());
        assertEquals("www.microsoft.com", c.getSni());
        assertEquals("chrome", c.getFingerprint());
        assertEquals(PBK, c.getPublicKey());
        assertEquals("a1b2c3d4", c.getShortId());
        assertEquals("我的节点", c.getName()); // 百分号编码应被解码
    }

    @Test
    public void parsesTlsWebSocket() throws Exception {
        VlessConfig c = VlessUriParser.parse(
                "vless://22222222-3333-4444-5555-666666666666@1.2.3.4:8443"
                        + "?encryption=none&security=tls&sni=ws.example.com&type=ws"
                        + "&path=%2Fws&host=ws.example.com&fp=chrome#ws-node");
        assertEquals(VlessConfig.Security.TLS, c.getSecurity());
        assertEquals(VlessConfig.Network.WS, c.getNetwork());
        assertEquals("/ws", c.getWsPath());          // %2Fws 解码
        assertEquals("ws.example.com", c.getWsHost());
        assertEquals(8443, c.getPort());
    }

    @Test
    public void parsesGrpcOverIpv6() throws Exception {
        VlessConfig c = VlessUriParser.parse(
                "vless://33333333-4444-5555-6666-777777777777@[2001:db8::1]:443"
                        + "?encryption=none&security=tls&sni=g.example.com&type=grpc"
                        + "&serviceName=mysvc#grpc");
        assertEquals("2001:db8::1", c.getServer());   // 方括号要去掉
        assertEquals(VlessConfig.Network.GRPC, c.getNetwork());
        assertEquals("mysvc", c.getGrpcServiceName());
    }

    @Test
    public void parsesPlainTcp() throws Exception {
        VlessConfig c = VlessUriParser.parse(
                "vless://44444444-5555-6666-7777-888888888888@5.6.7.8:80?encryption=none#plain");
        assertEquals(VlessConfig.Security.NONE, c.getSecurity());
        assertEquals(VlessConfig.Network.TCP, c.getNetwork());
        assertEquals("", c.getFlow());
        assertEquals("plain", c.getName());
    }

    @Test
    public void normalizesUuidWithoutDashes() throws Exception {
        VlessConfig c = VlessUriParser.parse(
                "vless://11111111222233334444555555555555@h.example:443?security=tls&type=tcp#x");
        assertEquals("11111111-2222-3333-4444-555555555555", c.getUuid());
    }

    @Test
    public void ignoresUnknownParams() throws Exception {
        VlessConfig c = VlessUriParser.parse(
                "vless://11111111-2222-3333-4444-555555555555@h.example:443"
                        + "?security=tls&type=tcp&futureParam=whatever&spx=%2F#n");
        assertEquals("h.example", c.getServer());
        assertEquals("/", c.getSpiderX());
    }

    @Test
    public void defaultsTlsSniToServer() throws Exception {
        VlessConfig c = VlessUriParser.parse(
                "vless://11111111-2222-3333-4444-555555555555@h.example:443?security=tls#n");
        assertEquals("h.example", c.getSni());
        assertEquals("chrome", c.getFingerprint()); // 默认补 chrome 指纹
    }

    @Test
    public void describeDoesNotLeakSecrets() throws Exception {
        VlessConfig c = VlessUriParser.parse(REALITY);
        String d = c.describe();
        assertTrue(d.contains("example.com:443"));
        assertFalse(d.contains(c.getUuid()));
        assertFalse(d.contains(PBK));
    }

    // ------------------------------------------------------------------
    // 坏链接：每条都必须给出<具体字段>的提示
    // ------------------------------------------------------------------

    @Test
    public void rejectsEmpty() {
        assertFieldError(null, "链接为空");
        assertFieldError("   ", "链接为空");
    }

    @Test
    public void rejectsWrongScheme() {
        assertFieldError("ss://abc@h:443", "不是 vless 链接");
    }

    @Test
    public void rejectsMissingUuid() {
        assertFieldError("vless://h.example:443?security=tls", "缺少 uuid");
    }

    @Test
    public void rejectsMissingPort() {
        assertFieldError("vless://11111111-2222-3333-4444-555555555555@h.example", "缺少端口");
    }

    @Test
    public void rejectsBadPort() {
        assertFieldError("vless://11111111-2222-3333-4444-555555555555@h.example:70000", "端口超出范围");
        assertFieldError("vless://11111111-2222-3333-4444-555555555555@h.example:abc", "端口不是数字");
    }

    @Test
    public void rejectsBadUuid() {
        assertFieldError("vless://not-a-uuid@h.example:443?security=tls", "uuid 格式不正确");
    }

    @Test
    public void rejectsRealityWithoutPbk() {
        assertFieldError(
                "vless://11111111-2222-3333-4444-555555555555@h.example:443"
                        + "?security=reality&sni=x.com&sid=a1&type=tcp",
                "缺少 pbk");
    }

    @Test
    public void rejectsRealityWithoutSni() {
        assertFieldError(
                "vless://11111111-2222-3333-4444-555555555555@h.example:443"
                        + "?security=reality&pbk=" + PBK + "&type=tcp",
                "缺少 sni");
    }

    @Test
    public void rejectsRealityOverWebSocket() {
        // Reality 只跑在 TCP 上，这个组合必须拦住而不是生成一份连不上的配置
        assertFieldError(
                "vless://11111111-2222-3333-4444-555555555555@h.example:443"
                        + "?security=reality&pbk=" + PBK + "&sni=x.com&type=ws",
                "Reality 只支持 tcp");
    }

    @Test
    public void rejectsUnsupportedTransport() {
        assertFieldError(
                "vless://11111111-2222-3333-4444-555555555555@h.example:443?type=xhttp",
                "暂不支持的传输方式");
    }

    @Test
    public void rejectsUnbracketedIpv6() {
        assertFieldError("vless://11111111-2222-3333-4444-555555555555@2001:db8::1:443", "方括号");
    }

    // ------------------------------------------------------------------

    private static void assertFieldError(String raw, String expectedFragment) {
        try {
            VlessUriParser.parse(raw);
            fail("应当抛异常：" + raw);
        } catch (VlessParseException e) {
            assertTrue("错误信息应包含「" + expectedFragment + "」，实际是「" + e.getMessage() + "」",
                    e.getMessage().contains(expectedFragment));
        }
    }

    // ------------------------------------------------------------------

    @Test
    public void buildsRealityKernelConfig() throws Exception {
        VlessConfig c = VlessUriParser.parse(REALITY);
        String json = KernelConfigBuilder.build(c, 1080);
        JSONObject root = new JSONObject(json); // 结构必须合法

        JSONObject inbound = root.getJSONArray("inbounds").getJSONObject(0);
        assertEquals("127.0.0.1", inbound.getString("listen"));
        assertEquals(1080, inbound.getInt("port"));
        assertEquals("socks", inbound.getString("protocol"));
        assertFalse(inbound.getJSONObject("settings").getBoolean("udp")); // TCP-only

        JSONObject outbound = root.getJSONArray("outbounds").getJSONObject(0);
        assertEquals("vless", outbound.getString("protocol"));
        JSONObject vnext = outbound.getJSONObject("settings").getJSONArray("vnext").getJSONObject(0);
        assertEquals("example.com", vnext.getString("address"));
        assertEquals(443, vnext.getInt("port"));
        JSONObject user = vnext.getJSONArray("users").getJSONObject(0);
        assertEquals("11111111-2222-3333-4444-555555555555", user.getString("id"));
        assertEquals("none", user.getString("encryption"));
        assertEquals("xtls-rprx-vision", user.getString("flow"));

        JSONObject ss = outbound.getJSONObject("streamSettings");
        assertEquals("tcp", ss.getString("network"));
        assertEquals("reality", ss.getString("security"));
        JSONObject reality = ss.getJSONObject("realitySettings");
        assertEquals("www.microsoft.com", reality.getString("serverName"));
        assertEquals(PBK, reality.getString("publicKey"));
        assertEquals("a1b2c3d4", reality.getString("shortId"));
        assertEquals("chrome", reality.getString("fingerprint"));
    }

    @Test
    public void buildsWebSocketKernelConfig() throws Exception {
        VlessConfig c = VlessUriParser.parse(
                "vless://22222222-3333-4444-5555-666666666666@1.2.3.4:8443"
                        + "?security=tls&sni=ws.example.com&type=ws&path=%2Fws&host=ws.example.com#ws");
        JSONObject ss = new JSONObject(KernelConfigBuilder.build(c, 1081))
                .getJSONArray("outbounds").getJSONObject(0)
                .getJSONObject("streamSettings");
        assertEquals("ws", ss.getString("network"));
        assertEquals("/ws", ss.getJSONObject("wsSettings").getString("path"));
        assertEquals("ws.example.com",
                ss.getJSONObject("wsSettings").getJSONObject("headers").getString("Host"));
        assertEquals("tls", ss.getString("security"));
        assertEquals("ws.example.com", ss.getJSONObject("tlsSettings").getString("serverName"));
    }

    @Test
    public void buildsGrpcKernelConfig() throws Exception {
        VlessConfig c = VlessUriParser.parse(
                "vless://33333333-4444-5555-6666-777777777777@h.example:443"
                        + "?security=tls&sni=g.example.com&type=grpc&serviceName=mysvc#g");
        JSONObject ss = new JSONObject(KernelConfigBuilder.build(c, 1082))
                .getJSONArray("outbounds").getJSONObject(0)
                .getJSONObject("streamSettings");
        assertEquals("grpc", ss.getString("network"));
        assertEquals("mysvc", ss.getJSONObject("grpcSettings").getString("serviceName"));
    }

    @Test
    public void plainConfigHasNoSecurityBlocks() throws Exception {
        VlessConfig c = VlessUriParser.parse(
                "vless://44444444-5555-6666-7777-888888888888@5.6.7.8:80#plain");
        JSONObject outbound = new JSONObject(KernelConfigBuilder.build(c, 1083))
                .getJSONArray("outbounds").getJSONObject(0);
        JSONObject ss = outbound.getJSONObject("streamSettings");
        assertEquals("none", ss.getString("security"));
        assertNull(ss.optJSONObject("realitySettings"));
        assertNull(ss.optJSONObject("tlsSettings"));
        JSONObject user = outbound.getJSONObject("settings")
                .getJSONArray("vnext").getJSONObject(0)
                .getJSONArray("users").getJSONObject(0);
        assertFalse(user.has("flow")); // 没有 flow 就不该写这个字段
    }

    @Test
    public void templateRoundTripsToValidJson() throws Exception {
        VlessConfig c = VlessUriParser.parse(REALITY);
        String tpl = KernelConfigBuilder.buildTemplate(c);
        assertTrue(tpl.contains("\"" + KernelConfigBuilder.PORT_PLACEHOLDER + "\""));

        String ready = tpl.replace("\"" + KernelConfigBuilder.PORT_PLACEHOLDER + "\"", "52341");
        JSONObject inbound = new JSONObject(ready).getJSONArray("inbounds").getJSONObject(0);
        assertEquals(52341, inbound.getInt("port"));
    }

    @Test
    public void rejectsBadLocalPort() throws Exception {
        VlessConfig c = VlessUriParser.parse(REALITY);
        try {
            KernelConfigBuilder.build(c, 0);
            fail("端口 0 应当被拒绝");
        } catch (VlessParseException e) {
            assertTrue(e.getMessage().contains("本地端口"));
        }
    }

    @Test
    public void serverAddressCanBeReplacedByIp() throws Exception {
        // 域名先走 DoH 拿 IP，再交给内核 —— sni 不应受影响
        VlessConfig c = VlessUriParser.parse(REALITY).withServerAddress("93.184.216.34");
        String json = KernelConfigBuilder.build(c, 1084);
        JSONObject vnext = new JSONObject(json).getJSONArray("outbounds").getJSONObject(0)
                .getJSONObject("settings").getJSONArray("vnext").getJSONObject(0);
        assertEquals("93.184.216.34", vnext.getString("address"));
        String sn = new JSONObject(json).getJSONArray("outbounds").getJSONObject(0)
                .getJSONObject("streamSettings").getJSONObject("realitySettings").getString("serverName");
        assertEquals("www.microsoft.com", sn);
    }
}
