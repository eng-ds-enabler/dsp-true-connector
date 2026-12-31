package it.eng.dcp.issuer.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonPOJOBuilder;
import it.eng.dcp.common.model.IssuerMetadata;
import it.eng.dcp.common.model.ProfileId;
import it.eng.dcp.issuer.service.CredentialObjectIds;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.ValidationException;
import jakarta.validation.ValidatorFactory;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.io.Serial;
import java.io.Serializable;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * MongoDB-backed definition of a Verifiable Credential supported by an issuer participant.
 *
 * <p>Active definitions are projected into {@link IssuerMetadata#getCredentialsSupported()} and drive
 * dynamic credential generation and hybrid claim validation.
 */
@Getter
@JsonDeserialize(builder = CredentialDefinition.Builder.class)
@Document(collection = "credential_definitions")
public class CredentialDefinition implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private static final String DEFAULT_BINDING_METHOD = "did:web";
    private static final String RESERVED_CLAIM_ID = "id";

    @Id
    @NotNull
    private String id;

    @JsonIgnore
    @NotNull
    @Indexed
    private String participantContextId;

    @NotNull
    private String credentialType;

    @NotNull
    private String credentialSchema;

    @NotNull
    private String offerReason;

    private List<String> bindingMethods = new ArrayList<>();

    @NotNull
    private String profile;

    private Map<String, Object> issuancePolicy;

    private Map<String, Object> defaultClaims = new LinkedHashMap<>();

    private List<ClaimRule> claimRules = new ArrayList<>();

    @NotNull
    private CredentialDefinitionStatus status;

    private Instant createdAt;

    private Instant updatedAt;

    private Instant activatedAt;

    private Instant revokedAt;

    @Version
    private Long version;

    private CredentialDefinition() {
    }

    /**
     * Returns an unmodifiable view of the configured DID binding methods.
     *
     * @return the binding methods
     */
    public List<String> getBindingMethods() {
        return bindingMethods == null ? List.of() : Collections.unmodifiableList(bindingMethods);
    }

    /**
     * Returns an unmodifiable view of the default subject claims.
     *
     * @return the default claims map
     */
    public Map<String, Object> getDefaultClaims() {
        return defaultClaims == null ? Map.of() : Collections.unmodifiableMap(defaultClaims);
    }

    /**
     * Returns an unmodifiable view of the hybrid claim rules.
     *
     * @return the claim rules
     */
    public List<ClaimRule> getClaimRules() {
        return claimRules == null ? List.of() : Collections.unmodifiableList(claimRules);
    }

    /**
     * Projects this definition into a DCP {@link IssuerMetadata.CredentialObject}.
     *
     * @return the corresponding {@link IssuerMetadata.CredentialObject}
     */
    public IssuerMetadata.CredentialObject toCredentialObject() {
        IssuerMetadata.CredentialObject.Builder builder = IssuerMetadata.CredentialObject.Builder.newInstance()
                .id(id)
                .credentialType(credentialType)
                .credentialSchema(credentialSchema)
                .offerReason(offerReason)
                .bindingMethods(bindingMethods)
                .profile(profile);
        if (issuancePolicy != null) {
            builder.issuancePolicy(issuancePolicy);
        }
        return builder.build();
    }

    /**
     * Builder for {@link CredentialDefinition}.
     */
    @JsonPOJOBuilder(withPrefix = "")
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Builder {

        private final CredentialDefinition definition;

        private Builder() {
            definition = new CredentialDefinition();
        }

        /**
         * Creates a new builder instance.
         *
         * @return the builder
         */
        public static Builder newInstance() {
            return new Builder();
        }

        /**
         * Sets the credential definition ID.
         *
         * @param id the definition ID (defaults to a generated {@code urn:uuid:...} when omitted)
         * @return this builder
         */
        public Builder id(String id) {
            definition.id = id;
            return this;
        }

        /**
         * Sets the owning participant context ID.
         *
         * @param participantContextId the participant context ID
         * @return this builder
         */
        public Builder participantContextId(String participantContextId) {
            definition.participantContextId = participantContextId;
            return this;
        }

        /**
         * Sets the Verifiable Credential type name.
         *
         * @param credentialType the credential type
         * @return this builder
         */
        public Builder credentialType(String credentialType) {
            definition.credentialType = credentialType;
            return this;
        }

        /**
         * Sets the JSON Schema URI for the credential.
         *
         * @param credentialSchema the credential schema URI
         * @return this builder
         */
        public Builder credentialSchema(String credentialSchema) {
            definition.credentialSchema = credentialSchema;
            return this;
        }

        /**
         * Sets the offer reason advertised in issuer metadata.
         *
         * @param offerReason the offer reason
         * @return this builder
         */
        public Builder offerReason(String offerReason) {
            definition.offerReason = offerReason;
            return this;
        }

        /**
         * Sets the supported DID binding methods.
         *
         * @param bindingMethods the binding methods
         * @return this builder
         */
        public Builder bindingMethods(List<String> bindingMethods) {
            definition.bindingMethods = bindingMethods == null ? new ArrayList<>() : new ArrayList<>(bindingMethods);
            return this;
        }

        /**
         * Sets the DCP profile alias (for example {@code vc20-bssl/jwt}).
         *
         * @param profile the DCP profile alias
         * @return this builder
         */
        public Builder profile(String profile) {
            definition.profile = profile;
            return this;
        }

        /**
         * Sets the optional ODRL issuance policy.
         *
         * @param issuancePolicy the issuance policy map
         * @return this builder
         */
        public Builder issuancePolicy(Map<String, Object> issuancePolicy) {
            definition.issuancePolicy = issuancePolicy == null ? null : new LinkedHashMap<>(issuancePolicy);
            return this;
        }

        /**
         * Sets the default claims included in issued credentials.
         *
         * @param defaultClaims the default claims map
         * @return this builder
         */
        public Builder defaultClaims(Map<String, Object> defaultClaims) {
            definition.defaultClaims = defaultClaims == null
                    ? new LinkedHashMap<>()
                    : new LinkedHashMap<>(defaultClaims);
            return this;
        }

        /**
         * Sets the hybrid claim rules evaluated during credential issuance.
         *
         * @param claimRules the claim rules
         * @return this builder
         */
        public Builder claimRules(List<ClaimRule> claimRules) {
            definition.claimRules = claimRules == null ? new ArrayList<>() : new ArrayList<>(claimRules);
            return this;
        }

        /**
         * Sets the lifecycle status.
         *
         * @param status the lifecycle status (defaults to {@link CredentialDefinitionStatus#DRAFT})
         * @return this builder
         */
        public Builder status(CredentialDefinitionStatus status) {
            definition.status = status;
            return this;
        }

        /**
         * Sets the creation timestamp.
         *
         * @param createdAt the creation timestamp
         * @return this builder
         */
        public Builder createdAt(Instant createdAt) {
            definition.createdAt = createdAt;
            return this;
        }

        /**
         * Sets the last-updated timestamp.
         *
         * @param updatedAt the last-updated timestamp
         * @return this builder
         */
        public Builder updatedAt(Instant updatedAt) {
            definition.updatedAt = updatedAt;
            return this;
        }

        /**
         * Sets the activation timestamp.
         *
         * @param activatedAt the activation timestamp
         * @return this builder
         */
        public Builder activatedAt(Instant activatedAt) {
            definition.activatedAt = activatedAt;
            return this;
        }

        /**
         * Sets the revocation timestamp.
         *
         * @param revokedAt the revocation timestamp
         * @return this builder
         */
        public Builder revokedAt(Instant revokedAt) {
            definition.revokedAt = revokedAt;
            return this;
        }

        /**
         * Sets the optimistic locking version.
         *
         * @param version the version
         * @return this builder
         */
        public Builder version(Long version) {
            definition.version = version;
            return this;
        }

        /**
         * Validates and builds the {@link CredentialDefinition}.
         *
         * @return the validated {@link CredentialDefinition}
         * @throws ValidationException if any required field is missing, blank, or invalid
         */
        public CredentialDefinition build() {
            if (isBlank(definition.id)) {
                definition.id = CredentialObjectIds.newId();
            }
            if (definition.status == null) {
                definition.status = CredentialDefinitionStatus.DRAFT;
            }
            if (definition.bindingMethods == null || definition.bindingMethods.isEmpty()) {
                definition.bindingMethods = new ArrayList<>(List.of(DEFAULT_BINDING_METHOD));
            }
            if (definition.defaultClaims == null) {
                definition.defaultClaims = new LinkedHashMap<>();
            }
            if (definition.claimRules == null) {
                definition.claimRules = new ArrayList<>();
            }
            Instant now = Instant.now();
            if (definition.createdAt == null) {
                definition.createdAt = now;
            }
            if (definition.updatedAt == null) {
                definition.updatedAt = definition.createdAt;
            }

            validateRequiredStrings();
            validateProfile();
            validateClaims();

            try (ValidatorFactory vf = Validation.buildDefaultValidatorFactory()) {
                Set<ConstraintViolation<CredentialDefinition>> violations = vf.getValidator().validate(definition);
                if (!violations.isEmpty()) {
                    throw new ValidationException("CredentialDefinition - " + violations.stream()
                            .map(v -> v.getPropertyPath() + " " + v.getMessage())
                            .collect(Collectors.joining(",")));
                }
            }
            return definition;
        }

        private void validateRequiredStrings() {
            if (isBlank(definition.participantContextId)) {
                throw new ValidationException("CredentialDefinition - participantContextId is required");
            }
            if (isBlank(definition.credentialType)) {
                throw new ValidationException("CredentialDefinition - credentialType is required");
            }
            if (isBlank(definition.credentialSchema)) {
                throw new ValidationException("CredentialDefinition - credentialSchema is required");
            }
            if (isBlank(definition.offerReason)) {
                throw new ValidationException("CredentialDefinition - offerReason is required");
            }
        }

        private void validateProfile() {
            if (isBlank(definition.profile)) {
                throw new ValidationException("CredentialDefinition - profile is required");
            }
            ProfileId parsed = ProfileId.fromString(definition.profile);
            if (parsed == null || !parsed.getSpecAlias().equals(definition.profile)) {
                throw new ValidationException("CredentialDefinition - unsupported profile: " + definition.profile);
            }
        }

        private void validateClaims() {
            if (definition.defaultClaims.containsKey(RESERVED_CLAIM_ID)) {
                throw new ValidationException(
                        "CredentialDefinition - defaultClaims must not contain reserved key 'id'");
            }
            Set<String> seenRuleNames = new HashSet<>();
            for (ClaimRule rule : definition.claimRules) {
                if (rule == null) {
                    throw new ValidationException("CredentialDefinition - claimRules must not contain null entries");
                }
                if (RESERVED_CLAIM_ID.equals(rule.name())) {
                    throw new ValidationException(
                            "CredentialDefinition - claimRules must not contain reserved key 'id'");
                }
                if (!seenRuleNames.add(rule.name())) {
                    throw new ValidationException("CredentialDefinition - duplicate claim rule name: " + rule.name());
                }
            }
        }

        private static boolean isBlank(String value) {
            return value == null || value.isBlank();
        }
    }
}
