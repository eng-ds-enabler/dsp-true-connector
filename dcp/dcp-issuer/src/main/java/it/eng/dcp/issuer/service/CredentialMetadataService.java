package it.eng.dcp.issuer.service;

import it.eng.dcp.common.model.IssuerMetadata;
import it.eng.dcp.issuer.config.IssuerProperties;
import it.eng.dcp.issuer.model.CredentialDefinition;
import it.eng.dcp.issuer.model.CredentialDefinitionStatus;
import it.eng.dcp.issuer.repository.CredentialDefinitionRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Service for generating DCP {@link IssuerMetadata} from active MongoDB {@link CredentialDefinition}s.
 */
@Service
@Slf4j
public class CredentialMetadataService {

    private static final String DEFAULT_ISSUER_DID = "did:web:issuer-url";

    private final IssuerProperties issuerProperties;
    private final IssuerIdentity issuerIdentity;
    private final CredentialDefinitionRepository credentialDefinitionRepository;

    /**
     * Creates the metadata service.
     *
     * @param issuerProperties the issuer properties providing the configured issuer DID
     * @param issuerIdentity the issuer participant identity
     * @param credentialDefinitionRepository repository storing credential definitions
     */
    @Autowired
    public CredentialMetadataService(IssuerProperties issuerProperties,
                                     IssuerIdentity issuerIdentity,
                                     CredentialDefinitionRepository credentialDefinitionRepository) {
        this.issuerProperties = issuerProperties;
        this.issuerIdentity = issuerIdentity;
        this.credentialDefinitionRepository = credentialDefinitionRepository;
    }

    /**
     * Builds {@link IssuerMetadata} from all {@link CredentialDefinitionStatus#ACTIVE} definitions
     * belonging to the issuer's participant context.
     *
     * @return {@link IssuerMetadata} with active supported credentials
     */
    public IssuerMetadata buildIssuerMetadata() {
        String issuerDid = issuerProperties.getConnectorDid();
        if (issuerDid == null || issuerDid.isBlank()) {
            issuerDid = DEFAULT_ISSUER_DID;
            log.warn("No issuer DID configured, using default: {}", issuerDid);
        }

        String participantContextId = issuerIdentity.participantContextId();
        List<CredentialDefinition> activeDefinitions = credentialDefinitionRepository
                .findByParticipantContextIdAndStatusOrderByCreatedAtDesc(
                        participantContextId, CredentialDefinitionStatus.ACTIVE);

        List<IssuerMetadata.CredentialObject> credentialObjects = activeDefinitions.stream()
                .map(CredentialDefinition::toCredentialObject)
                .toList();

        if (credentialObjects.isEmpty()) {
            log.warn("Issuer metadata has no active supported credentials for participant '{}'", participantContextId);
        } else {
            log.info("Built issuer metadata with {} active credential definition(s)", credentialObjects.size());
        }

        return IssuerMetadata.Builder.newInstance()
                .issuer(issuerDid)
                .credentialsSupported(credentialObjects)
                .build();
    }
}

