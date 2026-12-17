package it.eng.dcp.common.service.audit;

import it.eng.dcp.common.audit.DcpAuditEvent;
import it.eng.dcp.common.audit.DcpAuditEventType;
import it.eng.dcp.common.audit.DcpAuditProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * Service that wraps Spring's {@link ApplicationEventPublisher} to publish
 * {@link DcpAuditEvent} instances.
 *
 * <p>Callers provide all context explicitly (participant context ID, source module,
 * holder DID, issuer DID, etc.) because the DCP modules do not maintain a per-request
 * context service analogous to the connector's {@code RequestInfoService}. The
 * participant context ID is stored in the event before it is dispatched to the
 * asynchronous {@link DcpAuditEventListener}, so the persisted event is attributed to
 * its participant without relying on thread-local state.
 *
 * <p>Publishing is skipped entirely when {@code dcp.audit.enabled=false}, so no
 * events reach the listener and no MongoDB writes occur.
 *
 * <p>Usage example:
 * <pre>{@code
 * auditPublisher.publishEvent(
 *     participant.id(),
 *     DcpAuditEventType.CREDENTIAL_SAVED,
 *     "MembershipCredential saved for holder",
 *     "holder",
 *     holderDid,
 *     issuerDid,
 *     List.of("MembershipCredential"),
 *     req.getIssuerPid(),
 *     Map.of("format", "jwt")
 * );
 * }</pre>
 */
@Service
@Slf4j
public class DcpAuditEventPublisher {

    private final ApplicationEventPublisher applicationEventPublisher;
    private final DcpAuditProperties auditProperties;

    public DcpAuditEventPublisher(ApplicationEventPublisher applicationEventPublisher,
                                  DcpAuditProperties auditProperties) {
        this.applicationEventPublisher = applicationEventPublisher;
        this.auditProperties = auditProperties;
    }

    /**
     * Constructs and publishes a {@link DcpAuditEvent} with the supplied parameters.
     *
     * <p>An event without a participant context ID is not published; the failure is logged.
     *
     * @param participantContextId the participant context the event is attributed to (must not be {@code null})
     * @param eventType       the DCP event type (must not be {@code null})
     * @param description     human-readable description of what happened
     * @param source          originating module: {@code "issuer"}, {@code "holder"}, or {@code "verifier"}
     * @param holderDid       DID of the holder involved (may be {@code null})
     * @param issuerDid       DID of the issuer involved (may be {@code null})
     * @param credentialTypes credential type IDs involved (may be {@code null})
     * @param requestId       correlation ID mapping to issuerPid / holderPid (may be {@code null})
     * @param details         additional key/value data (may be {@code null})
     */
    public void publishEvent(String participantContextId,
                             DcpAuditEventType eventType,
                             String description,
                             String source,
                             String holderDid,
                             String issuerDid,
                             List<String> credentialTypes,
                             String requestId,
                             Map<String, Object> details) {
        if (!auditProperties.isEnabled()) {
            log.trace("DCP audit is disabled — skipping event type={}", eventType);
            return;
        }
        try {
            DcpAuditEvent event = DcpAuditEvent.Builder.newInstance()
                    .participantContextId(participantContextId)
                    .eventType(eventType)
                    .description(description)
                    .source(source)
                    .holderDid(holderDid)
                    .issuerDid(issuerDid)
                    .credentialTypes(credentialTypes)
                    .requestId(requestId)
                    .details(details)
                    .build();
            applicationEventPublisher.publishEvent(event);
        } catch (Exception e) {
            log.error("Failed to publish DCP audit event type={}: {}", eventType, e.getMessage(), e);
        }
    }

    /**
     * Publishes an already-constructed {@link DcpAuditEvent} directly.
     *
     * @param event the audit event to publish
     */
    public void publishEvent(DcpAuditEvent event) {
        if (!auditProperties.isEnabled()) {
            log.trace("DCP audit is disabled — skipping event type={}", event.getEventType());
            return;
        }
        try {
            applicationEventPublisher.publishEvent(event);
        } catch (Exception e) {
            log.error("Failed to publish DCP audit event type={}: {}", event.getEventType(), e.getMessage(), e);
        }
    }
}

