package it.eng.dcp.holder.repository;

import it.eng.dcp.holder.model.VerifiableCredential;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface VerifiableCredentialRepository extends MongoRepository<VerifiableCredential, String> {

    /**
     * Finds the credentials of one holder with any of the given types.
     *
     * @param participantContextId the owning participant
     * @param holderDids the written forms of the DID of the holder that owns the credentials
     * @param types the credential types
     * @return the matching credentials of the holder
     */
    List<VerifiableCredential> findByParticipantContextIdAndHolderDidInAndCredentialTypeIn(
            String participantContextId, Collection<String> holderDids, List<String> types);

    /**
     * Finds the credentials of one holder with any of the given IDs.
     *
     * @param participantContextId the owning participant
     * @param holderDids the written forms of the DID of the holder that owns the credentials
     * @param ids the credential IDs
     * @return the matching credentials of the holder
     */
    List<VerifiableCredential> findByParticipantContextIdAndHolderDidInAndIdIn(
            String participantContextId, Collection<String> holderDids, List<String> ids);

    /**
     * Finds all credentials owned by a participant ordered newest first.
     *
     * @param participantContextId the owning participant
     * @return credentials ordered by issuance date descending
     */
    List<VerifiableCredential> findByParticipantContextIdOrderByIssuanceDateDesc(String participantContextId);

    /**
     * Finds credentials of a given type owned by a participant ordered newest first.
     *
     * @param participantContextId the owning participant
     * @param credentialType the credential type to filter by
     * @return matching credentials ordered by issuance date descending
     */
    List<VerifiableCredential> findByParticipantContextIdAndCredentialTypeOrderByIssuanceDateDesc(
            String participantContextId, String credentialType);

    /**
     * Finds a single credential by ID scoped to its owning participant.
     *
     * @param participantContextId the owning participant
     * @param id the credential ID
     * @return matching credential if owned by the participant
     */
    Optional<VerifiableCredential> findByParticipantContextIdAndId(String participantContextId, String id);

}
