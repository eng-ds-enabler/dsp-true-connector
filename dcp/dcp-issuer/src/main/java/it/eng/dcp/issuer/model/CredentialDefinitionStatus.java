package it.eng.dcp.issuer.model;

/**
 * Lifecycle status of an issuer {@link CredentialDefinition}.
 */
public enum CredentialDefinitionStatus {

    /** Saved for configuration; excluded from issuer metadata and issuance. */
    DRAFT,

    /** Published in issuer metadata and eligible for credential issuance. */
    ACTIVE,

    /** Permanently retired; excluded from metadata and issuance with issued credentials revoked. */
    REVOKED
}
