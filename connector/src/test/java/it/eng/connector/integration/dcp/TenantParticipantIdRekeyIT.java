package it.eng.connector.integration.dcp;

import it.eng.connector.dcp.TenantParticipantIdRekeyer;
import it.eng.connector.integration.BaseIntegrationTest;
import it.eng.dcp.common.config.DidDocumentConfig;
import it.eng.tools.model.Tenant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import static it.eng.connector.dcp.TenantParticipantContextProvider.tenantDid;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies that {@link TenantParticipantIdRekeyer} realigns an outdated tenant participant ID
 * with its DID on startup, and that re-running the step is a no-op (idempotent).
 */
@TestPropertySource(properties = {"dcp.participant.resolver=path", "server.port=18480"})
class TenantParticipantIdRekeyIT extends BaseIntegrationTest {

    private static final String REKEY_TENANT = "participant-id-rekey-it";

    @Autowired
    private DidDocumentConfig didDocumentConfig;
    @Autowired
    private TenantParticipantIdRekeyer tenantParticipantIdRekeyer;

    @AfterEach
    void cleanUp() {
        tenantRepository.deleteById(REKEY_TENANT);
    }

    @Test
    @DisplayName("realigns an outdated participant ID to the tenant DID and is idempotent on re-run")
    void rekeysOutdatedParticipantIdAndIsIdempotentOnRerun() {
        String expectedDid = tenantDid(didDocumentConfig, REKEY_TENANT);
        tenantRepository.save(Tenant.Builder.newInstance()
                .id(REKEY_TENANT)
                .name(REKEY_TENANT)
                .participantId("urn:connector:" + REKEY_TENANT)
                .bucketName("dsp-" + REKEY_TENANT)
                .enabled(true)
                .build());

        tenantParticipantIdRekeyer.rekeyMismatches();

        assertEquals(expectedDid, tenantRepository.findById(REKEY_TENANT).orElseThrow().getParticipantId());

        tenantParticipantIdRekeyer.rekeyMismatches();

        assertEquals(expectedDid, tenantRepository.findById(REKEY_TENANT).orElseThrow().getParticipantId());
    }
}
