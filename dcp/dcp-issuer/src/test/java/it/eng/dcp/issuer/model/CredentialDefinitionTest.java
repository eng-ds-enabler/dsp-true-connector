package it.eng.dcp.issuer.model;

import it.eng.dcp.common.model.IssuerMetadata;
import it.eng.dcp.common.model.ProfileId;
import jakarta.validation.ValidationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for {@link CredentialDefinition}, {@link ClaimRule}, and {@link CredentialDefinitionStatus}.
 */
class CredentialDefinitionTest {

    private static final String PARTICIPANT_ID = "default";
    private static final String CREDENTIAL_TYPE = "MembershipCredential";
    private static final String CREDENTIAL_SCHEMA = "https://example.org/schemas/membership.json";
    private static final String OFFER_REASON = "Dataspace membership credential";
    private static final String PROFILE = ProfileId.VC20_BSSL_JWT.getSpecAlias();

    private static CredentialDefinition.Builder validBuilder() {
        return CredentialDefinition.Builder.newInstance()
                .participantContextId(PARTICIPANT_ID)
                .credentialType(CREDENTIAL_TYPE)
                .credentialSchema(CREDENTIAL_SCHEMA)
                .offerReason(OFFER_REASON)
                .profile(PROFILE);
    }

    @Nested
    @DisplayName("Builder defaults and valid construction")
    class ValidConstructionTests {

        @Test
        @DisplayName("build() sets default id, DRAFT status, did:web bindingMethod, and timestamps")
        void build_appliesDefaults() {
            CredentialDefinition definition = validBuilder().build();

            assertNotNull(definition.getId());
            assertTrue(definition.getId().startsWith("urn:uuid:"));
            assertEquals(PARTICIPANT_ID, definition.getParticipantContextId());
            assertEquals(CREDENTIAL_TYPE, definition.getCredentialType());
            assertEquals(CREDENTIAL_SCHEMA, definition.getCredentialSchema());
            assertEquals(OFFER_REASON, definition.getOfferReason());
            assertEquals(PROFILE, definition.getProfile());
            assertEquals(CredentialDefinitionStatus.DRAFT, definition.getStatus());
            assertEquals(List.of("did:web"), definition.getBindingMethods());
            assertNotNull(definition.getCreatedAt());
            assertNotNull(definition.getUpdatedAt());
            assertNull(definition.getActivatedAt());
            assertNull(definition.getRevokedAt());
            assertTrue(definition.getDefaultClaims().isEmpty());
            assertTrue(definition.getClaimRules().isEmpty());
        }

        @Test
        @DisplayName("build() preserves explicit id, bindingMethods, defaultClaims, claimRules, and issuancePolicy")
        void build_preservesExplicitValues() {
            ClaimRule rule = new ClaimRule("membership", true, true, List.of("INTERNAL", "EXTERNAL"), "^[A-Z]+$");
            Map<String, Object> defaults = Map.of("role", "member");
            Map<String, Object> policy = Map.of("permission", List.of("issue"));

            CredentialDefinition definition = validBuilder()
                    .id("urn:uuid:custom-cred-1")
                    .bindingMethods(List.of("did:web", "did:key"))
                    .defaultClaims(defaults)
                    .claimRules(List.of(rule))
                    .issuancePolicy(policy)
                    .status(CredentialDefinitionStatus.ACTIVE)
                    .build();

            assertEquals("urn:uuid:custom-cred-1", definition.getId());
            assertEquals(List.of("did:web", "did:key"), definition.getBindingMethods());
            assertEquals(defaults, definition.getDefaultClaims());
            assertEquals(List.of(rule), definition.getClaimRules());
            assertEquals(policy, definition.getIssuancePolicy());
            assertEquals(CredentialDefinitionStatus.ACTIVE, definition.getStatus());
        }

        @Test
        @DisplayName("toCredentialObject() maps all DCP CredentialObject fields accurately")
        void toCredentialObject_mapsFields() {
            Map<String, Object> policy = Map.of("type", "Set");
            CredentialDefinition definition = validBuilder()
                    .id("urn:uuid:membership-1")
                    .bindingMethods(List.of("did:web", "did:key"))
                    .issuancePolicy(policy)
                    .build();

            IssuerMetadata.CredentialObject object = definition.toCredentialObject();

            assertEquals("urn:uuid:membership-1", object.getId());
            assertEquals("CredentialObject", object.getType());
            assertEquals(CREDENTIAL_TYPE, object.getCredentialType());
            assertEquals(CREDENTIAL_SCHEMA, object.getCredentialSchema());
            assertEquals(OFFER_REASON, object.getOfferReason());
            assertEquals(List.of("did:web", "did:key"), object.getBindingMethods());
            assertEquals(PROFILE, object.getProfile());
            assertEquals(policy, object.getIssuancePolicy());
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
            CredentialDefinition.Builder builder = validBuilder().participantContextId(participantContextId);
            assertThrows(ValidationException.class, builder::build);
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"   "})
        @DisplayName("build() rejects missing or blank credentialType")
        void build_rejectsBlankCredentialType(String credentialType) {
            CredentialDefinition.Builder builder = validBuilder().credentialType(credentialType);
            assertThrows(ValidationException.class, builder::build);
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"   "})
        @DisplayName("build() rejects missing or blank credentialSchema")
        void build_rejectsBlankCredentialSchema(String credentialSchema) {
            CredentialDefinition.Builder builder = validBuilder().credentialSchema(credentialSchema);
            assertThrows(ValidationException.class, builder::build);
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"   "})
        @DisplayName("build() rejects missing or blank offerReason")
        void build_rejectsBlankOfferReason(String offerReason) {
            CredentialDefinition.Builder builder = validBuilder().offerReason(offerReason);
            assertThrows(ValidationException.class, builder::build);
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"   ", "unsupported/jwt", "VC20_BSSL_JWT"})
        @DisplayName("build() rejects missing, blank, or unsupported profile")
        void build_rejectsInvalidProfile(String profile) {
            CredentialDefinition.Builder builder = validBuilder().profile(profile);
            assertThrows(ValidationException.class, builder::build);
        }

        @Test
        @DisplayName("build() rejects reserved claim key 'id' in defaultClaims")
        void build_rejectsReservedIdInDefaultClaims() {
            CredentialDefinition.Builder builder = validBuilder()
                    .defaultClaims(Map.of("id", "did:web:evil.example.com"));
            assertThrows(ValidationException.class, builder::build);
        }

        @Test
        @DisplayName("ClaimRule rejects reserved claim key 'id'")
        void claimRule_rejectsReservedId() {
            assertThrows(ValidationException.class,
                    () -> new ClaimRule("id", true, false, List.of(), null));
        }

        @Test
        @DisplayName("build() rejects duplicate claim names in claimRules")
        void build_rejectsDuplicateClaimRules() {
            ClaimRule first = new ClaimRule("membership", true, true, List.of("INTERNAL"), null);
            ClaimRule second = new ClaimRule("membership", false, true, List.of("EXTERNAL"), null);

            CredentialDefinition.Builder builder = validBuilder()
                    .claimRules(List.of(first, second));
            assertThrows(ValidationException.class, builder::build);
        }

        @Test
        @DisplayName("ClaimRule rejects invalid regex pattern")
        void claimRule_rejectsInvalidRegex() {
            assertThrows(ValidationException.class,
                    () -> new ClaimRule("country", true, true, List.of(), "[unclosed"));
        }

        @Test
        @DisplayName("ClaimRule rejects blank claim name")
        void claimRule_rejectsBlankName() {
            assertThrows(ValidationException.class,
                    () -> new ClaimRule("   ", false, true, List.of(), null));
        }

        @Test
        @DisplayName("ClaimRule handles null allowedValues and normalizes blank pattern to null")
        void claimRule_normalizesOptionalFields() {
            ClaimRule rule = new ClaimRule("tier", false, true, null, "   ");

            assertEquals("tier", rule.name());
            assertFalse(rule.required());
            assertTrue(rule.overridable());
            assertTrue(rule.allowedValues().isEmpty());
            assertNull(rule.pattern());
        }
    }
}
