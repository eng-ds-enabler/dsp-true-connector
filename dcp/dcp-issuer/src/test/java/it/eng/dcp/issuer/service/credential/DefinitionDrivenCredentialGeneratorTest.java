package it.eng.dcp.issuer.service.credential;

import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.SignedJWT;
import it.eng.dcp.common.model.CredentialMessage;
import it.eng.dcp.common.model.ProfileId;
import it.eng.dcp.issuer.model.ClaimRule;
import it.eng.dcp.issuer.model.CredentialDefinition;
import it.eng.dcp.issuer.model.CredentialDefinitionStatus;
import it.eng.dcp.issuer.service.IssuerIdentity;
import it.eng.dcp.issuer.service.jwt.VcJwtGeneratorFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.lenient;

/**
 * Unit tests for {@link DefinitionDrivenCredentialGenerator}.
 */
@ExtendWith(MockitoExtension.class)
class DefinitionDrivenCredentialGeneratorTest {

    private static final String ISSUER_DID = "did:web:issuer.example.com";
    private static final String HOLDER_DID = "did:web:holder.example.com";

    @Mock
    private IssuerIdentity issuerIdentity;

    private DefinitionDrivenCredentialGenerator generator;

    @BeforeEach
    void setUp() throws Exception {
        ECKey signingKey = new ECKeyGenerator(Curve.P_256).keyID("key-1").generate();
        lenient().when(issuerIdentity.did()).thenReturn(ISSUER_DID);
        lenient().when(issuerIdentity.signingKey()).thenReturn(signingKey);
        generator = new DefinitionDrivenCredentialGenerator(new VcJwtGeneratorFactory(issuerIdentity));
    }

    private static CredentialDefinition membershipDefinition() {
        return CredentialDefinition.Builder.newInstance()
                .id("urn:uuid:membership-1")
                .participantContextId("default")
                .credentialType("MembershipCredential")
                .credentialSchema("https://example.org/schemas/membership.json")
                .offerReason("issuance")
                .profile(ProfileId.VC20_BSSL_JWT.getSpecAlias())
                .status(CredentialDefinitionStatus.ACTIVE)
                .defaultClaims(Map.of("tier", "standard", "fixedFlag", true))
                .claimRules(List.of(
                        new ClaimRule("membership", true, true, List.of("INTERNAL", "EXTERNAL", "OWNER"), null),
                        new ClaimRule("countryOfOrigin", false, true, List.of(), "^[A-Z]{2}$"),
                        new ClaimRule("fixedFlag", false, false, List.of(), null)
                ))
                .build();
    }

    @Test
    @DisplayName("Generates signed VC 2.0 JWT embedding defaultClaims, valid customClaims, and holderDid as id")
    void generateCredential_embedsDefaultsCustomClaimsAndHolderDid() throws Exception {
        CredentialDefinition definition = membershipDefinition();
        Map<String, Object> customClaims = Map.of(
                "membership", "INTERNAL",
                "countryOfOrigin", "IT",
                "__credentialMetadata", Map.of("ignored", true));

        Map<String, Object> effective = generator.resolveAndValidateClaims(definition, customClaims);
        CredentialMessage.CredentialContainer container = generator.generateCredential(
                definition, HOLDER_DID, effective, "http://issuer/status/list-1", 7);

        assertEquals("MembershipCredential", container.getCredentialType());
        assertEquals("jwt", container.getFormat());
        assertFalse(effective.containsKey("__credentialMetadata"));

        SignedJWT jwt = SignedJWT.parse((String) container.getPayload());
        @SuppressWarnings("unchecked")
        Map<String, Object> subject = (Map<String, Object>) jwt.getJWTClaimsSet().getClaim("credentialSubject");
        assertNotNull(subject);
        assertEquals(HOLDER_DID, subject.get("id"));
        assertEquals("INTERNAL", subject.get("membership"));
        assertEquals("IT", subject.get("countryOfOrigin"));
        assertEquals("standard", subject.get("tier"));
        assertEquals(true, subject.get("fixedFlag"));
    }

    @Test
    @DisplayName("Rejects missing required claim when no default is set")
    void resolveAndValidateClaims_missingRequiredClaim_throws() {
        CredentialDefinition definition = membershipDefinition();

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> generator.resolveAndValidateClaims(definition, Map.of("countryOfOrigin", "IT")));
        assertTrueContains(ex.getMessage(), "membership");
    }

    @Test
    @DisplayName("Rejects value not in allowedValues")
    void resolveAndValidateClaims_disallowedValue_throws() {
        CredentialDefinition definition = membershipDefinition();

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> generator.resolveAndValidateClaims(definition, Map.of("membership", "UNKNOWN")));
        assertTrueContains(ex.getMessage(), "membership");
    }

    @Test
    @DisplayName("Rejects value failing regex pattern")
    void resolveAndValidateClaims_regexMismatch_throws() {
        CredentialDefinition definition = membershipDefinition();

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> generator.resolveAndValidateClaims(
                        definition, Map.of("membership", "INTERNAL", "countryOfOrigin", "Italy")));
        assertTrueContains(ex.getMessage(), "countryOfOrigin");
    }

    @Test
    @DisplayName("Rejects overriding a non-overridable default claim")
    void resolveAndValidateClaims_nonOverridableClaim_throws() {
        CredentialDefinition definition = membershipDefinition();

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> generator.resolveAndValidateClaims(
                        definition, Map.of("membership", "INTERNAL", "fixedFlag", false)));
        assertTrueContains(ex.getMessage(), "fixedFlag");
    }

    @Test
    @DisplayName("Rejects reserved claim key 'id' in customClaims")
    void resolveAndValidateClaims_reservedIdKey_throws() {
        CredentialDefinition definition = membershipDefinition();

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> generator.resolveAndValidateClaims(
                        definition, Map.of("membership", "INTERNAL", "id", "did:web:spoofed")));
        assertTrueContains(ex.getMessage(), "id");
    }

    private static void assertTrueContains(String actual, String expectedSubstring) {
        assertNotNull(actual);
        if (!actual.contains(expectedSubstring)) {
            throw new AssertionError("Expected '" + actual + "' to contain '" + expectedSubstring + "'");
        }
    }
}
