package it.eng.dcp.common.repository;

import it.eng.dcp.common.audit.DcpAuditEvent;
import it.eng.dcp.common.audit.DcpAuditEventType;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * Spring Data MongoDB repository for {@link DcpAuditEvent} documents.
 *
 * <p>This is the primary persistence mechanism for audit events when the default
 * collection ({@value DcpAuditEvent#DEFAULT_COLLECTION}) is in use.
 * {@link it.eng.dcp.common.service.audit.DcpAuditEventListener} falls back to
 * {@code MongoTemplate.save(entity, collectionName)} only when a custom collection
 * is configured via {@code dcp.audit.collection-name}.
 */
@Repository
public interface DcpAuditEventRepository extends MongoRepository<DcpAuditEvent, String> {

    /**
     * Lists audit events attributed to a participant context ordered newest first.
     *
     * @param participantContextId the owning participant context identifier
     * @return audit events ordered by timestamp descending
     */
    List<DcpAuditEvent> findByParticipantContextIdOrderByTimestampDesc(String participantContextId);

    /**
     * Lists audit events attributed to a participant context matching a specific event type ordered newest first.
     *
     * @param participantContextId the owning participant context identifier
     * @param eventType the audit event type filter
     * @return matching audit events ordered by timestamp descending
     */
    List<DcpAuditEvent> findByParticipantContextIdAndEventTypeOrderByTimestampDesc(
            String participantContextId, DcpAuditEventType eventType);
}
