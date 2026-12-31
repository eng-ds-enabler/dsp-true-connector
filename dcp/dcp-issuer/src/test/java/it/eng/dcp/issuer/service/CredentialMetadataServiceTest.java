package it.eng.dcp.issuer.service;

import it.eng.dcp.common.model.IssuerMetadata;
import it.eng.dcp.common.model.ProfileId;
import it.eng.dcp.issuer.config.IssuerProperties;
import it.eng.dcp.issuer.model.CredentialDefinition;
import it.eng.dcp.issuer.model.CredentialDefinitionStatus;
import it.eng.dcp.issuer.repository.CredentialDefinitionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link CredentialMetadataService}.
 */
@ExtendWith(MockitoExtension.class)
class CredentialMetadataServiceTest {

    private static final String PARTICIPANT_ID = "default";
    private static final String ISSUER_DID = "did:web:issuer.example.com";

    @Mock
    private IssuerProperties issuerProperties;

    @Mock
    private IssuerIdentity issuerIdentity;

    @Mock
    private CredentialDefinitionRepository credentialDefinitionRepository;

    private CredentialMetadataService metadataService;

    @BeforeEach
    void setUp() {
        when(issuerIdentity.participantContextId()).thenReturn(PARTICIPANT_ID);
        metadataService = new CredentialMetadataService(
                issuerProperties, issuerIdentity, credentialDefinitionRepository);
    }

    @Test
    @DisplayName("buildIssuerMetadata() queries only ACTIVE definitions and maps them to CredentialObjects")
    void buildIssuerMetadata_returnsOnlyActiveDefinitions() {
        when(issuerProperties.getConnectorDid()).thenReturn(ISSUER_DID);
        CredentialDefinition active = CredentialDefinition.Builder.newInstance()
                .id("urn:uuid:active-1")
                .participantContextId(PARTICIPANT_ID)
                .credentialType("MembershipCredential")
                .credentialSchema("https://example.com/schemas/membership.json")
                .offerReason("issuance")
                .bindingMethods(List.of("did:web", "did:key"))
                .profile(ProfileId.VC20_BSSL_JWT.getSpecAlias())
                .issuancePolicy(Map.of("id", "policy-1"))
                .status(CredentialDefinitionStatus.ACTIVE)
                .build();
        when(credentialDefinitionRepository.findByParticipantContextIdAndStatusOrderByCreatedAtDesc(
                PARTICIPANT_ID, CredentialDefinitionStatus.ACTIVE)).thenReturn(List.of(active));

        IssuerMetadata metadata = metadataService.buildIssuerMetadata();

        assertNotNull(metadata);
        assertEquals(ISSUER_DID, metadata.getIssuer());
        assertEquals(1, metadata.getCredentialsSupported().size());

        IssuerMetadata.CredentialObject object = metadata.getCredentialsSupported().get(0);
        assertEquals("urn:uuid:active-1", object.getId());
        assertEquals("CredentialObject", object.getType());
        assertEquals("MembershipCredential", object.getCredentialType());
        assertEquals("https://example.com/schemas/membership.json", object.getCredentialSchema());
        assertEquals("issuance", object.getOfferReason());
        assertEquals(List.of("did:web", "did:key"), object.getBindingMethods());
        assertEquals(ProfileId.VC20_BSSL_JWT.getSpecAlias(), object.getProfile());
        assertEquals(Map.of("id", "policy-1"), object.getIssuancePolicy());

        verify(credentialDefinitionRepository).findByParticipantContextIdAndStatusOrderByCreatedAtDesc(
                PARTICIPANT_ID, CredentialDefinitionStatus.ACTIVE);
    }

    @Test
    @DisplayName("buildIssuerMetadata() returns empty credentialsSupported when no active definitions exist")
    void buildIssuerMetadata_noActiveDefinitions_returnsEmptyList() {
        when(issuerProperties.getConnectorDid()).thenReturn(ISSUER_DID);
        when(credentialDefinitionRepository.findByParticipantContextIdAndStatusOrderByCreatedAtDesc(
                PARTICIPANT_ID, CredentialDefinitionStatus.ACTIVE)).thenReturn(List.of());

        IssuerMetadata metadata = metadataService.buildIssuerMetadata();

        assertNotNull(metadata);
        assertEquals(ISSUER_DID, metadata.getIssuer());
        assertTrue(metadata.getCredentialsSupported().isEmpty());
    }

    @Test
    @DisplayName("buildIssuerMetadata() uses fallback issuer DID when connectorDid is blank")
    void buildIssuerMetadata_blankConnectorDid_usesDefault() {
        when(issuerProperties.getConnectorDid()).thenReturn("  ");
        when(credentialDefinitionRepository.findByParticipantContextIdAndStatusOrderByCreatedAtDesc(
                PARTICIPANT_ID, CredentialDefinitionStatus.ACTIVE)).thenReturn(List.of());

        IssuerMetadata metadata = metadataService.buildIssuerMetadata();

        assertEquals("did:web:issuer-url", metadata.getIssuer());
    }
}
