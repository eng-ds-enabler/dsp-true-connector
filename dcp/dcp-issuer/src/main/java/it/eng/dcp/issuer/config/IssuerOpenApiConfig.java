package it.eng.dcp.issuer.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import io.swagger.v3.oas.models.tags.Tag;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.info.BuildProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Configures property-gated OpenAPI documentation for DCP Issuer endpoints.
 */
@Configuration
@ConditionalOnProperty(prefix = "springdoc.swagger-ui", name = "enabled", havingValue = "true")
public class IssuerOpenApiConfig {

    private static final String BASIC_AUTH_SCHEME = "basicAuth";
    private static final String BEARER_AUTH_SCHEME = "bearerAuth";

    private static final Map<String, Integer> TAG_PRIORITIES = Map.of(
            "Issuer Administration", 0,
            "Key Management", 1,
            "DCP Issuer Protocol", 2,
            "Status Lists", 3,
            "DID Documents", 4);

    /**
     * Creates OpenAPI metadata, server configuration, and the HTTP Basic and Bearer security schemes.
     *
     * @param buildPropertiesProvider optional Maven build metadata
     * @param serverUrl the server URL displayed in the API documentation
     * @return the configured OpenAPI document
     */
    @Bean
    public OpenAPI issuerOpenApiInfo(
            final ObjectProvider<BuildProperties> buildPropertiesProvider,
            @Value("${dcp.base-url:/}") final String serverUrl) {
        BuildProperties buildProperties = buildPropertiesProvider.getIfAvailable();
        String version = buildProperties != null ? buildProperties.getVersion() : "dev";
        return new OpenAPI()
                .info(new Info()
                        .title("DCP Issuer API")
                        .version(version)
                        .description("""
                                Standalone Decentralized Claims Protocol (DCP v1.0) Verifiable Credentials Issuer API. \
                                Administration endpoints under `/api/issuer/**` require HTTP Basic authentication \
                                (`basicAuth`) with a configured `dcp.admin.users` account holding the \
                                `DCP_ISSUER_ADMIN` authority. DCP protocol endpoints under `/issuer/**` require a \
                                Self-Issued ID Token (`bearerAuth`), while DID documents and status list credentials \
                                are public.
                                """))
                .components(new Components()
                        .addSecuritySchemes(BASIC_AUTH_SCHEME, new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("basic"))
                        .addSecuritySchemes(BEARER_AUTH_SCHEME, new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")))
                .addServersItem(new Server().url(serverUrl));
    }

    /**
     * Creates the OpenAPI group for Issuer administration endpoints under {@code /api/issuer/**}.
     *
     * @param openApiDocsCustomizer the YAML-backed operation customizer
     * @return the Issuer administration API group
     */
    @Bean
    public GroupedOpenApi issuerAdminApiGroup(final IssuerOpenApiDocsCustomizer openApiDocsCustomizer) {
        return GroupedOpenApi.builder()
                .group("issuer-admin-api")
                .pathsToMatch("/api/issuer/**")
                .addOpenApiMethodFilter(openApiDocsCustomizer)
                .addOperationCustomizer(openApiDocsCustomizer)
                .addOpenApiCustomizer(adminSecurityRequirementCustomizer())
                .addOpenApiCustomizer(tagOrderingCustomizer())
                .build();
    }

    /**
     * Creates the OpenAPI group for DCP Issuer protocol, status list, and DID document endpoints.
     *
     * @param openApiDocsCustomizer the YAML-backed operation customizer
     * @param issuerBasePath configured base path for issuer protocol endpoints
     * @return the DCP protocol API group
     */
    @Bean
    public GroupedOpenApi dcpProtocolGroup(
            final IssuerOpenApiDocsCustomizer openApiDocsCustomizer,
            @Value("${dcp.base-path.issuer:issuer}") final String issuerBasePath) {
        String normalizedBasePath = "/" + issuerBasePath.replaceAll("^/+|/+$", "");
        return GroupedOpenApi.builder()
                .group("dcp-protocol")
                .pathsToMatch(normalizedBasePath + "/**", "/.well-known/did.json")
                .addOpenApiMethodFilter(openApiDocsCustomizer)
                .addOperationCustomizer(openApiDocsCustomizer)
                .addOpenApiCustomizer(protocolSecurityRequirementCustomizer(normalizedBasePath))
                .addOpenApiCustomizer(tagOrderingCustomizer())
                .build();
    }

    /**
     * Creates the YAML-backed operation and schema customizer.
     *
     * @param docsLoader the loader for OpenAPI YAML documentation resources
     * @param handlerMapping the registry of Spring MVC handlers
     * @return the OpenAPI documentation customizer
     */
    @Bean
    public IssuerOpenApiDocsCustomizer issuerOpenApiDocsCustomizer(
            final IssuerOpenApiDocsLoader docsLoader,
            @Qualifier("requestMappingHandlerMapping") final RequestMappingHandlerMapping handlerMapping) {
        return new IssuerOpenApiDocsCustomizer(docsLoader, handlerMapping);
    }

    /**
     * Adds HTTP Basic authentication requirements to all Issuer administration operations.
     *
     * @return the OpenAPI security customizer for administration routes
     */
    @Bean
    public OpenApiCustomizer adminSecurityRequirementCustomizer() {
        return openApi -> {
            if (openApi.getPaths() != null) {
                openApi.getPaths().values().forEach(pathItem -> pathItem.readOperations().forEach(operation ->
                        operation.addSecurityItem(new SecurityRequirement().addList(BASIC_AUTH_SCHEME))));
            }
        };
    }

    /**
     * Adds Bearer Self-Issued ID Token requirements to protected DCP protocol operations, leaving DID documents and
     * status list endpoints public.
     *
     * @param normalizedBasePath the normalized issuer base path (for example {@code /issuer})
     * @return the OpenAPI security customizer for protocol routes
     */
    public OpenApiCustomizer protocolSecurityRequirementCustomizer(final String normalizedBasePath) {
        String statusPrefix = normalizedBasePath + "/status/";
        return openApi -> {
            if (openApi.getPaths() != null) {
                openApi.getPaths().forEach((path, pathItem) -> {
                    boolean isPublicPath = path.endsWith("/did.json") || path.startsWith(statusPrefix);
                    if (!isPublicPath) {
                        pathItem.readOperations().forEach(operation ->
                                operation.addSecurityItem(new SecurityRequirement().addList(BEARER_AUTH_SCHEME)));
                    }
                });
            }
        };
    }

    /**
     * Orders known Issuer tags ahead of any other tags.
     *
     * @return the OpenAPI tag-ordering customizer
     */
    @Bean
    public OpenApiCustomizer tagOrderingCustomizer() {
        return openApi -> {
            List<Tag> tags = openApi.getTags();
            if (tags != null) {
                tags.sort(Comparator
                        .comparingInt((Tag tag) -> TAG_PRIORITIES.getOrDefault(tag.getName(), Integer.MAX_VALUE))
                        .thenComparing(Tag::getName, String.CASE_INSENSITIVE_ORDER));
            }
        };
    }
}
