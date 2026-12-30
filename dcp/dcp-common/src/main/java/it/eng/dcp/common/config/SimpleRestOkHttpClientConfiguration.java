package it.eng.dcp.common.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import it.eng.dcp.common.client.DcpOutboundTargetGuard;
import it.eng.dcp.common.client.SimpleOkHttpRestClient;
import lombok.extern.slf4j.Slf4j;
import okhttp3.ConnectionSpec;
import okhttp3.Dns;
import okhttp3.OkHttpClient;
import okhttp3.internal.tls.OkHostnameVerifier;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ssl.NoSuchSslBundleException;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import java.security.KeyManagementException;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Configures the outbound HTTP client used by DCP modules.
 */
@Configuration
@Slf4j
public class SimpleRestOkHttpClientConfiguration {

    private final boolean sslEnabled;
    private final boolean allowInsecureHttp;
    private final SslBundles sslBundles;
    private final DcpOutboundTargetGuard targetGuard;
    private final DcpProperties.Http httpProperties;

    /**
     * Creates the DCP HTTP client configuration.
     *
     * @param sslEnabled whether TLS is enabled on the local server
     * @param dcpProperties the DCP configuration properties
     * @param sslBundles the configured SSL bundles
     */
    public SimpleRestOkHttpClientConfiguration(
            @Value("${server.ssl.enabled:false}") boolean sslEnabled,
            DcpProperties dcpProperties,
            SslBundles sslBundles) {
        this.sslEnabled = sslEnabled;
        this.allowInsecureHttp = dcpProperties.isAllowInsecureHttp();
        this.sslBundles = sslBundles;
        this.httpProperties = dcpProperties.getHttp();
        this.targetGuard = new DcpOutboundTargetGuard(
                this.allowInsecureHttp, sslEnabled, dcpProperties.getHttp().getAllowedInternalHosts(), Dns.SYSTEM);
    }

    /**
     * Creates the DCP client using the connector truststore for every HTTPS request.
     *
     * @return Configured OkHttpClient for DCP operations
     * @throws NoSuchSslBundleException If SSL bundle is not found
     * @throws KeyManagementException If there's an error managing keys
     * @throws NoSuchAlgorithmException If the algorithm is not available
     */
    @Bean(name = "dcpOkHttpClient")
    public OkHttpClient dcpOkHttpClient()
            throws NoSuchSslBundleException, KeyManagementException, NoSuchAlgorithmException {
        try {
            return createSecureClient();
        } catch (NoSuchSslBundleException e) {
            if (!allowInsecureHttp || sslEnabled) {
                throw e;
            }
            log.warn("Connector SSL bundle is unavailable; DCP client is restricted to HTTP because "
                    + "dcp.allow-insecure-http=true and server.ssl.enabled=false");
            return createHttpOnlyClient();
        }
    }

    /**
     * Creates SimpleOkHttpRestClient bean for DID resolution and HTTP operations.
     * This is a minimal wrapper around OkHttpClient without dependencies on tools module.
     * Uses the DCP-specific OkHttpClient instance.
     *
     * @param dcpOkHttpClient the DCP-specific OkHttpClient to wrap
     * @param objectMapper The ObjectMapper for JSON serialization/deserialization
     * @return SimpleOkHttpRestClient for DID resolution and HTTP operations
     */
    @Bean
    public SimpleOkHttpRestClient simpleOkHttpRestClient(
            @Qualifier("dcpOkHttpClient") OkHttpClient dcpOkHttpClient,
            ObjectMapper objectMapper) {
        log.info("Creating SimpleOkHttpRestClient with DCP OkHttpClient for DID resolution and HTTP operations");
        return new SimpleOkHttpRestClient(dcpOkHttpClient, objectMapper);
    }

    /**
     * Creates a DCP client that validates HTTPS with the connector SSL bundle.
     *
     * @return Secure OkHttpClient
     * @throws NoSuchAlgorithmException If the algorithm is not available
     * @throws KeyManagementException If there's an error managing keys
     * @throws NoSuchSslBundleException if the connector SSL bundle is missing
     */
    private OkHttpClient createSecureClient()
            throws NoSuchAlgorithmException, KeyManagementException, NoSuchSslBundleException {
        TrustManager[] trustManagers = sslBundles.getBundle("connector").getManagers().getTrustManagers();
        X509TrustManager x509TrustManager = findX509TrustManager(trustManagers);

        SSLContext sslContext = SSLContext.getInstance("TLS");
        sslContext.init(null, trustManagers, new SecureRandom());

        List<ConnectionSpec> connectionSpecs = allowInsecureHttp && !sslEnabled
                ? List.of(ConnectionSpec.MODERN_TLS, ConnectionSpec.CLEARTEXT)
                : List.of(ConnectionSpec.MODERN_TLS);

        log.info("Creating DCP OkHttpClient with connector truststore validation and hostname verification");
        return new OkHttpClient.Builder()
                .connectionSpecs(connectionSpecs)
                .connectTimeout(httpProperties.getConnectTimeoutSeconds(), TimeUnit.SECONDS)
                .writeTimeout(60, TimeUnit.SECONDS)
                .readTimeout(httpProperties.getReadTimeoutSeconds(), TimeUnit.SECONDS)
                .sslSocketFactory(sslContext.getSocketFactory(), x509TrustManager)
                .hostnameVerifier(OkHostnameVerifier.INSTANCE)
                .dns(targetGuard)
                .addInterceptor(targetGuard)
                .addNetworkInterceptor(targetGuard)
                .build();
    }

    /**
     * Creates an HTTP-only client when development HTTP is allowed but no SSL bundle is configured.
     *
     * @return an OkHttpClient that cannot make HTTPS connections
     */
    private OkHttpClient createHttpOnlyClient() {
        return new OkHttpClient.Builder()
                .connectionSpecs(List.of(ConnectionSpec.CLEARTEXT))
                .connectTimeout(httpProperties.getConnectTimeoutSeconds(), TimeUnit.SECONDS)
                .writeTimeout(60, TimeUnit.SECONDS)
                .readTimeout(httpProperties.getReadTimeoutSeconds(), TimeUnit.SECONDS)
                .dns(targetGuard)
                .addInterceptor(targetGuard)
                .addNetworkInterceptor(targetGuard)
                .build();
    }

    private X509TrustManager findX509TrustManager(TrustManager[] trustManagers) {
        for (TrustManager trustManager : trustManagers) {
            if (trustManager instanceof X509TrustManager x509TrustManager) {
                return x509TrustManager;
            }
        }
        throw new IllegalStateException("Connector SSL bundle has no X.509 trust manager");
    }
}

