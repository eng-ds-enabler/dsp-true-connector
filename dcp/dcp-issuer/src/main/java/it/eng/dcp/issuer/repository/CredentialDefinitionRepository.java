package it.eng.dcp.issuer.repository;

import it.eng.dcp.issuer.model.CredentialDefinition;
import it.eng.dcp.issuer.model.CredentialDefinitionStatus;
import org.springframework.data.repository.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Participant-scoped MongoDB repository for {@link CredentialDefinition} entities.
 */
public interface CredentialDefinitionRepository extends Repository<CredentialDefinition, String> {

    /**
     * Persists a credential definition.
     *
     * @param definition the credential definition to save
     * @return the saved credential definition
     */
    CredentialDefinition save(CredentialDefinition definition);

    /**
     * Finds all credential definitions for a participant context ordered newest first.
     *
     * @param participantContextId the participant context ID
     * @return credential definitions ordered by creation time descending
     */
    List<CredentialDefinition> findByParticipantContextIdOrderByCreatedAtDesc(String participantContextId);

    /**
     * Finds credential definitions for a participant context filtered by status ordered newest first.
     *
     * @param participantContextId the participant context ID
     * @param status the lifecycle status filter
     * @return matching credential definitions ordered by creation time descending
     */
    List<CredentialDefinition> findByParticipantContextIdAndStatusOrderByCreatedAtDesc(
            String participantContextId, CredentialDefinitionStatus status);

    /**
     * Finds a credential definition by ID within a participant context.
     *
     * @param participantContextId the participant context ID
     * @param id the credential definition ID
     * @return the matching definition if present
     */
    Optional<CredentialDefinition> findByParticipantContextIdAndId(String participantContextId, String id);

    /**
     * Checks whether a credential definition with the given ID exists within a participant context.
     *
     * @param participantContextId the participant context ID
     * @param id the credential definition ID
     * @return {@code true} if the definition exists
     */
    boolean existsByParticipantContextIdAndId(String participantContextId, String id);

    /**
     * Counts all credential definitions belonging to a participant context.
     *
     * @param participantContextId the participant context ID
     * @return total number of definitions
     */
    long countByParticipantContextId(String participantContextId);

    /**
     * Deletes a credential definition by ID within a participant context.
     *
     * @param participantContextId the participant context ID
     * @param id the credential definition ID
     */
    void deleteByParticipantContextIdAndId(String participantContextId, String id);
}
