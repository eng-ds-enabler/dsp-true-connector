package it.eng.dcp.common.exception;

import java.io.IOException;

/**
 * Indicates that a DCP response exceeded its configured size limit.
 */
public class DcpResponseTooLargeException extends IOException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates an exception for an oversized DCP response.
     *
     * @param url the response URL
     * @param maxBytes the maximum permitted response size
     */
    public DcpResponseTooLargeException(String url, int maxBytes) {
        super("DCP response from " + url + " exceeds the maximum size of " + maxBytes + " bytes");
    }
}
