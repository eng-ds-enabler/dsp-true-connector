package it.eng.dcp.issuer.service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import it.eng.dcp.issuer.model.ClaimRule;
import it.eng.dcp.issuer.model.CredentialDefinition;
import it.eng.dcp.issuer.model.CredentialDefinitionStatus;
import it.eng.dcp.issuer.repository.CredentialDefinitionRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Seeds MongoDB with initial {@link CredentialDefinition} documents on startup when the collection
 * is empty for the issuer's participant context.
 *
 * <p>Reads a JSON array from the configured seed resource (defaulting to
 * {@code classpath:initial-credential-definitions.json}). If the database already contains definitions
 * or the seed file does not exist, startup seeding is skipped cleanly.
 */
@Component
@Slf4j
public class CredentialDefinitionBootstrap implements ApplicationRunner {

    /** Default Spring resource location for the initial credential definitions JSON file. */
    public static final String DEFAULT_SEED_LOCATION = "classpath:initial-credential-definitions.json";

    private static final TypeReference<List<SeedEntry>> SEED_LIST_TYPE = new TypeReference<>() {
    };

    private final CredentialDefinitionRepository repository;
    private final IssuerIdentity issuerIdentity;
    private final ResourceLoader resourceLoader;
    private final ObjectMapper objectMapper;
    private final String seedLocation;

    /**
     * Creates the bootstrap runner.
     *
     * @param repository the credential definition repository
     * @param issuerIdentity the issuer participant identity
     * @param resourceLoader Spring resource loader used to locate the seed JSON file
     * @param objectMapper JSON mapper used to parse the seed file
     * @param seedLocation Spring resource location of the seed JSON file
     */
    public CredentialDefinitionBootstrap(
            CredentialDefinitionRepository repository,
            IssuerIdentity issuerIdentity,
            ResourceLoader resourceLoader,
            ObjectMapper objectMapper,
            @Value("${dcp.issuer.credential-definitions.seed-location:" + DEFAULT_SEED_LOCATION + "}")
            String seedLocation) {
        this.repository = repository;
        this.issuerIdentity = issuerIdentity;
        this.resourceLoader = resourceLoader;
        this.objectMapper = objectMapper;
        this.seedLocation = seedLocation;
    }

    /**
     * Executes startup seeding after the Spring context is ready.
     *
     * @param args incoming application arguments
     */
    @Override
    public void run(ApplicationArguments args) {
        seedIfEmpty();
    }

    /**
     * Seeds credential definitions from the configured JSON file if no definitions exist yet for the
     * issuer's participant context.
     *
     * @return the number of credential definitions inserted
     * @throws IllegalStateException if the seed file cannot be read or contains invalid/duplicate definitions
     */
    public int seedIfEmpty() {
        String participantContextId = issuerIdentity.participantContextId();
        long existingCount = repository.countByParticipantContextId(participantContextId);
        if (existingCount > 0) {
            log.info("Skipping credential definition seed for participant '{}': {} definition(s) already exist",
                    participantContextId, existingCount);
            return 0;
        }
        if (seedLocation == null || seedLocation.isBlank()) {
            log.info("No credential definition seed location configured; starting with empty collection");
            return 0;
        }

        Resource resource = resourceLoader.getResource(seedLocation);
        if (!resource.exists()) {
            log.info("Credential definition seed file not found at '{}'; skipping startup seed", seedLocation);
            return 0;
        }

        List<SeedEntry> entries = readSeedEntries(resource);
        if (entries.isEmpty()) {
            log.info("Credential definition seed file '{}' is empty; nothing to seed", seedLocation);
            return 0;
        }

        List<CredentialDefinition> definitions = buildValidatedDefinitions(entries, participantContextId);
        for (CredentialDefinition definition : definitions) {
            repository.save(definition);
        }
        log.info("Seeded {} credential definition(s) for participant '{}' from '{}'",
                definitions.size(), participantContextId, seedLocation);
        return definitions.size();
    }

    private List<SeedEntry> readSeedEntries(Resource resource) {
        try (InputStream inputStream = resource.getInputStream()) {
            List<SeedEntry> entries = objectMapper.readValue(inputStream, SEED_LIST_TYPE);
            return entries == null ? List.of() : entries;
        } catch (IOException ex) {
            throw new IllegalStateException(
                    "Failed to read credential definition seed file '" + seedLocation + "': " + ex.getMessage(), ex);
        }
    }

    private List<CredentialDefinition> buildValidatedDefinitions(
            List<SeedEntry> entries, String participantContextId) {
        Set<String> seenIds = new HashSet<>();
        List<CredentialDefinition> definitions = new ArrayList<>(entries.size());
        Instant now = Instant.now();

        for (SeedEntry entry : entries) {
            CredentialDefinitionStatus status = entry.status() == null
                    ? CredentialDefinitionStatus.ACTIVE
                    : entry.status();
            CredentialDefinition definition = CredentialDefinition.Builder.newInstance()
                    .id(entry.id())
                    .participantContextId(participantContextId)
                    .credentialType(entry.credentialType())
                    .credentialSchema(entry.credentialSchema())
                    .offerReason(entry.offerReason())
                    .bindingMethods(entry.bindingMethods())
                    .profile(entry.profile())
                    .issuancePolicy(entry.issuancePolicy())
                    .defaultClaims(entry.defaultClaims())
                    .claimRules(entry.claimRules())
                    .status(status)
                    .createdAt(now)
                    .updatedAt(now)
                    .activatedAt(status == CredentialDefinitionStatus.ACTIVE ? now : null)
                    .build();

            if (!seenIds.add(definition.getId())) {
                throw new IllegalStateException(
                        "Duplicate credential definition ID in seed file '" + seedLocation + "': "
                                + definition.getId());
            }
            definitions.add(definition);
        }
        return definitions;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record SeedEntry(
            String id,
            String credentialType,
            String credentialSchema,
            String offerReason,
            List<String> bindingMethods,
            String profile,
            Map<String, Object> issuancePolicy,
            Map<String, Object> defaultClaims,
            List<ClaimRule> claimRules,
            CredentialDefinitionStatus status) {
    }
}
