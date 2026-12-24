package it.eng.dcp.common.config;

import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import com.sun.net.httpserver.HttpServer;
import okhttp3.ConnectionSpec;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.GeneralName;
import org.bouncycastle.asn1.x509.GeneralNames;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.ssl.NoSuchSslBundleException;
import org.springframework.boot.ssl.SslBundles;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import java.io.IOException;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Tests certificate-chain and hostname validation for the DCP OkHttp client.
 */
class SimpleRestOkHttpClientConfigurationTest {

    private static final char[] PASSWORD = "changeit".toCharArray();

    private HttpsServer server;
    private HttpServer httpServer;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
        if (httpServer != null) {
            httpServer.stop(0);
        }
    }

    @Test
    @DisplayName("Rejects an untrusted HTTPS certificate when server TLS is disabled")
    void rejectsUntrustedCertificateWhenServerTlsIsDisabled() throws Exception {
        KeyStore serverKeyStore = selfSignedKeyStore("127.0.0.1");
        startServer(serverKeyStore);
        OkHttpClient client = clientTrusting(selfSignedKeyStore("trusted.example.com"));

        assertThrows(IOException.class, () -> get(client, "127.0.0.1"));
    }

    @Test
    @DisplayName("HTTP permission does not disable HTTPS certificate validation")
    void rejectsUntrustedCertificateWhenInsecureHttpIsAllowed() throws Exception {
        KeyStore serverKeyStore = selfSignedKeyStore("127.0.0.1");
        startServer(serverKeyStore);
        OkHttpClient client = clientTrusting(selfSignedKeyStore("trusted.example.com"), true);

        assertThrows(IOException.class, () -> get(client, "127.0.0.1"));
    }

    @Test
    @DisplayName("Rejects an HTTPS certificate whose subject does not match the request host")
    void rejectsHostnameMismatch() throws Exception {
        KeyStore serverKeyStore = selfSignedKeyStore("localhost");
        startServer(serverKeyStore);
        OkHttpClient client = clientTrusting(serverKeyStore);

        assertThrows(IOException.class, () -> get(client, "127.0.0.1"));
    }

    @Test
    @DisplayName("Accepts an HTTPS certificate trusted by the connector bundle for the request host")
    void acceptsTrustedCertificateForMatchingHost() throws Exception {
        KeyStore serverKeyStore = selfSignedKeyStore("127.0.0.1");
        startServer(serverKeyStore);
        OkHttpClient client = clientTrusting(serverKeyStore);

        assertEquals(200, get(client, "127.0.0.1"));
    }

    @Test
    @DisplayName("Rejects a loopback DCP target before sending an HTTP request")
    void rejectsLoopbackTargetBeforeSendingRequest() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        httpServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        httpServer.createContext("/", exchange -> {
            requests.incrementAndGet();
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
        });
        httpServer.start();
        OkHttpClient client = clientTrusting(selfSignedKeyStore("127.0.0.1"), true, Set.of());
        Request request = new Request.Builder()
                .url("http://127.0.0.1:" + httpServer.getAddress().getPort() + "/")
                .build();

        assertThrows(IOException.class, () -> {
            try (Response response = client.newCall(request).execute()) {
                response.body().bytes();
            }
        });
        assertEquals(0, requests.get());
    }

    @Test
    @DisplayName("Applies configured outbound connection and read timeouts")
    void appliesConfiguredHttpTimeouts() throws Exception {
        DcpProperties dcpProperties = new DcpProperties();
        dcpProperties.getHttp().setConnectTimeoutSeconds(2);
        dcpProperties.getHttp().setReadTimeoutSeconds(3);
        OkHttpClient client = clientTrusting(selfSignedKeyStore("127.0.0.1"), dcpProperties);

        assertEquals(2_000, client.connectTimeoutMillis());
        assertEquals(3_000, client.readTimeoutMillis());
    }

    @Test
    @DisplayName("Fails when an outbound response exceeds the configured read timeout")
    void timesOutSlowResponse() throws Exception {
        httpServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        httpServer.createContext("/", exchange -> {
            exchange.sendResponseHeaders(200, 1);
            try {
                Thread.sleep(1_500);
                exchange.getResponseBody().write(1);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (IOException e) {
                exchange.close();
            }
            exchange.close();
        });
        httpServer.start();
        DcpProperties dcpProperties = new DcpProperties();
        dcpProperties.setAllowInsecureHttp(true);
        dcpProperties.getHttp().setReadTimeoutSeconds(1);
        dcpProperties.getHttp().setAllowedInternalHosts(Set.of("127.0.0.1"));
        OkHttpClient client = clientTrusting(selfSignedKeyStore("127.0.0.1"), dcpProperties);
        Request request = new Request.Builder()
                .url("http://127.0.0.1:" + httpServer.getAddress().getPort() + "/")
                .build();

        assertThrows(IOException.class, () -> {
            try (Response response = client.newCall(request).execute()) {
                response.body().bytes();
            }
        });
    }

    @Test
    @DisplayName("Restricts development mode to HTTP when the connector SSL bundle is missing")
    void restrictsToHttpWhenNoConnectorSslBundleExists() throws Exception {
        SslBundles sslBundles = mock(SslBundles.class);
        NoSuchSslBundleException missingBundle = mock(NoSuchSslBundleException.class);
        when(sslBundles.getBundle("connector")).thenThrow(missingBundle);
        DcpProperties dcpProperties = new DcpProperties();
        dcpProperties.setAllowInsecureHttp(true);

        OkHttpClient client = new SimpleRestOkHttpClientConfiguration(false, dcpProperties, sslBundles)
                .dcpOkHttpClient();

        assertEquals(List.of(ConnectionSpec.CLEARTEXT), client.connectionSpecs());
    }

    @Test
    @DisplayName("Keeps cleartext disabled when server TLS is enabled")
    void keepsCleartextDisabledWhenServerTlsIsEnabled() throws Exception {
        SslBundles sslBundles = mock(SslBundles.class, RETURNS_DEEP_STUBS);
        when(sslBundles.getBundle("connector").getManagers().getTrustManagers())
                .thenReturn(trustManagersFor(selfSignedKeyStore("127.0.0.1")));
        DcpProperties dcpProperties = new DcpProperties();
        dcpProperties.setAllowInsecureHttp(true);

        OkHttpClient client = new SimpleRestOkHttpClientConfiguration(true, dcpProperties, sslBundles)
                .dcpOkHttpClient();

        assertEquals(List.of(ConnectionSpec.MODERN_TLS), client.connectionSpecs());
    }

    @Test
    @DisplayName("Fails closed when HTTPS is required but the connector SSL bundle is missing")
    void failsClosedWhenSecureDcpHasNoConnectorSslBundle() throws Exception {
        SslBundles sslBundles = mock(SslBundles.class);
        NoSuchSslBundleException missingBundle = mock(NoSuchSslBundleException.class);
        when(sslBundles.getBundle("connector")).thenThrow(missingBundle);
        SimpleRestOkHttpClientConfiguration configuration =
                new SimpleRestOkHttpClientConfiguration(true, new DcpProperties(), sslBundles);

        assertSame(missingBundle, assertThrows(NoSuchSslBundleException.class, configuration::dcpOkHttpClient));
    }

    private OkHttpClient clientTrusting(KeyStore trustStore) throws Exception {
        DcpProperties dcpProperties = new DcpProperties();
        dcpProperties.getHttp().setAllowedInternalHosts(Set.of("127.0.0.1"));
        return clientTrusting(trustStore, dcpProperties);
    }

    private OkHttpClient clientTrusting(KeyStore trustStore, boolean allowInsecureHttp) throws Exception {
        return clientTrusting(trustStore, allowInsecureHttp, Set.of("127.0.0.1"));
    }

    private OkHttpClient clientTrusting(KeyStore trustStore, boolean allowInsecureHttp,
            Set<String> allowedInternalHosts) throws Exception {
        SslBundles sslBundles = mock(SslBundles.class, RETURNS_DEEP_STUBS);
        when(sslBundles.getBundle("connector").getManagers().getTrustManagers())
                .thenReturn(trustManagersFor(trustStore));
        DcpProperties dcpProperties = new DcpProperties();
        dcpProperties.setAllowInsecureHttp(allowInsecureHttp);
        dcpProperties.getHttp().setAllowedInternalHosts(allowedInternalHosts);
        return new SimpleRestOkHttpClientConfiguration(false, dcpProperties, sslBundles).dcpOkHttpClient();
    }

    private OkHttpClient clientTrusting(KeyStore trustStore, DcpProperties dcpProperties) throws Exception {
        SslBundles sslBundles = mock(SslBundles.class, RETURNS_DEEP_STUBS);
        when(sslBundles.getBundle("connector").getManagers().getTrustManagers())
                .thenReturn(trustManagersFor(trustStore));
        return new SimpleRestOkHttpClientConfiguration(false, dcpProperties, sslBundles).dcpOkHttpClient();
    }

    private void startServer(KeyStore keyStore) throws Exception {
        KeyManagerFactory keyManagerFactory = KeyManagerFactory.getInstance(
                KeyManagerFactory.getDefaultAlgorithm());
        keyManagerFactory.init(keyStore, PASSWORD);
        SSLContext sslContext = SSLContext.getInstance("TLS");
        sslContext.init(keyManagerFactory.getKeyManagers(), null, null);

        server = HttpsServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setHttpsConfigurator(new HttpsConfigurator(sslContext));
        server.createContext("/", exchange -> {
            byte[] body = "{}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
    }

    private int get(OkHttpClient client, String host) throws IOException {
        Request request = new Request.Builder()
                .url("https://" + host + ":" + server.getAddress().getPort() + "/")
                .build();
        try (Response response = client.newCall(request).execute()) {
            return response.code();
        }
    }

    private static TrustManager[] trustManagersFor(KeyStore keyStore) throws Exception {
        KeyStore trustStore = KeyStore.getInstance("PKCS12");
        trustStore.load(null, null);
        trustStore.setCertificateEntry("trusted", keyStore.getCertificate("server"));
        TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        factory.init(trustStore);
        return factory.getTrustManagers();
    }

    private static KeyStore selfSignedKeyStore(String subjectAlternativeName) throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair keyPair = generator.generateKeyPair();
        X500Name subject = new X500Name("CN=" + subjectAlternativeName);
        Instant now = Instant.now();
        GeneralName subjectAlternative = subjectAlternativeName.matches("[0-9.]+")
                ? new GeneralName(GeneralName.iPAddress, subjectAlternativeName)
                : new GeneralName(GeneralName.dNSName, subjectAlternativeName);
        JcaX509v3CertificateBuilder builder = new JcaX509v3CertificateBuilder(
                subject, BigInteger.valueOf(now.toEpochMilli()), Date.from(now.minus(1, ChronoUnit.DAYS)),
                Date.from(now.plus(1, ChronoUnit.DAYS)), subject, keyPair.getPublic());
        builder.addExtension(Extension.subjectAlternativeName, false, new GeneralNames(subjectAlternative));
        X509Certificate certificate = new JcaX509CertificateConverter()
                .getCertificate(builder.build(new JcaContentSignerBuilder("SHA256withRSA").build(keyPair.getPrivate())));

        KeyStore keyStore = KeyStore.getInstance("PKCS12");
        keyStore.load(null, null);
        keyStore.setKeyEntry("server", keyPair.getPrivate(), PASSWORD, new X509Certificate[] {certificate});
        return keyStore;
    }
}
