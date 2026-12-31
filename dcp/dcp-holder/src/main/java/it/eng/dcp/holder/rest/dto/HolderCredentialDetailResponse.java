package it.eng.dcp.holder.rest.dto;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.Map;

/**
 * Detailed response DTO for a single verifiable credential in the holder wallet, including decoded claims.
 *
 * @param id                    The wallet credential identifier.
 * @param credentialType        The credential type.
 * @param profileId             The DCP credential profile identifier.
 * @param issuerDid             The issuer DID.
 * @param holderDid             The holder DID.
 * @param issuanceDate          Timestamp when the credential was issued.
 * @param expirationDate        Timestamp when the credential expires, if applicable.
 * @param expired               Whether the credential is currently expired.
 * @param revoked               Live revocation result, or {@code null} if not checked or unavailable.
 * @param revocationCheckStatus Revocation check outcome ({@code NOT_CHECKED}, {@code VALID}, {@code REVOKED},
 *                              or {@code UNAVAILABLE}).
 * @param claims                Decoded {@code credentialSubject} claims.
 * @param credentialStatus      Raw {@code credentialStatus} metadata node, if present.
 */
public record HolderCredentialDetailResponse(
        String id,
        String credentialType,
        String profileId,
        String issuerDid,
        String holderDid,
        Instant issuanceDate,
        Instant expirationDate,
        boolean expired,
        Boolean revoked,
        String revocationCheckStatus,
        Map<String, Object> claims,
        JsonNode credentialStatus) {
}
