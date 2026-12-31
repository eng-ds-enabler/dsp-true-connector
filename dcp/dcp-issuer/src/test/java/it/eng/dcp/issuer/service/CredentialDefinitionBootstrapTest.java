package it.eng.dcp.issuer.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import it.eng.dcp.issuer.model.CredentialDefinition;
import it.eng.dcp.issuer.model.CredentialDefinitionStatus;
import it.eng.dcp.issuer.repository.CredentialDefinitionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link CredentialDefinitionBootstrap}.
 */
@ExtendWith(MockitoExtension.class)
class CredentialDefinitionBootstrapTest {

    private static final String PARTICIPANT_ID = "default";
    private static final String SEED_LOCATION = "classpath:initial-credential-definitions.json";

    @Mock
    private CredentialDefinitionRepository repository;

    @Mock
    private IssuerIdentity issuerIdentity;

    @Mock
    private ResourceLoader resourceLoader;

    private ObjectMapper objectMapper;
    private CredentialDefinitionBootstrap bootstrap;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        when(issuerIdentity.participantContextId()).thenReturn(PARTICIPANT_ID);
        bootstrap = new CredentialDefinitionBootstrap(
                repository, issuerIdentity, resourceLoader, objectMapper, SEED_LOCATION);
    }

    @Test
    @DisplayName("seedIfEmpty() loads shipped JSON definitions as ACTIVE when MongoDB collection is empty")
    void seedIfEmpty_emptyDb_seedsShippedDefinitions() {
        when(repository.countByParticipantContextId(PARTICIPANT_ID)).thenReturn(0L);
        when(resourceLoader.getResource(SEED_LOCATION))
                .thenReturn(new ClassPathResource("initial-credential-definitions.json"));
        when(repository.save(any(CredentialDefinition.class))).thenAnswer(inv -> inv.getArgument(0));

        int seeded = bootstrap.seedIfEmpty();

        assertEquals(3, seeded);
        ArgumentCaptor<CredentialDefinition> captor = ArgumentCaptor.forClass(CredentialDefinition.class);
        verify(repository, times(3)).save(captor.capture());

        List<CredentialDefinition> saved = captor.getAllValues();
        CredentialDefinition membership = saved.get(0);
        assertEquals("urn:uuid:550e8400-e29b-41d4-a716-446655440000", membership.getId());
        assertEquals(PARTICIPANT_ID, membership.getParticipantContextId());
        assertEquals("MembershipCredential", membership.getCredentialType());
        assertEquals(CredentialDefinitionStatus.ACTIVE, membership.getStatus());
        assertNotNull(membership.getActivatedAt());
        assertEquals("EXTERNAL", membership.getDefaultClaims().get("membership"));
        assertTrue(membership.getClaimRules().stream()
                .anyMatch(r -> "membership".equals(r.name())
                        && r.allowedValues().equals(List.of("INTERNAL", "EXTERNAL", "OWNER"))));
    }

    @Test
    @DisplayName("seedIfEmpty() does not insert or overwrite when definitions already exist")
    void seedIfEmpty_nonEmptyDb_skipsSeeding() {
        when(repository.countByParticipantContextId(PARTICIPANT_ID)).thenReturn(2L);

        int seeded = bootstrap.seedIfEmpty();

        assertEquals(0, seeded);
        verify(repository, never()).save(any());
        verifyNoInteractions(resourceLoader);
    }

    @Test
    @DisplayName("seedIfEmpty() skips cleanly when the seed file does not exist")
    void seedIfEmpty_missingSeedFile_skipsCleanly() {
        when(repository.countByParticipantContextId(PARTICIPANT_ID)).thenReturn(0L);
        Resource missing = mock(Resource.class);
        when(missing.exists()).thenReturn(false);
        when(resourceLoader.getResource(SEED_LOCATION)).thenReturn(missing);

        int seeded = bootstrap.seedIfEmpty();

        assertEquals(0, seeded);
        verify(repository, never()).save(any());
    }

    @Test
    @DisplayName("seedIfEmpty() rejects duplicate credential definition IDs in the seed file")
    void seedIfEmpty_duplicateIds_throws() {
        String duplicateJson = """
                [
                  {
                    "id": "urn:uuid:dup-1",
                    "credentialType": "MembershipCredential",
                    "credentialSchema": "https://example.org/a.json",
                    "offerReason": "issuance",
                    "profile": "vc20-bssl/jwt"
                  },
                  {
                    "id": "urn:uuid:dup-1",
                    "credentialType": "OrganizationCredential",
                    "credentialSchema": "https://example.org/b.json",
                    "offerReason": "issuance",
                    "profile": "vc20-bssl/jwt"
                  }
                ]
                """;
        when(repository.countByParticipantContextId(PARTICIPANT_ID)).thenReturn(0L);
        when(resourceLoader.getResource(SEED_LOCATION))
                .thenReturn(new ByteArrayResource(duplicateJson.getBytes(StandardCharsets.UTF_8)));

        assertThrows(IllegalStateException.class, () -> bootstrap.seedIfEmpty());
        verify(repository, never()).save(any());
    }
}
