package it.eng.dcp.issuer.service;

/**
 * Thrown when a credential definition operation violates a uniqueness, lifecycle, or post-issuance guard
 * and should be mapped to HTTP {@code 409 Conflict}.
 */
public class CredentialDefinitionConflictException extends RuntimeException {

    /**
     * Creates a conflict exception with a safe, user-facing explanation.
     *
     * @param message the conflict reason
     */
    public CredentialDefinitionConflictException(String message) {
        super(message);
    }
}
