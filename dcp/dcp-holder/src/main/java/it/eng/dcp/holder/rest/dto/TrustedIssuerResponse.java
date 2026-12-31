package it.eng.dcp.holder.rest.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * Response DTO describing a trusted credential issuer configured for the holder.
 *
 * @param issuerDid       The issuer DID.
 * @param credentialTypes The credential types this issuer is trusted to issue.
 * @param isDefault       Whether this issuer is the configured default issuer.
 */
public record TrustedIssuerResponse(
        String issuerDid,
        List<String> credentialTypes,
        @JsonProperty("isDefault") boolean isDefault) {
}
