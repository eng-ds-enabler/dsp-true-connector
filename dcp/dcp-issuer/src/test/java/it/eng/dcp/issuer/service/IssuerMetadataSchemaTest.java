package it.eng.dcp.issuer.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SchemaValidatorsConfig;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;
import it.eng.dcp.common.model.IssuerMetadata;
import it.eng.dcp.issuer.config.IssuerProperties;
import it.eng.dcp.issuer.model.CredentialDefinition;
import it.eng.dcp.issuer.model.CredentialDefinitionStatus;
import it.eng.dcp.issuer.repository.CredentialDefinitionRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.ResourceLoader;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Validates the issuer metadata response against the published DCP v1.0 IssuerMetadata JSON Schema.
 *
 * <p>The published schemas and the schemas they reference are copied to {@code src/test/resources/dcp-schemas}
 * so the test runs without network access. JSON Schema 2019-09 treats {@code format} as an annotation, so
 * format assertions stay off (see the gap inventory note on {@code CredentialObject.id}).
 */
class IssuerMetadataSchemaTest {

    private static final String ISSUER_METADATA_SCHEMA =
            "https://w3id.org/dspace-dcp/v1.0/issuance/issuer-metadata-schema.json";

    private final ObjectMapper mapper = new ObjectMapper();

    private static JsonSchema issuerMetadataSchema() {
        JsonSchemaFactory factory = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V201909,
                builder -> builder.schemaMappers(mappers -> mappers
                        .mapPrefix("https://w3id.org/dspace-dcp/v1.0/issuance/", "classpath:dcp-schemas/")
                        .mapPrefix("https://w3id.org/dspace-dcp/v1.0/common/", "classpath:dcp-schemas/")
                        .mapPrefix("https://identity.foundation/presentation-exchange/schemas/",
                                "classpath:dcp-schemas/")
                        .mapPrefix("https://identity.foundation/claim-format-registry/schemas/"
                                        + "presentation-definition-claim-format-designations.json",
                                "classpath:dcp-schemas/pd-claim-format.json")));
        SchemaValidatorsConfig config = SchemaValidatorsConfig.builder().formatAssertionsEnabled(false).build();
        return factory.getSchema(SchemaLocation.of(ISSUER_METADATA_SCHEMA), config);
    }

    private static CredentialMetadataService serviceFor(List<CredentialDefinition> activeDefinitions) {
        IssuerProperties issuerProperties = mock(IssuerProperties.class);
        when(issuerProperties.getConnectorDid()).thenReturn("did:web:localhost%3A8084:issuer");
        IssuerIdentity issuerIdentity = mock(IssuerIdentity.class);
        when(issuerIdentity.participantContextId()).thenReturn("default");
        CredentialDefinitionRepository repository = mock(CredentialDefinitionRepository.class);
        when(repository.findByParticipantContextIdAndStatusOrderByCreatedAtDesc(
                "default", CredentialDefinitionStatus.ACTIVE)).thenReturn(activeDefinitions);
        return new CredentialMetadataService(issuerProperties, issuerIdentity, repository);
    }

    private Set<ValidationMessage> validate(IssuerMetadata metadata) throws Exception {
        JsonNode json = mapper.readTree(mapper.writeValueAsString(metadata));
        return issuerMetadataSchema().validate(json);
    }

    @Test
    @DisplayName("Metadata built from shipped initial-credential-definitions.json passes the published schema")
    void shippedSeedDefinitionsAreSchemaValid() throws Exception {
        CredentialDefinitionRepository seedRepo = mock(CredentialDefinitionRepository.class);
        List<CredentialDefinition> seeded = new ArrayList<>();
        when(seedRepo.countByParticipantContextId("default")).thenReturn(0L);
        when(seedRepo.save(any(CredentialDefinition.class))).thenAnswer(inv -> {
            CredentialDefinition def = inv.getArgument(0);
            seeded.add(def);
            return def;
        });
        IssuerIdentity identity = mock(IssuerIdentity.class);
        when(identity.participantContextId()).thenReturn("default");
        ResourceLoader loader = mock(ResourceLoader.class);
        when(loader.getResource("classpath:initial-credential-definitions.json"))
                .thenReturn(new ClassPathResource("initial-credential-definitions.json"));

        new CredentialDefinitionBootstrap(
                seedRepo, identity, loader, mapper, "classpath:initial-credential-definitions.json").seedIfEmpty();

        List<CredentialDefinition> active = seeded.stream()
                .filter(d -> d.getStatus() == CredentialDefinitionStatus.ACTIVE)
                .toList();
        IssuerMetadata metadata = serviceFor(active).buildIssuerMetadata();
        Set<ValidationMessage> errors = validate(metadata);

        assertFalse(metadata.getCredentialsSupported().isEmpty(), "Seed file defines no active credentials");
        assertTrue(errors.isEmpty(), () -> "Schema violations: " + errors);
    }

    @Test
    @DisplayName("Metadata with no supported credentials is valid against the published schema")
    void emptyConfigurationIsSchemaValid() throws Exception {
        Set<ValidationMessage> errors = validate(serviceFor(List.of()).buildIssuerMetadata());

        assertTrue(errors.isEmpty(), () -> "Schema violations: " + errors);
    }

    @Test
    @DisplayName("An entry without offerReason violates the published schema")
    void entryWithoutOfferReasonIsSchemaInvalid() throws Exception {
        IssuerMetadata.CredentialObject entry = IssuerMetadata.CredentialObject.Builder.newInstance()
                .id("urn:uuid:550e8400-e29b-41d4-a716-446655440099")
                .credentialType("MembershipCredential")
                .credentialSchema("https://example.com/schemas/membership.json")
                .bindingMethods(List.of("did:web"))
                .profile("vc20-bssl/jwt")
                .build();
        IssuerMetadata metadata = IssuerMetadata.Builder.newInstance()
                .issuer("did:web:localhost%3A8084:issuer")
                .credentialsSupported(List.of(entry))
                .build();

        Set<ValidationMessage> errors = validate(metadata);

        assertTrue(errors.stream().anyMatch(e -> e.getMessage().contains("offerReason")), () -> "Got: " + errors);
    }
}
