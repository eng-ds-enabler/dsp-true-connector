package it.eng.dcp.common.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DcpPropertiesHttpTest {

    @Test
    @DisplayName("Binds outbound HTTP limits and exact internal hostnames")
    void bindsHttpProperties() {
        MapConfigurationPropertySource source = new MapConfigurationPropertySource(Map.of(
                "dcp.http.connect-timeout-seconds", "7",
                "dcp.http.read-timeout-seconds", "13",
                "dcp.http.max-did-document-bytes", "4096",
                "dcp.http.allowed-internal-hosts", "issuer,holderverifier"));

        DcpProperties properties = new Binder(source)
                .bind("dcp", Bindable.of(DcpProperties.class))
                .get();

        assertEquals(7, properties.getHttp().getConnectTimeoutSeconds());
        assertEquals(13, properties.getHttp().getReadTimeoutSeconds());
        assertEquals(4096, properties.getHttp().getMaxDidDocumentBytes());
        assertEquals(Set.of("issuer", "holderverifier"), properties.getHttp().getAllowedInternalHosts());
    }

    @Test
    @DisplayName("Binds the maximum Self-Issued ID Token lifetime")
    void bindsTokenValidationProperties() {
        MapConfigurationPropertySource source = new MapConfigurationPropertySource(Map.of(
                "dcp.token.max-lifetime-seconds", "900"));

        DcpProperties properties = new Binder(source)
                .bind("dcp", Bindable.of(DcpProperties.class))
                .get();

        assertEquals(900, properties.getToken().getMaxLifetimeSeconds());
    }

    @Test
    @DisplayName("Self-Issued ID Token lifetime defaults to ten minutes")
    void tokenLifetimeHasFiniteDefault() {
        assertEquals(600, new DcpProperties().getToken().getMaxLifetimeSeconds());
    }

    @Test
    @DisplayName("Defaults to bounded outbound HTTP timeouts and a one MiB DID response limit")
    void httpPropertiesHaveFiniteDefaults() {
        DcpProperties.Http properties = new DcpProperties.Http();

        assertEquals(10, properties.getConnectTimeoutSeconds());
        assertEquals(30, properties.getReadTimeoutSeconds());
        assertEquals(1024 * 1024, properties.getMaxDidDocumentBytes());
        assertEquals(Set.of(), properties.getAllowedInternalHosts());
    }
}
