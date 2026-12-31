package it.eng.dcp.holder.rest.dto;

import java.util.List;

/**
 * Request payload for submitting a DCP credential issuance request to an issuer.
 *
 * @param credentialIds The list of credential object identifiers from issuer metadata to request.
 * @param issuerDid     Optional trusted issuer DID override; uses the configured default issuer when omitted.
 */
public record CreateCredentialRequestPayload(
        List<String> credentialIds,
        String issuerDid) {
}
