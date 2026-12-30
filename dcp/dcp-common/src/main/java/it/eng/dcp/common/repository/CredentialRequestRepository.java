package it.eng.dcp.common.repository;

import it.eng.dcp.common.model.CredentialRequest;
import it.eng.dcp.common.model.CredentialStatus;
import org.springframework.data.repository.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Repository for managing CredentialRequest entities in MongoDB.
 */
public interface CredentialRequestRepository extends Repository<CredentialRequest, String>, CredentialRequestWriter {

    /**
     * Finds all issuer requests within one participant context ordered newest first.
     *
     * @param participantContextId the participant context ID
     * @return requests ordered by creation time descending
     */
    List<CredentialRequest> findByParticipantContextIdOrderByCreatedAtDesc(String participantContextId);

    /**
     * Finds issuer requests within one participant context matching a status ordered newest first.
     *
     * @param participantContextId the participant context ID
     * @param status the request status filter
     * @return matching requests ordered by creation time descending
     */
    List<CredentialRequest> findByParticipantContextIdAndStatusOrderByCreatedAtDesc(
            String participantContextId, CredentialStatus status);

    /**
     * Finds an issuer request within one participant context.
     *
     * @param participantContextId the participant context ID
     * @param issuerPid the issuer PID
     * @return the request if present
     */
    Optional<CredentialRequest> findByParticipantContextIdAndIssuerPid(String participantContextId, String issuerPid);

    /**
     * Finds a holder request within one participant context.
     *
     * @param participantContextId the participant context ID
     * @param holderPid the holder PID
     * @return the request if present
     */
    Optional<CredentialRequest> findByParticipantContextIdAndHolderPid(String participantContextId, String holderPid);

    /**
     * Counts credential requests in the given statuses that reference a specific credential definition ID.
     *
     * @param participantContextId the participant context ID
     * @param credentialId the credential object ID
     * @param statuses the request statuses to match (for example PENDING and RECEIVED)
     * @return number of matching requests
     */
    long countByParticipantContextIdAndCredentialIdsContainingAndStatusIn(
            String participantContextId, String credentialId, Collection<CredentialStatus> statuses);
}

