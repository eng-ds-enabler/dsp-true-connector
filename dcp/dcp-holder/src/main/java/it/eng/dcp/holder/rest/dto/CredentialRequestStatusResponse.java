package it.eng.dcp.holder.rest.dto;

import it.eng.dcp.common.model.CredentialStatus;

import java.time.Instant;
import java.util.List;

/**
 * Response DTO representing the tracked status of a holder credential request.
 *
 * @param id                The MongoDB document identifier of the status record.
 * @param requestId         The unique credential request identifier.
 * @param holderPid         The holder-side process identifier.
 * @param issuerPid         The issuer-side process identifier, when available.
 * @param issuerDid         The target issuer DID.
 * @param credentialIds     The requested credential object identifiers.
 * @param credentialTypes   The requested credential types, when known.
 * @param status            The current lifecycle status of the request.
 * @param statusDescription Human-readable summary of the current status.
 * @param rejectionReason   Rejection reason supplied by the issuer, if rejected.
 * @param savedCount        Number of issued credentials stored in the holder wallet.
 * @param createdAt         Timestamp when the status record was created.
 * @param updatedAt         Timestamp when the status record was last updated.
 */
public record CredentialRequestStatusResponse(
        String id,
        String requestId,
        String holderPid,
        String issuerPid,
        String issuerDid,
        List<String> credentialIds,
        List<String> credentialTypes,
        CredentialStatus status,
        String statusDescription,
        String rejectionReason,
        int savedCount,
        Instant createdAt,
        Instant updatedAt) {
}
