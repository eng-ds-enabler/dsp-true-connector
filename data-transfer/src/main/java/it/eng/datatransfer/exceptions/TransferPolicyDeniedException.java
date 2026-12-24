package it.eng.datatransfer.exceptions;

/**
 * Thrown when policy evaluation explicitly denies a data transfer.
 *
 * <p>Distinguished from generic {@link DataTransferAPIException} service or transport failures
 * so callers (such as automatic transfer retry loops) terminate immediately rather than retrying.
 */
public class TransferPolicyDeniedException extends DataTransferAPIException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates a new exception with the given denial message.
     *
     * @param message human-readable reason for the policy denial
     */
    public TransferPolicyDeniedException(String message) {
        super(message);
    }
}
