package org.telegram.messenger.tunnel;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * 订阅地址抓取。刻意只做"取回原始文本"这一件事，
 * 解析交给 {@link VlessSubscriptionParser}，方便各自单测。
 *
 * 限制：15 秒超时、响应体上限 2 MB、只接受 2xx。
 * 不做自动重试 —— 订阅更新是手动行为，失败让用户再点一次更可控。
 */
public final class VlessSubscriptionFetcher {

    public static final int TIMEOUT_MS = 15000;
    public static final int MAX_BYTES = 2 * 1024 * 1024;

    private VlessSubscriptionFetcher() {
    }

    public enum Kind {
        /** 地址格式不对（不是 http/https） */
        INVALID_URL,
        /** 连接/读取失败、DNS、超时 */
        NETWORK,
        /** 服务端返回非 2xx */
        HTTP,
        /** 响应体超过上限 */
        TOO_LARGE,
        /** 响应体为空 */
        EMPTY
    }

    public static final class FetchException extends Exception {
        public final Kind kind;
        public final int httpCode;

        FetchException(Kind kind, int httpCode, String message) {
            super(message);
            this.kind = kind;
            this.httpCode = httpCode;
        }
    }

    /**
     * 抓取订阅内容。调用方负责放在后台线程执行。
     *
     * @return 响应体原文（未解码）
     */
    public static String fetch(String url) throws FetchException {
        if (url == null) {
            throw new FetchException(Kind.INVALID_URL, 0, "订阅地址为空");
        }
        String trimmed = url.trim();
        String lower = trimmed.toLowerCase(java.util.Locale.ROOT);
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            throw new FetchException(Kind.INVALID_URL, 0, "订阅地址必须以 http:// 或 https:// 开头");
        }

        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(trimmed).openConnection();
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "opfgram/1.0");
            conn.setRequestProperty("Accept", "*/*");

            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new FetchException(Kind.HTTP, code, "服务端返回 HTTP " + code);
            }

            InputStream in = conn.getInputStream();
            try {
                ByteArrayOutputStream buf = new ByteArrayOutputStream(16 * 1024);
                byte[] chunk = new byte[16 * 1024];
                int read;
                while ((read = in.read(chunk)) > 0) {
                    if (buf.size() + read > MAX_BYTES) {
                        throw new FetchException(Kind.TOO_LARGE, code,
                                "订阅内容超过 " + (MAX_BYTES / 1024 / 1024) + " MB");
                    }
                    buf.write(chunk, 0, read);
                }
                String body = new String(buf.toByteArray(), "UTF-8").trim();
                if (body.isEmpty()) {
                    throw new FetchException(Kind.EMPTY, code, "订阅内容为空");
                }
                return body;
            } finally {
                try {
                    in.close();
                } catch (IOException ignore) {
                }
            }
        } catch (FetchException e) {
            throw e;
        } catch (IOException e) {
            throw new FetchException(Kind.NETWORK, 0, "网络错误：" + e.getMessage());
        } catch (Throwable t) {
            throw new FetchException(Kind.NETWORK, 0, "请求失败：" + t.getMessage());
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }
}
