package it.eng.dcp.holder.rest.dto;

import java.time.Instant;

/**
 * Summary response DTO for a verifiable credential stored in the holder wallet.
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
 */
public record HolderCredentialResponse(
        String id,
        String credentialType,
        String profileId,
        String issuerDid,
        String holderDid,
        Instant issuanceDate,
        Instant expirationDate,
        boolean expired,
        Boolean revoked,
        String revocationCheckStatus) {
}
