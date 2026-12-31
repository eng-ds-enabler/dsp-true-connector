package it.eng.dcp.issuer.service.credential;

import it.eng.dcp.common.model.CredentialMessage;
import it.eng.dcp.common.model.ProfileId;
import it.eng.dcp.issuer.model.ClaimRule;
import it.eng.dcp.issuer.model.CredentialDefinition;
import it.eng.dcp.issuer.service.jwt.VcJwtGeneratorFactory;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Generates signed Verifiable Credentials directly from a {@link CredentialDefinition}, merging fixed
 * default claims with approval-time custom claims and enforcing all configured {@link ClaimRule} constraints.
 */
public class DefinitionDrivenCredentialGenerator {

    private static final String INTERNAL_METADATA_KEY = "__credentialMetadata";
    private static final String RESERVED_CLAIM_ID = "id";

    private final VcJwtGeneratorFactory jwtGeneratorFactory;

    /**
     * Creates a new definition-driven credential generator.
     *
     * @param jwtGeneratorFactory factory for profile-specific VC JWT generators
     */
    public DefinitionDrivenCredentialGenerator(VcJwtGeneratorFactory jwtGeneratorFactory) {
        this.jwtGeneratorFactory = Objects.requireNonNull(jwtGeneratorFactory, "jwtGeneratorFactory");
    }

    /**
     * Merges a definition's {@code defaultClaims} with approval-time {@code customClaims} and validates
     * the effective claim set against every {@link ClaimRule}.
     *
     * @param definition the credential definition
     * @param customClaims optional operator-supplied claims at approval time
     * @return an unmodifiable map of validated claims to embed in {@code credentialSubject}
     * @throws IllegalArgumentException if any claim violates a rule, overrides a fixed claim, or uses {@code id}
     */
    public Map<String, Object> resolveAndValidateClaims(
            CredentialDefinition definition, Map<String, Object> customClaims) {
        Objects.requireNonNull(definition, "definition");

        Map<String, Object> defaultClaims = definition.getDefaultClaims();
        Map<String, Object> effective = new LinkedHashMap<>(defaultClaims);
        Map<String, ClaimRule> rulesByName = definition.getClaimRules().stream()
                .collect(Collectors.toMap(ClaimRule::name, Function.identity(), (a, b) -> a, LinkedHashMap::new));

        if (customClaims != null) {
            if (customClaims.containsKey(RESERVED_CLAIM_ID)) {
                throw new IllegalArgumentException("Reserved claim key 'id' cannot be set in customClaims");
            }
            for (Map.Entry<String, Object> entry : customClaims.entrySet()) {
                String key = entry.getKey();
                if (key == null || key.isBlank() || INTERNAL_METADATA_KEY.equals(key)) {
                    continue;
                }
                ClaimRule rule = rulesByName.get(key);
                if (rule != null && !rule.overridable() && defaultClaims.containsKey(key)) {
                    throw new IllegalArgumentException("Claim '" + key + "' is fixed and cannot be overridden");
                }
                Object value = entry.getValue();
                if (value == null) {
                    effective.remove(key);
                } else {
                    effective.put(key, value);
                }
            }
        }

        for (ClaimRule rule : definition.getClaimRules()) {
            validateRule(rule, effective.get(rule.name()));
        }

        return Collections.unmodifiableMap(effective);
    }

    /**
     * Signs and packages a Verifiable Credential for the given definition and validated claims.
     *
     * @param definition the active credential definition
     * @param holderDid the holder's DID (always embedded as {@code credentialSubject.id})
     * @param effectiveClaims validated claims produced by {@link #resolveAndValidateClaims}
     * @param statusListCredentialUrl the status list credential URL (nullable)
     * @param statusListIndex the allocated status list entry index (nullable)
     * @return the signed {@link CredentialMessage.CredentialContainer}
     */
    public CredentialMessage.CredentialContainer generateCredential(
            CredentialDefinition definition,
            String holderDid,
            Map<String, Object> effectiveClaims,
            String statusListCredentialUrl,
            Integer statusListIndex) {
        Objects.requireNonNull(definition, "definition");
        if (holderDid == null || holderDid.isBlank()) {
            throw new IllegalArgumentException("holderDid is required to generate a credential");
        }
        ProfileId profile = ProfileId.fromString(definition.getProfile());
        if (profile == null) {
            throw new IllegalArgumentException("Unsupported credential profile: " + definition.getProfile());
        }

        String signedJwt = jwtGeneratorFactory.createGenerator(profile)
                .generateJwt(holderDid, definition.getCredentialType(), effectiveClaims,
                        statusListCredentialUrl, statusListIndex);

        return CredentialMessage.CredentialContainer.Builder.newInstance()
                .credentialType(definition.getCredentialType())
                .format(profile.getFormat())
                .payload(signedJwt)
                .build();
    }

    private static void validateRule(ClaimRule rule, Object value) {
        boolean missing = value == null || (value instanceof String str && str.isBlank());
        if (rule.required() && missing) {
            throw new IllegalArgumentException("Required claim '" + rule.name() + "' is missing");
        }
        if (missing) {
            return;
        }
        String stringValue = String.valueOf(value);
        if (!rule.allowedValues().isEmpty() && !rule.allowedValues().contains(stringValue)) {
            throw new IllegalArgumentException(
                    "Invalid value '" + stringValue + "' for claim '" + rule.name()
                            + "'. Allowed values: " + rule.allowedValues());
        }
        if (rule.pattern() != null && !rule.pattern().isBlank() && !Pattern.matches(rule.pattern(), stringValue)) {
            throw new IllegalArgumentException(
                    "Value '" + stringValue + "' for claim '" + rule.name()
                            + "' does not match required pattern " + rule.pattern());
        }
    }
}
