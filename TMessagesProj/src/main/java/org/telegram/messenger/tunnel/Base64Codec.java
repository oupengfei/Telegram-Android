package org.telegram.messenger.tunnel;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;

/**
 * 容错的 Base64 解码。
 *
 * 为什么自己写而不直接用现成的：
 * <ul>
 *   <li>{@code java.util.Base64} 需要 API 26，本项目 minSdk 是 23；</li>
 *   <li>{@code android.util.Base64} 无法在纯 JDK 下跑单测，而订阅解析最容易出错的地方恰恰是编码容错。</li>
 * </ul>
 *
 * 订阅链接的实际内容五花八门，这里统一容忍：
 * 标准/URL-safe 字母表混用、缺失 padding、夹带空格与换行、末尾多余的 '='。
 */
public final class Base64Codec {

    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final int[] LOOKUP = new int['z' + 1];

    static {
        for (int i = 0; i < LOOKUP.length; i++) {
            LOOKUP[i] = -1;
        }
        String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
        for (int i = 0; i < alphabet.length(); i++) {
            LOOKUP[alphabet.charAt(i)] = i;
        }
        LOOKUP['+'] = 62;
        LOOKUP['-'] = 62; // URL-safe 变体
        LOOKUP['/'] = 63;
        LOOKUP['_'] = 63; // URL-safe 变体
    }

    private Base64Codec() {
    }

    /** 解码失败返回 null（调用方决定是否回退成明文处理）。 */
    public static byte[] decode(String input) {
        if (input == null) {
            return null;
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(input.length() * 3 / 4 + 4);
        int buffer = 0;
        int bits = 0;
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c == ' ' || c == '\n' || c == '\r' || c == '\t' || c == '\f') {
                continue;
            }
            if (c == '=') {
                // padding 之后的内容一律忽略
                break;
            }
            int v = c < LOOKUP.length ? LOOKUP[c] : -1;
            if (v < 0) {
                return null;
            }
            buffer = (buffer << 6) | v;
            bits += 6;
            if (bits >= 8) {
                bits -= 8;
                out.write((buffer >> bits) & 0xFF);
            }
        }
        // 剩余 1 个字符（6bit）无法构成完整字节，属于非法输入
        if (bits >= 6) {
            return null;
        }
        return out.toByteArray();
    }

    /** 解码并按 UTF-8 转字符串，失败返回 null。 */
    public static String decodeToString(String input) {
        byte[] bytes = decode(input);
        return bytes == null ? null : new String(bytes, UTF8);
    }
}
