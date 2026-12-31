package it.eng.dcp.issuer;

import it.eng.dcp.common.migration.ParticipantContextMigration;
import it.eng.dcp.common.service.sts.MongoJtiReplayCache;
import it.eng.dcp.issuer.service.CredentialDefinitionBootstrap;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Basic test to verify that the Spring Boot application context loads successfully.
 */
@SpringBootTest
@TestPropertySource(locations = "classpath:application.properties")
class IssuerApplicationTests {

    @MockitoBean
    private ParticipantContextMigration participantContextMigration;

    @MockitoBean
    private MongoJtiReplayCache jtiReplayCache;

    @MockitoBean
    private CredentialDefinitionBootstrap credentialDefinitionBootstrap;

    /**
     * Test that verifies the Spring application context loads without errors.
     */
    @Test
    void contextLoads() {
        // This test verifies that the Spring application context loads without errors
    }
}

