package org.telegram.messenger.tunnel;

import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class VlessAliasTest {

    private static final String A = "vless://11111111-2222-3333-4444-555555555555@a.example:443?security=tls#A";
    private static final String B = "vless://22222222-3333-4444-5555-666666666666@b.example:8443?security=tls#B";

    @Test
    public void parsesAliasLines() {
        Map<String, String> m = VlessStore.parseAliases(A + "\t香港节点\n" + B + "\t备用");
        assertEquals(2, m.size());
        assertEquals("香港节点", m.get(A));
        assertEquals("备用", m.get(B));
    }

    @Test
    public void roundTripsThroughJoin() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put(A, "香港节点");
        m.put(B, "日本 · 备用");
        Map<String, String> back = VlessStore.parseAliases(VlessStore.joinAliases(m));
        assertEquals(m, back);
    }

    @Test
    public void ignoresMalformedLines() {
        String raw = "没有制表符的一行\n\t名字没有链接\n" + A + "\t\n" + A + "\t有效";
        Map<String, String> m = VlessStore.parseAliases(raw);
        assertEquals(1, m.size());
        assertEquals("有效", m.get(A));
    }

    @Test
    public void handlesEmptyInput() {
        assertTrue(VlessStore.parseAliases(null).isEmpty());
        assertTrue(VlessStore.parseAliases("").isEmpty());
        assertEquals("", VlessStore.joinAliases(null));
        assertEquals("", VlessStore.joinAliases(new LinkedHashMap<>()));
    }

    @Test
    public void emptyNameIsDroppedOnJoin() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put(A, "");
        m.put(B, "有名字");
        String joined = VlessStore.joinAliases(m);
        assertTrue(joined.contains(B));
        assertTrue(!joined.contains(A));
    }

    @Test
    public void aliasDoesNotAffectLinkList() {
        // 别名与节点列表是两套数据，互不干扰
        java.util.List<String> links = VlessStore.parse(A + "\n" + B);
        Map<String, String> aliases = VlessStore.parseAliases(A + "\t改名了");
        assertEquals(2, links.size());
        assertNull(aliases.get(B));
    }
}
