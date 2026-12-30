package it.eng.tools.controller;

import java.util.List;

/**
 * Path constants for the DSP protocol endpoints.
 */
public final class ProtocolEndpoints {

    /**
     * DSP protocol path segments that follow the {@code /{tenantId}} prefix, for example
     * {@code /{tenantId}/negotiations/request}. They are reserved as tenant IDs and drive the protocol
     * security matcher and the tenant participant resolution of protocol requests.
     */
    public static final List<String> TENANT_PATH_SEGMENTS =
            List.of("connector", "catalog", "negotiations", "transfers", "consumer");

    private ProtocolEndpoints() {
    }
}
