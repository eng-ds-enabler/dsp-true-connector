package it.eng.connector.rest.api;

import it.eng.tools.auth.AuthenticationModeResolver;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Always-on REST controller exposing runtime DCP capability discovery for the admin UI.
 */
@RestController
@RequestMapping("/api/v1/dcp")
public class DcpCapabilitiesController {

    private static final String DCP_HOLDER_ENABLED = "dcp.holder.enabled";
    private static final String DCP_ISSUER_LOCATION = "dcp.issuer.location";

    private final Environment environment;

    /**
     * Creates a new {@link DcpCapabilitiesController}.
     *
     * @param environment Spring environment providing runtime DCP configuration
     */
    public DcpCapabilitiesController(Environment environment) {
        this.environment = environment;
    }

    /**
     * Returns whether DCP and the embedded DCP Holder management surface are enabled at runtime.
     *
     * @return the current DCP capabilities payload
     */
    @GetMapping(path = "/status", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<DcpCapabilitiesResponse> getDcpStatus() {
        boolean dcpEnabled = AuthenticationModeResolver.isDcpEnabled(environment);
        boolean holderEnabled = environment.getProperty(DCP_HOLDER_ENABLED, Boolean.class, Boolean.FALSE);
        boolean active = dcpEnabled && holderEnabled;

        String rawIssuer = active ? environment.getProperty(DCP_ISSUER_LOCATION) : null;
        String defaultIssuerDid = rawIssuer != null && !rawIssuer.isBlank() ? rawIssuer : null;

        return ResponseEntity.ok(new DcpCapabilitiesResponse(dcpEnabled, holderEnabled, defaultIssuerDid, active));
    }

    /**
     * Response payload describing runtime DCP capabilities of the connector.
     *
     * @param dcpEnabled         whether {@code application.auth.dcp.enabled} is active
     * @param holderEnabled      whether {@code dcp.holder.enabled} is active
     * @param defaultIssuerDid   configured default issuer DID when DCP holder is active, or {@code null}
     * @param tenantScopedAccess whether tenant-scoped DCP holder management endpoints are available
     */
    public record DcpCapabilitiesResponse(
            boolean dcpEnabled,
            boolean holderEnabled,
            String defaultIssuerDid,
            boolean tenantScopedAccess) {
    }
}
