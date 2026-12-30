package it.eng.dcp.common.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.sun.net.httpserver.HttpServer;
import it.eng.dcp.common.exception.DcpResponseTooLargeException;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SimpleOkHttpRestClientTest {

    @Test
    @DisplayName("Status requests do not follow redirects")
    void shouldNotFollowRedirects() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicInteger redirectedRequests = new AtomicInteger();
        server.createContext("/redirect", exchange -> {
            exchange.getResponseHeaders().add("Location", "/target");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        server.createContext("/target", exchange -> {
            redirectedRequests.incrementAndGet();
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.start();
        try {
            SimpleOkHttpRestClient client = new SimpleOkHttpRestClient(new OkHttpClient());
            Request request = new Request.Builder()
                    .url("http://127.0.0.1:" + server.getAddress().getPort() + "/redirect")
                    .build();
            try (Response response = client.executeCallWithoutRedirects(request)) {
                assertEquals(302, response.code());
            }
            assertEquals(0, redirectedRequests.get());
        } finally {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("Deserializes a response whose size is exactly at the configured maximum")
    void shouldAcceptResponseAtMaximumSize() throws Exception {
        String body = "{\"ok\":true}";
        HttpServer server = serverReturning(body);
        try {
            SimpleOkHttpRestClient client = new SimpleOkHttpRestClient(new OkHttpClient());
            JsonNode result = client.executeAndDeserialize(
                    url(server), "GET", null, null, JsonNode.class,
                    body.getBytes(StandardCharsets.UTF_8).length);

            assertTrue(result.path("ok").asBoolean());
        } finally {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("Rejects a response larger than the configured maximum")
    void shouldRejectResponseAboveMaximumSize() throws Exception {
        String body = "{\"tooLarge\":true}";
        HttpServer server = serverReturning(body);
        try {
            SimpleOkHttpRestClient client = new SimpleOkHttpRestClient(new OkHttpClient());

            assertThrows(DcpResponseTooLargeException.class,
                    () -> client.executeAndDeserialize(url(server), "GET", null, null, JsonNode.class, 2));
        } finally {
            server.stop(0);
        }
    }

    private static HttpServer serverReturning(String responseBody) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            byte[] body = responseBody.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        return server;
    }

    private static String url(HttpServer server) {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/";
    }
}
