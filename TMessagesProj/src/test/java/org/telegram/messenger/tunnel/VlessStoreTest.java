package org.telegram.messenger.tunnel;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class VlessStoreTest {

    private static final String A = "vless://11111111-2222-3333-4444-555555555555@a.example:443"
            + "?security=tls&sni=a.example&type=tcp#节点A";
    private static final String B = "vless://22222222-3333-4444-5555-666666666666@b.example:8443"
            + "?security=reality&pbk=abcdefghijklmnopqrstuvwxyz0123456789ABCDEFG"
            + "&sni=www.microsoft.com&sid=a1b2c3d4&type=tcp#节点B";

    @Test
    public void parsesMultipleLines() {
        List<String> list = VlessStore.parse(A + "\n" + B);
        assertEquals(2, list.size());
        assertEquals(A, list.get(0));
        assertEquals(B, list.get(1));
    }

    @Test
    public void ignoresBlankLinesAndJunk() {
        String raw = "\n" + A + "\n\n  这是说明文字\n   \n" + B + "\n";
        List<String> list = VlessStore.parse(raw);
        assertEquals(2, list.size());
    }

    @Test
    public void trimsSurroundingSpaces() {
        List<String> list = VlessStore.parse("   " + A + "   ");
        assertEquals(1, list.size());
        assertEquals(A, list.get(0));
    }

    @Test
    public void handlesCrlf() {
        List<String> list = VlessStore.parse(A + "\r\n" + B + "\r\n");
        assertEquals(2, list.size());
        assertTrue(list.get(0).endsWith("节点A"));
    }

    @Test
    public void dedupesRepeatedLinks() {
        List<String> list = VlessStore.parse(A + "\n" + A + "\n" + B + "\n" + A);
        assertEquals(2, list.size());
    }

    @Test
    public void addKeepsOrderAndDedupes() {
        List<String> list = VlessStore.add(A, B + "\n" + A);
        assertEquals(2, list.size());
        assertEquals(A, list.get(0));
        assertEquals(B, list.get(1));
    }

    @Test
    public void addOnEmptyExisting() {
        List<String> list = VlessStore.add("", B);
        assertEquals(1, list.size());
    }

    @Test
    public void removeWorks() {
        List<String> list = VlessStore.remove(A + "\n" + B, A);
        assertEquals(1, list.size());
        assertEquals(B, list.get(0));
    }

    @Test
    public void removeMissingIsNoop() {
        List<String> list = VlessStore.remove(A, B);
        assertEquals(1, list.size());
    }

    @Test
    public void joinAndParseRoundTrip() {
        List<String> original = Arrays.asList(A, B);
        String stored = VlessStore.join(original);
        List<String> back = VlessStore.parse(stored);
        assertEquals(original, back);
    }

    @Test
    public void joinSkipsNulls() {
        assertEquals(A, VlessStore.join(Arrays.asList(null, A, "")));
    }

    @Test
    public void firstValidSkipsBrokenOnes() {
        String broken = "vless://not-a-uuid@x:443";
        assertEquals(A, VlessStore.firstValid(broken + "\n" + A));
    }

    @Test
    public void firstValidReturnsNullWhenAllBroken() {
        assertNull(VlessStore.firstValid("vless://not-a-uuid@x:443"));
    }
}
