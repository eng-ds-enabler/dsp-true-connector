package it.eng.dcp.issuer.model;

import jakarta.validation.ValidationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for {@link IssuedCredential}.
 */
class IssuedCredentialTest {

    private static final String PARTICIPANT_ID = "default";
    private static final String DEFINITION_ID = "urn:uuid:cred-def-1";
    private static final String CREDENTIAL_TYPE = "MembershipCredential";
    private static final String REQUEST_ID = "req-123";
    private static final String HOLDER_DID = "did:web:holder.example.com";

    private static IssuedCredential.Builder validBuilder() {
        return IssuedCredential.Builder.newInstance()
                .participantContextId(PARTICIPANT_ID)
                .credentialDefinitionId(DEFINITION_ID)
                .credentialType(CREDENTIAL_TYPE)
                .requestId(REQUEST_ID)
                .holderDid(HOLDER_DID)
                .profile("vc20-bssl/jwt")
                .statusListId("list-1")
                .statusListIndex(4)
                .issuedClaims(Map.of("membership", "INTERNAL"));
    }

    @Nested
    @DisplayName("Builder and lifecycle transitions")
    class ConstructionAndLifecycleTests {

        @Test
        @DisplayName("build() populates all fields and defaults id, issuedAt, and revoked=false")
        void build_populatesFieldsAndDefaults() {
            IssuedCredential issued = validBuilder().build();

            assertNotNull(issued.getId());
            assertEquals(PARTICIPANT_ID, issued.getParticipantContextId());
            assertEquals(DEFINITION_ID, issued.getCredentialDefinitionId());
            assertEquals(CREDENTIAL_TYPE, issued.getCredentialType());
            assertEquals(REQUEST_ID, issued.getRequestId());
            assertEquals(HOLDER_DID, issued.getHolderDid());
            assertEquals("vc20-bssl/jwt", issued.getProfile());
            assertEquals("list-1", issued.getStatusListId());
            assertEquals(4, issued.getStatusListIndex());
            assertEquals(Map.of("membership", "INTERNAL"), issued.getIssuedClaims());
            assertNotNull(issued.getIssuedAt());
            assertFalse(issued.isRevoked());
            assertNull(issued.getRevokedAt());
        }

        @Test
        @DisplayName("build() preserves explicit id and issuedAt")
        void build_preservesExplicitIdAndIssuedAt() {
            Instant issuedAt = Instant.parse("2026-01-15T10:30:00Z");
            IssuedCredential issued = validBuilder()
                    .id("issued-custom-1")
                    .issuedAt(issuedAt)
                    .build();

            assertEquals("issued-custom-1", issued.getId());
            assertEquals(issuedAt, issued.getIssuedAt());
        }

        @Test
        @DisplayName("markRevoked() sets revoked=true and revokedAt, and is idempotent")
        void markRevoked_setsFlagAndIsIdempotent() {
            IssuedCredential issued = validBuilder().build();
            Instant firstRevokedAt = Instant.parse("2026-02-01T12:00:00Z");
            Instant secondRevokedAt = Instant.parse("2026-02-02T12:00:00Z");

            issued.markRevoked(firstRevokedAt);

            assertTrue(issued.isRevoked());
            assertEquals(firstRevokedAt, issued.getRevokedAt());

            issued.markRevoked(secondRevokedAt);

            assertTrue(issued.isRevoked());
            assertEquals(firstRevokedAt, issued.getRevokedAt());
        }

        @Test
        @DisplayName("markRevoked(null) defaults revokedAt to current timestamp")
        void markRevoked_nullTimestampDefaultsToNow() {
            IssuedCredential issued = validBuilder().build();

            issued.markRevoked(null);

            assertTrue(issued.isRevoked());
            assertNotNull(issued.getRevokedAt());
        }
    }

    @Nested
    @DisplayName("Validation failures")
    class ValidationTests {

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"   "})
        @DisplayName("build() rejects missing or blank participantContextId")
        void build_rejectsBlankParticipantContextId(String participantContextId) {
            IssuedCredential.Builder builder = validBuilder().participantContextId(participantContextId);
            assertThrows(ValidationException.class, builder::build);
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"   "})
        @DisplayName("build() rejects missing or blank credentialDefinitionId")
        void build_rejectsBlankCredentialDefinitionId(String credentialDefinitionId) {
            IssuedCredential.Builder builder = validBuilder().credentialDefinitionId(credentialDefinitionId);
            assertThrows(ValidationException.class, builder::build);
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"   "})
        @DisplayName("build() rejects missing or blank credentialType")
        void build_rejectsBlankCredentialType(String credentialType) {
            IssuedCredential.Builder builder = validBuilder().credentialType(credentialType);
            assertThrows(ValidationException.class, builder::build);
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"   "})
        @DisplayName("build() rejects missing or blank requestId")
        void build_rejectsBlankRequestId(String requestId) {
            IssuedCredential.Builder builder = validBuilder().requestId(requestId);
            assertThrows(ValidationException.class, builder::build);
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"   "})
        @DisplayName("build() rejects missing or blank holderDid")
        void build_rejectsBlankHolderDid(String holderDid) {
            IssuedCredential.Builder builder = validBuilder().holderDid(holderDid);
            assertThrows(ValidationException.class, builder::build);
        }
    }
}
