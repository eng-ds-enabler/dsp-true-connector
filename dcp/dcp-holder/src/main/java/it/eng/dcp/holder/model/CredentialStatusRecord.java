package it.eng.dcp.holder.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.databind.annotation.JsonPOJOBuilder;
import it.eng.dcp.common.model.CredentialStatus;
import jakarta.validation.ValidationException;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.List;

/**
 * Holder-side record tracking the status of a credential issuance request.
 */
@Document(collection = "credential_status_records")
@Getter
@NoArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class CredentialStatusRecord {

    @Id
    private String id;

    @JsonIgnore
    @NotNull
    private String participantContextId;

    /**
     * The request identifier (issuer-assigned) used to correlate issuance status.
     */
    private String requestId;

    /**
     * Issuer PID that created the request (optional).
     */
    private String issuerPid;

    /**
     * Holder PID for which credentials are being issued (often a DID).
     */
    private String holderPid;

    /**
     * Trusted issuer DID targeted by this issuance request.
     */
    private String issuerDid;

    /**
     * Credential object IDs requested from the issuer.
     */
    private List<String> credentialIds = List.of();

    /**
     * Credential types associated with this request (resolved when known).
     */
    private List<String> credentialTypes = List.of();

    /**
     * Issuer status URL returned in the Location header when the request was submitted.
     */
    private String statusUrl;

    /**
     * Human-readable description of the current issuance status.
     */
    private String statusDescription;

    /**
     * Current status of the issuance request (PENDING / ISSUED / REJECTED).
     */
    private CredentialStatus status = CredentialStatus.PENDING;

    /**
     * Optional rejection reason when status == REJECTED.
     */
    private String rejectionReason;

    /**
     * Number of credential containers persisted (if ISSUED).
     */
    private Integer savedCount = 0;

    private Instant createdAt = Instant.now();

    private Instant updatedAt = Instant.now();

    @JsonPOJOBuilder(withPrefix = "")
    public static class Builder {
        private final CredentialStatusRecord rec;

        private Builder() {
            rec = new CredentialStatusRecord();
        }

        public static Builder newInstance() {
            return new Builder();
        }

        /**
         * Sets the MongoDB document identifier (used when updating an existing record in place).
         *
         * @param id the document ID
         * @return this builder
         */
        public Builder id(String id) {
            rec.id = id;
            return this;
        }

        /**
         * Sets the participant that owns this status record.
         *
         * @param participantContextId the participant context ID
         * @return this builder
         */
        public Builder participantContextId(String participantContextId) {
            rec.participantContextId = participantContextId;
            return this;
        }

        public Builder requestId(String requestId) {
            rec.requestId = requestId;
            return this;
        }

        public Builder issuerPid(String issuerPid) {
            rec.issuerPid = issuerPid;
            return this;
        }

        public Builder holderPid(String holderPid) {
            rec.holderPid = holderPid;
            return this;
        }

        /**
         * Sets the issuer DID targeted by this request.
         *
         * @param issuerDid the issuer DID
         * @return this builder
         */
        public Builder issuerDid(String issuerDid) {
            rec.issuerDid = issuerDid;
            return this;
        }

        /**
         * Sets the requested credential object identifiers.
         *
         * @param credentialIds list of credential object IDs
         * @return this builder
         */
        public Builder credentialIds(List<String> credentialIds) {
            rec.credentialIds = credentialIds == null ? List.of() : List.copyOf(credentialIds);
            return this;
        }

        /**
         * Sets the credential types associated with this request.
         *
         * @param credentialTypes list of credential types
         * @return this builder
         */
        public Builder credentialTypes(List<String> credentialTypes) {
            rec.credentialTypes = credentialTypes == null ? List.of() : List.copyOf(credentialTypes);
            return this;
        }

        /**
         * Sets the issuer status URL returned upon request submission.
         *
         * @param statusUrl the issuer status URL
         * @return this builder
         */
        public Builder statusUrl(String statusUrl) {
            rec.statusUrl = statusUrl;
            return this;
        }

        /**
         * Sets a human-readable description of the current issuance status.
         *
         * @param statusDescription status description text
         * @return this builder
         */
        public Builder statusDescription(String statusDescription) {
            rec.statusDescription = statusDescription;
            return this;
        }

        public Builder status(CredentialStatus status) {
            rec.status = status;
            return this;
        }

        public Builder rejectionReason(String rejectionReason) {
            rec.rejectionReason = rejectionReason;
            return this;
        }

        public Builder savedCount(Integer savedCount) {
            rec.savedCount = savedCount;
            return this;
        }

        public Builder createdAt(Instant createdAt) {
            rec.createdAt = createdAt;
            return this;
        }

        public Builder updatedAt(Instant updatedAt) {
            rec.updatedAt = updatedAt;
            return this;
        }

        public CredentialStatusRecord build() {
            // basic validation
            if (rec.participantContextId == null) {
                throw new ValidationException("CredentialStatusRecord - participantContextId is required");
            }
            if (rec.requestId == null || rec.requestId.isBlank()) {
                throw new ValidationException("CredentialStatusRecord - requestId is required");
            }
            if (rec.status == null) {
                rec.status = CredentialStatus.PENDING;
            }
            if (rec.credentialIds == null) {
                rec.credentialIds = List.of();
            }
            if (rec.credentialTypes == null) {
                rec.credentialTypes = List.of();
            }
            if (rec.createdAt == null) rec.createdAt = Instant.now();
            rec.updatedAt = Instant.now();
            return rec;
        }
    }
}

