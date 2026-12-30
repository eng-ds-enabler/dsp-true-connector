package it.eng.dcp.common.client;

import com.sun.net.httpserver.HttpServer;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.Dns;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DcpOutboundTargetGuardTest {

    @ParameterizedTest(name = "{0}")
    @MethodSource("prohibitedAddresses")
    @DisplayName("Rejects internal or non-routable DNS answers")
    void rejectsProhibitedAddresses(String addressName, byte[] addressBytes) throws Exception {
        InetAddress address = InetAddress.getByAddress(addressBytes);
        DcpOutboundTargetGuard guard = guardFor(hostname -> List.of(address), Set.of());

        assertThrows(UnknownHostException.class, () -> guard.lookup("peer.example"));
    }

    @Test
    @DisplayName("Rejects a host when any DNS answer is internal")
    void rejectsMixedPublicAndPrivateDnsAnswers() throws Exception {
        InetAddress publicAddress = InetAddress.getByAddress(new byte[] {8, 8, 8, 8});
        InetAddress privateAddress = InetAddress.getByAddress(new byte[] {10, 0, 0, 1});
        DcpOutboundTargetGuard guard = guardFor(
                hostname -> List.of(publicAddress, privateAddress), Set.of());

        assertThrows(UnknownHostException.class, () -> guard.lookup("peer.example"));
    }

    @Test
    @DisplayName("Allows an explicitly configured internal hostname")
    void allowsExplicitInternalHost() throws Exception {
        InetAddress privateAddress = InetAddress.getByAddress(new byte[] {10, 0, 0, 1});
        DcpOutboundTargetGuard guard = guardFor(hostname -> List.of(privateAddress), Set.of("INTERNAL.example."));

        assertEquals(List.of(privateAddress), guard.lookup("internal.example"));
    }

    @Test
    @DisplayName("Checks IP-literal destinations before connecting")
    void checksIpLiteralDestinationsBeforeConnecting() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        AtomicInteger lookups = new AtomicInteger();
        InetAddress loopback = InetAddress.getByAddress(new byte[] {127, 0, 0, 1});
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requests.incrementAndGet();
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
        });
        server.start();

        try {
            DcpOutboundTargetGuard guard = guardFor(hostname -> {
                lookups.incrementAndGet();
                return List.of(loopback);
            }, Set.of());
            OkHttpClient client = new OkHttpClient.Builder()
                    .dns(guard)
                    .addInterceptor(guard)
                    .addNetworkInterceptor(guard)
                    .build();
            Request request = new Request.Builder()
                    .url("http://127.0.0.1:" + server.getAddress().getPort() + "/")
                    .build();

            assertThrows(IOException.class, () -> {
                try (Response response = client.newCall(request).execute()) {
                    response.body().bytes();
                }
            });
            assertEquals(0, lookups.get());
            assertEquals(0, requests.get());
        } finally {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("Revalidates redirect destinations before sending the redirected request")
    void rejectsRedirectToInternalTarget() throws Exception {
        AtomicInteger targetRequests = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/start", exchange -> {
            exchange.getResponseHeaders().add("Location",
                    "http://private-redirect.example:" + server.getAddress().getPort() + "/target");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        server.createContext("/target", exchange -> {
            targetRequests.incrementAndGet();
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
        });
        server.start();

        try {
            Dns dns = hostname -> "localhost".equals(hostname)
                    ? Dns.SYSTEM.lookup(hostname)
                    : List.of(InetAddress.getByAddress(new byte[] {10, 0, 0, 1}));
            DcpOutboundTargetGuard guard = guardFor(dns, Set.of("localhost"));
            OkHttpClient client = new OkHttpClient.Builder()
                    .dns(guard)
                    .addNetworkInterceptor(guard)
                    .build();
            Request request = new Request.Builder()
                    .url("http://localhost:" + server.getAddress().getPort() + "/start")
                    .build();

            assertThrows(IOException.class, () -> {
                try (Response ignored = client.newCall(request).execute()) {
                    throw new AssertionError("Internal redirect should not return a response");
                }
            });
            assertEquals(0, targetRequests.get());
        } finally {
            server.stop(0);
        }
    }

    private static Stream<Arguments> prohibitedAddresses() {
        return Stream.of(
                Arguments.of("IPv4 loopback", new byte[] {127, 0, 0, 1}),
                Arguments.of("IPv4 private", new byte[] {10, 0, 0, 1}),
                Arguments.of("IPv4 link-local", new byte[] {(byte) 169, (byte) 254, 1, 1}),
                Arguments.of("IPv4 any-local", new byte[] {0, 0, 0, 0}),
                Arguments.of("IPv4 multicast", new byte[] {(byte) 224, 0, 0, 1}),
                Arguments.of("IPv6 loopback", new byte[] {
                        0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1}),
                Arguments.of("IPv6 unique-local", new byte[] {
                        (byte) 0xfc, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1}),
                Arguments.of("IPv4-mapped IPv6 loopback", new byte[] {
                        0, 0, 0, 0, 0, 0, 0, 0, 0, 0, (byte) 0xff, (byte) 0xff, 127, 0, 0, 1}),
                Arguments.of("IPv6 link-local", new byte[] {
                        (byte) 0xfe, (byte) 0x80, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1}));
    }

    private static DcpOutboundTargetGuard guardFor(Dns dns, Set<String> allowedInternalHosts) {
        return new DcpOutboundTargetGuard(true, false, allowedInternalHosts, dns);
    }
}
