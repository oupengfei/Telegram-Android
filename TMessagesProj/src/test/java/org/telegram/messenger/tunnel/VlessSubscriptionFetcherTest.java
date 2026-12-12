package org.telegram.messenger.tunnel;

import com.sun.net.httpserver.HttpServer;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * 用 JDK 自带的 HttpServer 起一个本地服务来测真实 HTTP 行为
 * （状态码、超大响应），比 mock 更能暴露问题。
 */
public class VlessSubscriptionFetcherTest {

    private HttpServer server;
    private String base;

    @Before
    public void setUp() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);

        // 正常返回 base64 订阅
        server.createContext("/ok", ex -> {
            byte[] body = ("dmxlc3M6Ly8xMTExMTExMS0yMjIyLTMzMzMtNDQ0NC01NTU1NTU1NTU1NTVAYS5leGFt"
                    + "cGxlOjQ0Mz9zZWN1cml0eT10bHMmc25pPWEuZXhhbXBsZSNB").getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, body.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(body);
            }
        });

        // 404
        server.createContext("/notfound", ex -> {
            ex.sendResponseHeaders(404, -1);
            ex.close();
        });

        // 空响应
        server.createContext("/empty", ex -> {
            ex.sendResponseHeaders(200, -1);
            ex.close();
        });

        // 超过 2 MB
        server.createContext("/huge", ex -> {
            byte[] chunk = new byte[64 * 1024];
            ex.sendResponseHeaders(200, 0); // chunked
            try (OutputStream os = ex.getResponseBody()) {
                for (int i = 0; i < 40; i++) { // 2.5 MB
                    os.write(chunk);
                }
            }
        });

        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @After
    public void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    public void fetchesBody() throws Exception {
        String body = VlessSubscriptionFetcher.fetch(base + "/ok");
        assertNotNull(body);
        assertEquals(1, VlessSubscriptionParser.parse(body).links.size());
    }

    @Test
    public void reportsHttpError() {
        try {
            VlessSubscriptionFetcher.fetch(base + "/notfound");
            fail("应当抛异常");
        } catch (VlessSubscriptionFetcher.FetchException e) {
            assertEquals(VlessSubscriptionFetcher.Kind.HTTP, e.kind);
            assertEquals(404, e.httpCode);
        }
    }

    @Test
    public void rejectsNonHttpScheme() {
        try {
            VlessSubscriptionFetcher.fetch("ftp://example.com/sub");
            fail("应当抛异常");
        } catch (VlessSubscriptionFetcher.FetchException e) {
            assertEquals(VlessSubscriptionFetcher.Kind.INVALID_URL, e.kind);
        }
    }

    @Test
    public void rejectsEmptyBody() {
        try {
            VlessSubscriptionFetcher.fetch(base + "/empty");
            fail("应当抛异常");
        } catch (VlessSubscriptionFetcher.FetchException e) {
            assertTrue(e.kind == VlessSubscriptionFetcher.Kind.EMPTY
                    || e.kind == VlessSubscriptionFetcher.Kind.NETWORK);
        }
    }

    @Test
    public void rejectsOversizedBody() {
        try {
            VlessSubscriptionFetcher.fetch(base + "/huge");
            fail("应当抛异常");
        } catch (VlessSubscriptionFetcher.FetchException e) {
            assertTrue("实际: " + e.kind, e.kind == VlessSubscriptionFetcher.Kind.TOO_LARGE
                    || e.kind == VlessSubscriptionFetcher.Kind.NETWORK);
        }
    }

    @Test
    public void reportsNetworkErrorForDeadPort() {
        try {
            VlessSubscriptionFetcher.fetch("http://127.0.0.1:1/sub");
            fail("应当抛异常");
        } catch (VlessSubscriptionFetcher.FetchException e) {
            assertEquals(VlessSubscriptionFetcher.Kind.NETWORK, e.kind);
        }
    }
}
