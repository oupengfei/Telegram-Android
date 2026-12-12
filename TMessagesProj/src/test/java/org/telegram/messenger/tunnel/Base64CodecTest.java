package org.telegram.messenger.tunnel;

import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public class Base64CodecTest {

    @Test
    public void decodesStandard() {
        assertEquals("hello", Base64Codec.decodeToString("aGVsbG8="));
    }

    @Test
    public void decodesUrlSafeAlphabet() {
        // /+A= 与 _-A= 是同一组字节的两种字母表写法
        byte[] std = Base64Codec.decode("/+A=");
        byte[] url = Base64Codec.decode("_-A=");
        assertNotNull(std);
        assertNotNull(url);
        assertArrayEquals(std, url);
        assertArrayEquals(new byte[]{(byte) 0xFF, (byte) 0xE0}, std);
    }

    @Test
    public void decodesWithoutPadding() {
        assertEquals("hello", Base64Codec.decodeToString("aGVsbG8"));
    }

    @Test
    public void ignoresWhitespaceAndNewlines() {
        String wrapped = "dmxlc3M6Ly8xMTExMTExMS0yMjIyLTMzMzMtNDQ0\n"
                + "NC01NTU1NTU1NTU1NTVAYS5leGFtcGxlOjQ0Mz9z\n"
                + "ZWN1cml0eT10bHMmc25pPWEuZXhhbXBsZSNBCnNz\n"
                + "Oi8vWVdWek9uQjNaQT09QGIuZXhhbXBsZTo4Mzg4\n"
                + "I0IKdmxlc3M6Ly8yMjIyMjIyMi0zMzMzLTQ0NDQt\n"
                + "NTU1NS02NjY2NjY2NjY2NjZAYy5leGFtcGxlOjg0\n"
                + "NDM/c2VjdXJpdHk9dGxzJnNuaT1jLmV4YW1wbGUm\n"
                + "dHlwZT13cyZwYXRoPSUyRndzI0MKdHJvamFuOi8v\n"
                + "cHdAZC5leGFtcGxlOjQ0MyNE";
        String decoded = Base64Codec.decodeToString(wrapped);
        assertNotNull(decoded);
        assertEquals(2, VlessSubscriptionParser.parse(decoded).links.size());
    }

    @Test
    public void rejectsIllegalCharacters() {
        assertNull(Base64Codec.decode("aGV*sbG8="));
        assertNull(Base64Codec.decode("这不是base64"));
    }

    @Test
    public void handlesEmpty() {
        assertEquals(0, Base64Codec.decode("").length);
        assertNull(Base64Codec.decode(null));
    }

    @Test
    public void rejectsSingleDanglingChar() {
        // 长度 %4 == 1 属于非法 base64
        assertNull(Base64Codec.decode("aGVsbG8xy"));
    }
}
