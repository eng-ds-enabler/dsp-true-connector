package it.eng.dcp.model;

import it.eng.dcp.common.model.CredentialStatus;
import it.eng.dcp.holder.model.CredentialStatusRecord;
import jakarta.validation.ValidationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CredentialStatusRecordTest {

    @Test
    @DisplayName("A status record without a participant context is rejected")
    void missingParticipantContextIsRejected() {
        assertThrows(ValidationException.class, () -> CredentialStatusRecord.Builder.newInstance()
                .requestId("request-1")
                .build());
    }

    @Test
    @DisplayName("A status record without a requestId is rejected")
    void missingRequestIdIsRejected() {
        assertThrows(ValidationException.class, () -> CredentialStatusRecord.Builder.newInstance()
                .participantContextId("tenant-a")
                .build());
        assertThrows(ValidationException.class, () -> CredentialStatusRecord.Builder.newInstance()
                .participantContextId("tenant-a")
                .requestId("   ")
                .build());
    }

    @Test
    @DisplayName("Builder populates all extended issuance tracking fields")
    void builderSetsExtendedFields() {
        Instant createdAt = Instant.now().minusSeconds(60);

        CredentialStatusRecord record = CredentialStatusRecord.Builder.newInstance()
                .id("rec-1")
                .participantContextId("tenant-a")
                .requestId("req-1")
                .issuerPid("issuer-pid-1")
                .holderPid("holder-pid-1")
                .issuerDid("did:web:issuer.example.org")
                .credentialIds(List.of("cred-obj-1", "cred-obj-2"))
                .credentialTypes(List.of("MembershipCredential"))
                .statusUrl("https://issuer.example.org/requests/req-1")
                .statusDescription("Awaiting issuer approval")
                .status(CredentialStatus.PENDING)
                .savedCount(0)
                .createdAt(createdAt)
                .build();

        assertEquals("rec-1", record.getId());
        assertEquals("tenant-a", record.getParticipantContextId());
        assertEquals("req-1", record.getRequestId());
        assertEquals("issuer-pid-1", record.getIssuerPid());
        assertEquals("holder-pid-1", record.getHolderPid());
        assertEquals("did:web:issuer.example.org", record.getIssuerDid());
        assertEquals(List.of("cred-obj-1", "cred-obj-2"), record.getCredentialIds());
        assertEquals(List.of("MembershipCredential"), record.getCredentialTypes());
        assertEquals("https://issuer.example.org/requests/req-1", record.getStatusUrl());
        assertEquals("Awaiting issuer approval", record.getStatusDescription());
        assertEquals(CredentialStatus.PENDING, record.getStatus());
        assertEquals(0, record.getSavedCount());
        assertEquals(createdAt, record.getCreatedAt());
        assertNotNull(record.getUpdatedAt());
    }

    @Test
    @DisplayName("Builder defaults credentialIds, credentialTypes, and status when omitted")
    void builderDefaultsOptionalFields() {
        CredentialStatusRecord record = CredentialStatusRecord.Builder.newInstance()
                .participantContextId("tenant-a")
                .requestId("req-2")
                .credentialIds(null)
                .credentialTypes(null)
                .status(null)
                .build();

        assertTrue(record.getCredentialIds().isEmpty());
        assertTrue(record.getCredentialTypes().isEmpty());
        assertEquals(CredentialStatus.PENDING, record.getStatus());
    }
}
