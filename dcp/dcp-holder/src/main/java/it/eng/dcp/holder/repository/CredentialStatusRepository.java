package it.eng.dcp.holder.repository;

import it.eng.dcp.common.model.CredentialStatus;
import it.eng.dcp.holder.model.CredentialStatusRecord;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * MongoDB repository for holder-side {@link CredentialStatusRecord} documents.
 */
@Repository
public interface CredentialStatusRepository extends MongoRepository<CredentialStatusRecord, String> {

    /**
     * Finds a status record by owning participant and request ID.
     *
     * @param participantContextId the owning participant context identifier
     * @param requestId the issuance request identifier
     * @return matching status record if present
     */
    Optional<CredentialStatusRecord> findByParticipantContextIdAndRequestId(
            String participantContextId, String requestId);

    /**
     * Finds a status record by owning participant and holder PID.
     *
     * @param participantContextId the owning participant context identifier
     * @param holderPid the holder process identifier
     * @return matching status record if present
     */
    Optional<CredentialStatusRecord> findByParticipantContextIdAndHolderPid(
            String participantContextId, String holderPid);

    /**
     * Finds a status record by owning participant and document ID.
     *
     * @param participantContextId the owning participant context identifier
     * @param id the document identifier
     * @return matching status record if present
     */
    Optional<CredentialStatusRecord> findByParticipantContextIdAndId(
            String participantContextId, String id);

    /**
     * Lists all status records owned by a participant ordered newest first.
     *
     * @param participantContextId the owning participant context identifier
     * @return status records ordered by creation time descending
     */
    List<CredentialStatusRecord> findByParticipantContextIdOrderByCreatedAtDesc(
            String participantContextId);

    /**
     * Lists status records owned by a participant filtered by status, ordered newest first.
     *
     * @param participantContextId the owning participant context identifier
     * @param status the credential issuance status filter
     * @return matching status records ordered by creation time descending
     */
    List<CredentialStatusRecord> findByParticipantContextIdAndStatusOrderByCreatedAtDesc(
            String participantContextId, CredentialStatus status);
}

