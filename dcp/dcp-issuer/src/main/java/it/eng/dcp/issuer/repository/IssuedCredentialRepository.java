package it.eng.dcp.issuer.repository;

import it.eng.dcp.issuer.model.IssuedCredential;
import org.springframework.data.repository.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Participant-scoped MongoDB repository for {@link IssuedCredential} ledger entries.
 */
public interface IssuedCredentialRepository extends Repository<IssuedCredential, String> {

    /**
     * Persists an issued credential ledger entry.
     *
     * @param issuedCredential the record to save
     * @return the saved record
     */
    IssuedCredential save(IssuedCredential issuedCredential);

    /**
     * Persists multiple issued credential ledger entries.
     *
     * @param entities the records to save
     * @return the saved records
     */
    List<IssuedCredential> saveAll(Iterable<IssuedCredential> entities);

    /**
     * Counts all credentials issued from a given definition within a participant context.
     *
     * @param participantContextId the participant context ID
     * @param credentialDefinitionId the credential definition ID
     * @return total issued count
     */
    long countByParticipantContextIdAndCredentialDefinitionId(
            String participantContextId, String credentialDefinitionId);

    /**
     * Counts non-revoked credentials issued from a given definition within a participant context.
     *
     * @param participantContextId the participant context ID
     * @param credentialDefinitionId the credential definition ID
     * @return active (non-revoked) issued count
     */
    long countByParticipantContextIdAndCredentialDefinitionIdAndRevokedFalse(
            String participantContextId, String credentialDefinitionId);

    /**
     * Lists all credentials issued from a given definition ordered newest first.
     *
     * @param participantContextId the participant context ID
     * @param credentialDefinitionId the credential definition ID
     * @return issued credentials ordered by issuance time descending
     */
    List<IssuedCredential> findByParticipantContextIdAndCredentialDefinitionIdOrderByIssuedAtDesc(
            String participantContextId, String credentialDefinitionId);

    /**
     * Lists all non-revoked credentials issued from a given definition within a participant context.
     *
     * @param participantContextId the participant context ID
     * @param credentialDefinitionId the credential definition ID
     * @return active issued credentials
     */
    List<IssuedCredential> findByParticipantContextIdAndCredentialDefinitionIdAndRevokedFalse(
            String participantContextId, String credentialDefinitionId);

    /**
     * Finds an issued credential record by its status list ID and index within a participant context.
     *
     * @param participantContextId the participant context ID
     * @param statusListId the status list ID
     * @param statusListIndex the status list entry index
     * @return the matching issued credential if present
     */
    Optional<IssuedCredential> findByParticipantContextIdAndStatusListIdAndStatusListIndex(
            String participantContextId, String statusListId, Integer statusListIndex);
}
