package it.eng.dcp.issuer.rest.api;

import it.eng.dcp.common.model.KeyMetadata;
import it.eng.dcp.common.participant.ParticipantContext;
import it.eng.dcp.common.participant.ParticipantState;
import it.eng.dcp.common.participant.SigningKeyReference;
import it.eng.dcp.common.repository.KeyMetadataRepository;
import it.eng.dcp.issuer.rest.api.IssuerKeyRotationAPIController.SigningKeyResponse;
import it.eng.dcp.issuer.service.IssuerIdentity;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link IssuerKeyRotationAPIController}.
 */
@ExtendWith(MockitoExtension.class)
class IssuerKeyRotationAPIControllerTest {

    @Mock
    private IssuerIdentity issuerIdentity;

    @Mock
    private KeyMetadataRepository keyMetadataRepository;

    @InjectMocks
    private IssuerKeyRotationAPIController controller;

    @Test
    @DisplayName("listKeys initializes active signing key metadata before querying repository")
    void listKeys_initializesActiveSigningKeyBeforeQueryingMetadata() {
        ParticipantContext participant = new ParticipantContext(
                "default",
                "did:web:localhost%3A8084:issuer",
                new SigningKeyReference("/tmp/issuer.p12", "issuer"),
                List.of(),
                Map.of(),
                null,
                ParticipantState.ENABLED);
        Instant createdAt = Instant.parse("2026-12-30T10:00:00Z");
        KeyMetadata activeKey = KeyMetadata.Builder.newInstance()
                .id("key-1")
                .participantContextId("default")
                .alias("issuer")
                .active(true)
                .archived(false)
                .createdAt(createdAt)
                .build();

        when(issuerIdentity.participant()).thenReturn(participant);
        when(keyMetadataRepository.findByParticipantContextIdOrderByCreatedAtDesc("default"))
                .thenReturn(List.of(activeKey));

        ResponseEntity<List<SigningKeyResponse>> response = controller.listKeys();

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals(1, response.getBody().size());
        SigningKeyResponse dto = response.getBody().getFirst();
        assertEquals("key-1", dto.id());
        assertEquals("issuer", dto.alias());
        assertTrue(dto.active());
        assertEquals(createdAt, dto.createdAt());

        InOrder order = inOrder(issuerIdentity, keyMetadataRepository);
        order.verify(issuerIdentity).signingKey();
        order.verify(keyMetadataRepository).findByParticipantContextIdOrderByCreatedAtDesc("default");
    }
}
