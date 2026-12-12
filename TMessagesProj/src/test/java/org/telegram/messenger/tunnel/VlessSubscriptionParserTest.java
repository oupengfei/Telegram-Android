package org.telegram.messenger.tunnel;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class VlessSubscriptionParserTest {

    private static final String VLESS_A = "vless://11111111-2222-3333-4444-555555555555@a.example:443"
            + "?security=tls&sni=a.example#A";
    private static final String VLESS_B = "vless://22222222-3333-4444-5555-666666666666@c.example:8443"
            + "?security=tls&sni=c.example&type=ws&path=%2Fws#C";

    /** 含 vless / ss / trojan 的订阅原文，base64 编码后就是真实机场的形态 */
    private static final String MIXED_PLAIN =
            VLESS_A + "\n"
            + "ss://YWVzOnB3ZA==@b.example:8388#B\n"
            + VLESS_B + "\n"
            + "trojan://pw@d.example:443#D";

    private static final String MIXED_B64 =
            "dmxlc3M6Ly8xMTExMTExMS0yMjIyLTMzMzMtNDQ0NC01NTU1NTU1NTU1NTVAYS5leGFtcGxlOjQ0"
            + "Mz9zZWN1cml0eT10bHMmc25pPWEuZXhhbXBsZSNBCnNzOi8vWVdWek9uQjNaQT09QGIuZXhhbXBs"
            + "ZTo4Mzg4I0IKdmxlc3M6Ly8yMjIyMjIyMi0zMzMzLTQ0NDQtNTU1NS02NjY2NjY2NjY2NjZAYy5l"
            + "eGFtcGxlOjg0NDM/c2VjdXJpdHk9dGxzJnNuaT1jLmV4YW1wbGUmdHlwZT13cyZwYXRoPSUyRndz"
            + "I0MKdHJvamFuOi8vcHdAZC5leGFtcGxlOjQ0MyNE";

    @Test
    public void parsesBase64Subscription() {
        VlessSubscriptionParser.Result r = VlessSubscriptionParser.parse(MIXED_B64);
        assertTrue(r.base64);
        assertEquals(2, r.links.size());
        assertEquals(VLESS_A, r.links.get(0));
        assertEquals(VLESS_B, r.links.get(1));
        assertEquals(2, r.ignored); // ss + trojan
    }

    @Test
    public void parsesPlainTextSubscription() {
        VlessSubscriptionParser.Result r = VlessSubscriptionParser.parse(MIXED_PLAIN);
        assertFalse(r.base64);
        assertEquals(2, r.links.size());
        assertEquals(2, r.ignored);
    }

    @Test
    public void dedupesRepeatedLinks() {
        VlessSubscriptionParser.Result r = VlessSubscriptionParser.parse(
                VLESS_A + "\n" + VLESS_A + "\n" + VLESS_B);
        assertEquals(2, r.links.size());
    }

    @Test
    public void ignoresJunkLines() {
        VlessSubscriptionParser.Result r = VlessSubscriptionParser.parse(
                "订阅说明：以下节点仅供测试\n\n" + VLESS_A + "\n\n# 注释\n");
        assertEquals(1, r.links.size());
        assertEquals(0, r.ignored);
    }

    @Test
    public void handlesCrlf() {
        String body = VLESS_A + "\r\n" + VLESS_B + "\r\n";
        assertEquals(2, VlessSubscriptionParser.parse(body).links.size());
    }

    @Test
    public void handlesEmptyAndNull() {
        assertEquals(0, VlessSubscriptionParser.parse(null).links.size());
        assertEquals(0, VlessSubscriptionParser.parse("").links.size());
        assertEquals(0, VlessSubscriptionParser.parse("   \n  ").links.size());
    }

    @Test
    public void nonBase64JunkYieldsNothing() {
        VlessSubscriptionParser.Result r = VlessSubscriptionParser.parse("这不是订阅内容，只是一段中文");
        assertEquals(0, r.links.size());
    }

    @Test
    public void subscriptionWithOnlyOtherProtocols() {
        VlessSubscriptionParser.Result r = VlessSubscriptionParser.parse(
                "ss://abc@x:1#1\ntrojan://p@y:2#2\nvmess://eyJhZGQiOiJ6In0=");
        assertEquals(0, r.links.size());
        assertEquals(3, r.ignored);
    }

    @Test
    public void resultLinksAreTrimmed() {
        List<String> links = VlessSubscriptionParser.parse("   " + VLESS_A + "   ").links;
        assertEquals(1, links.size());
        assertEquals(VLESS_A, links.get(0));
    }
}
