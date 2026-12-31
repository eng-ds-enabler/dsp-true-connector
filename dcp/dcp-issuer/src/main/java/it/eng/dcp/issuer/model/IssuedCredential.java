package it.eng.dcp.issuer.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonPOJOBuilder;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.ValidationException;
import jakarta.validation.ValidatorFactory;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.io.Serial;
import java.io.Serializable;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Ledger record of a Verifiable Credential issued from a {@link CredentialDefinition}.
 *
 * <p>Links the issued credential to its definition, request, holder DID, and status list entry so the issuer
 * can enforce post-issuance edit guards and perform batch cascade revocation.
 */
@Getter
@JsonDeserialize(builder = IssuedCredential.Builder.class)
@Document(collection = "issued_credentials")
public class IssuedCredential implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Id
    @NotNull
    private String id;

    @JsonIgnore
    @NotNull
    @Indexed
    private String participantContextId;

    @NotNull
    @Indexed
    private String credentialDefinitionId;

    @NotNull
    private String credentialType;

    @NotNull
    private String requestId;

    @NotNull
    private String holderDid;

    private String profile;

    private String statusListId;

    private Integer statusListIndex;

    private Map<String, Object> issuedClaims = new LinkedHashMap<>();

    private Instant issuedAt;

    private boolean revoked;

    private Instant revokedAt;

    private IssuedCredential() {
    }

    /**
     * Returns an unmodifiable view of the claims embedded in the issued credential.
     *
     * @return the issued claims map
     */
    public Map<String, Object> getIssuedClaims() {
        return issuedClaims == null ? Map.of() : Collections.unmodifiableMap(issuedClaims);
    }

    /**
     * Marks this issued credential record as revoked at the given instant.
     *
     * <p>Calling this method on an already-revoked record is a no-op and preserves the original revocation time.
     *
     * @param timestamp the revocation timestamp (defaults to {@link Instant#now()} when {@code null})
     */
    public void markRevoked(Instant timestamp) {
        if (!revoked) {
            this.revoked = true;
            this.revokedAt = timestamp == null ? Instant.now() : timestamp;
        }
    }

    /**
     * Builder for {@link IssuedCredential}.
     */
    @JsonPOJOBuilder(withPrefix = "")
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Builder {

        private final IssuedCredential record;

        private Builder() {
            record = new IssuedCredential();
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
         * Sets the ledger record ID.
         *
         * @param id the record ID (defaults to a random UUID when omitted)
         * @return this builder
         */
        public Builder id(String id) {
            record.id = id;
            return this;
        }

        /**
         * Sets the owning participant context ID.
         *
         * @param participantContextId the participant context ID
         * @return this builder
         */
        public Builder participantContextId(String participantContextId) {
            record.participantContextId = participantContextId;
            return this;
        }

        /**
         * Sets the source {@link CredentialDefinition} ID.
         *
         * @param credentialDefinitionId the credential definition ID
         * @return this builder
         */
        public Builder credentialDefinitionId(String credentialDefinitionId) {
            record.credentialDefinitionId = credentialDefinitionId;
            return this;
        }

        /**
         * Sets the Verifiable Credential type.
         *
         * @param credentialType the credential type
         * @return this builder
         */
        public Builder credentialType(String credentialType) {
            record.credentialType = credentialType;
            return this;
        }

        /**
         * Sets the credential request ID that produced this issuance.
         *
         * @param requestId the request ID
         * @return this builder
         */
        public Builder requestId(String requestId) {
            record.requestId = requestId;
            return this;
        }

        /**
         * Sets the holder DID to which the credential was issued.
         *
         * @param holderDid the holder DID
         * @return this builder
         */
        public Builder holderDid(String holderDid) {
            record.holderDid = holderDid;
            return this;
        }

        /**
         * Sets the DCP profile alias used to issue the credential.
         *
         * @param profile the DCP profile alias
         * @return this builder
         */
        public Builder profile(String profile) {
            record.profile = profile;
            return this;
        }

        /**
         * Sets the status list ID associated with this credential.
         *
         * @param statusListId the status list ID
         * @return this builder
         */
        public Builder statusListId(String statusListId) {
            record.statusListId = statusListId;
            return this;
        }

        /**
         * Sets the status list index allocated to this credential.
         *
         * @param statusListIndex the status list index
         * @return this builder
         */
        public Builder statusListIndex(Integer statusListIndex) {
            record.statusListIndex = statusListIndex;
            return this;
        }

        /**
         * Sets the claims embedded in the issued credential.
         *
         * @param issuedClaims the issued claims map
         * @return this builder
         */
        public Builder issuedClaims(Map<String, Object> issuedClaims) {
            record.issuedClaims = issuedClaims == null
                    ? new LinkedHashMap<>()
                    : new LinkedHashMap<>(issuedClaims);
            return this;
        }

        /**
         * Sets the issuance timestamp.
         *
         * @param issuedAt the issuance timestamp (defaults to {@link Instant#now()} when omitted)
         * @return this builder
         */
        public Builder issuedAt(Instant issuedAt) {
            record.issuedAt = issuedAt;
            return this;
        }

        /**
         * Sets whether this credential has been revoked.
         *
         * @param revoked the revocation flag
         * @return this builder
         */
        public Builder revoked(boolean revoked) {
            record.revoked = revoked;
            return this;
        }

        /**
         * Sets the revocation timestamp.
         *
         * @param revokedAt the revocation timestamp
         * @return this builder
         */
        public Builder revokedAt(Instant revokedAt) {
            record.revokedAt = revokedAt;
            return this;
        }

        /**
         * Validates and builds the {@link IssuedCredential}.
         *
         * @return the validated {@link IssuedCredential}
         * @throws ValidationException if any required field is missing or blank
         */
        public IssuedCredential build() {
            if (isBlank(record.id)) {
                record.id = UUID.randomUUID().toString();
            }
            if (record.issuedClaims == null) {
                record.issuedClaims = new LinkedHashMap<>();
            }
            if (record.issuedAt == null) {
                record.issuedAt = Instant.now();
            }

            validateRequiredStrings();

            try (ValidatorFactory vf = Validation.buildDefaultValidatorFactory()) {
                Set<ConstraintViolation<IssuedCredential>> violations = vf.getValidator().validate(record);
                if (!violations.isEmpty()) {
                    throw new ValidationException("IssuedCredential - " + violations.stream()
                            .map(v -> v.getPropertyPath() + " " + v.getMessage())
                            .collect(Collectors.joining(",")));
                }
            }
            return record;
        }

        private void validateRequiredStrings() {
            if (isBlank(record.participantContextId)) {
                throw new ValidationException("IssuedCredential - participantContextId is required");
            }
            if (isBlank(record.credentialDefinitionId)) {
                throw new ValidationException("IssuedCredential - credentialDefinitionId is required");
            }
            if (isBlank(record.credentialType)) {
                throw new ValidationException("IssuedCredential - credentialType is required");
            }
            if (isBlank(record.requestId)) {
                throw new ValidationException("IssuedCredential - requestId is required");
            }
            if (isBlank(record.holderDid)) {
                throw new ValidationException("IssuedCredential - holderDid is required");
            }
        }

        private static boolean isBlank(String value) {
            return value == null || value.isBlank();
        }
    }
}
