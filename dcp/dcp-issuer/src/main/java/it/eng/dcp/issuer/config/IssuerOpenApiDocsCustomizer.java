package it.eng.dcp.issuer.config;

import io.swagger.v3.core.util.Json;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.tags.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springdoc.core.customizers.GlobalOpenApiCustomizer;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springdoc.core.filters.OpenApiMethodFilter;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Applies Issuer OpenAPI YAML documentation resources to generated operations, tags, and schemas.
 */
public final class IssuerOpenApiDocsCustomizer
        implements OperationCustomizer, GlobalOpenApiCustomizer, OpenApiMethodFilter {

    private static final Logger LOGGER = LoggerFactory.getLogger(IssuerOpenApiDocsCustomizer.class);

    private final IssuerOpenApiDocs documentation;
    private final RequestMappingHandlerMapping handlerMapping;

    /**
     * Loads OpenAPI documentation for Issuer handlers.
     *
     * @param docsLoader the loader for YAML documentation resources
     * @param handlerMapping the registry of Spring MVC handlers and their paths
     */
    public IssuerOpenApiDocsCustomizer(
            final IssuerOpenApiDocsLoader docsLoader,
            final RequestMappingHandlerMapping handlerMapping) {
        this(docsLoader.load(), handlerMapping);
    }

    IssuerOpenApiDocsCustomizer(
            final IssuerOpenApiDocs documentation,
            final RequestMappingHandlerMapping handlerMapping) {
        this.documentation = documentation;
        this.handlerMapping = handlerMapping;
    }

    /**
     * Includes only handler methods with matching YAML documentation.
     *
     * @param method the Spring MVC method to evaluate
     * @return whether the method has a matching documentation entry
     */
    @Override
    public boolean isMethodToInclude(final Method method) {
        return handlerMapping.getHandlerMethods().values().stream()
                .filter(handlerMethod -> handlerMethod.getMethod().equals(method))
                .anyMatch(handlerMethod -> findOperationDocs(handlerMethod).isPresent());
    }

    /**
     * Applies YAML documentation to the operation associated with the handler method.
     *
     * @param operation the generated OpenAPI operation
     * @param handlerMethod the Spring MVC handler for the operation
     * @return the customized operation
     */
    @Override
    public Operation customize(final Operation operation, final HandlerMethod handlerMethod) {
        Optional<IssuerOpenApiOperationDocs> operationDocs = findOperationDocs(handlerMethod);
        if (operationDocs.isEmpty()) {
            return operation;
        }

        Map<String, Object> properties = operationDocs.get().properties();
        setStringProperty(properties, "summary", operation::setSummary);
        setStringProperty(properties, "description", operation::setDescription);
        if (properties.containsKey("responses")) {
            readResponses(properties.get("responses"), handlerMethod.getMethod().getName())
                    .ifPresent(documentedResponses -> mergeResponses(operation, documentedResponses));
        }
        operation.setTags(List.of(resolveTagName(handlerMethod.getBeanType().getSimpleName())));
        return operation;
    }

    /**
     * Applies controller tag metadata and schema field descriptions to the generated OpenAPI document.
     *
     * @param openApi the generated OpenAPI document
     */
    @Override
    public void customise(final OpenAPI openApi) {
        if (!documentation.tags().isEmpty() && openApi.getTags() == null) {
            openApi.setTags(new ArrayList<>());
        }
        addDocumentedTags(openApi);
        removeUnusedTags(openApi);
        applySchemaDescriptions(openApi);
    }

    private Optional<IssuerOpenApiOperationDocs> findOperationDocs(final HandlerMethod handlerMethod) {
        String methodName = handlerMethod.getMethod().getName();
        String controllerName = handlerMethod.getBeanType().getSimpleName();
        IssuerOpenApiOperationDocs controllerSpecificDocs =
                documentation.operations().get(controllerName + "." + methodName);
        if (matchesHandler(controllerSpecificDocs, handlerMethod, controllerName)) {
            return Optional.of(controllerSpecificDocs);
        }

        IssuerOpenApiOperationDocs methodDocs = documentation.operations().get(methodName);
        return matchesHandler(methodDocs, handlerMethod, controllerName)
                ? Optional.of(methodDocs)
                : Optional.empty();
    }

    private boolean matchesHandler(
            final IssuerOpenApiOperationDocs operationDocs,
            final HandlerMethod handlerMethod,
            final String controllerName) {
        if (operationDocs == null
                || !operationDocs.methodName().equals(handlerMethod.getMethod().getName())
                || !controllerNameMatches(operationDocs, controllerName)) {
            return false;
        }
        return methodParametersMatch(operationDocs, handlerMethod.getMethod());
    }

    private boolean controllerNameMatches(final IssuerOpenApiOperationDocs operationDocs, final String controllerName) {
        Object documentedController = operationDocs.properties().get("controllerName");
        return !(documentedController instanceof String name) || name.equals(controllerName);
    }

    private boolean methodParametersMatch(final IssuerOpenApiOperationDocs operationDocs, final Method method) {
        return operationDocs.methodParameters()
                .map(expected -> expected.equals(Arrays.stream(method.getParameterTypes())
                        .map(Class::getTypeName)
                        .toList()))
                .orElse(true);
    }

    private void setStringProperty(
            final Map<String, Object> properties,
            final String key,
            final Consumer<String> setter) {
        Object value = properties.get(key);
        if (value instanceof String text) {
            setter.accept(text);
        } else if (value != null) {
            LOGGER.warn("Ignoring non-string OpenAPI operation property {}", key);
        }
    }

    private void mergeResponses(final Operation operation, final ApiResponses documentedResponses) {
        ApiResponses existingResponses = operation.getResponses();
        if (existingResponses == null) {
            operation.setResponses(documentedResponses);
            return;
        }
        documentedResponses.forEach((statusCode, documentedResponse) -> {
            if (documentedResponse == null) {
                return;
            }
            ApiResponse existingResponse = existingResponses.get(statusCode);
            if (existingResponse == null) {
                existingResponses.addApiResponse(statusCode, documentedResponse);
                return;
            }
            if (documentedResponse.getDescription() != null && !documentedResponse.getDescription().isBlank()) {
                existingResponse.setDescription(documentedResponse.getDescription());
            }
            if (existingResponse.getContent() == null && documentedResponse.getContent() != null) {
                existingResponse.setContent(documentedResponse.getContent());
            }
            if (existingResponse.getHeaders() == null && documentedResponse.getHeaders() != null) {
                existingResponse.setHeaders(documentedResponse.getHeaders());
            }
            if (existingResponse.getLinks() == null && documentedResponse.getLinks() != null) {
                existingResponse.setLinks(documentedResponse.getLinks());
            }
        });
    }

    private Optional<ApiResponses> readResponses(final Object value, final String operationId) {
        if (!(value instanceof Map<?, ?>)) {
            LOGGER.warn("Ignoring non-mapping responses for OpenAPI operation {}", operationId);
            return Optional.empty();
        }
        try {
            return Optional.of(Json.mapper().convertValue(value, ApiResponses.class));
        } catch (IllegalArgumentException exception) {
            LOGGER.warn("Ignoring malformed responses for OpenAPI operation {}", operationId, exception);
            return Optional.empty();
        }
    }

    private String resolveTagName(final String controllerName) {
        return controllerTagMetadata(controllerName)
                .map(metadata -> metadata.get("name"))
                .filter(String.class::isInstance)
                .map(String.class::cast)
                .orElse(controllerName);
    }

    private Optional<Map<String, Object>> controllerTagMetadata(final String controllerName) {
        for (Map<String, Object> tag : documentation.tags()) {
            Object controllerMetadata = tag.get(controllerName);
            if (controllerMetadata instanceof Map<?, ?> metadata) {
                return Optional.of(stringObjectMap(metadata));
            }
            if (controllerName.equals(tag.get("name"))) {
                return Optional.of(tag);
            }
        }
        return Optional.empty();
    }

    private Map<String, Object> stringObjectMap(final Object value) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (value instanceof Map<?, ?> mapping) {
            mapping.forEach((key, item) -> {
                if (key instanceof String name) {
                    result.put(name, item);
                }
            });
        }
        return result;
    }

    private void addDocumentedTags(final OpenAPI openApi) {
        for (Map<String, Object> tag : documentation.tags()) {
            if (tag.get("name") instanceof String name) {
                addTag(openApi, name, tag);
                continue;
            }
            for (Map.Entry<String, Object> entry : tag.entrySet()) {
                if (entry.getValue() instanceof Map<?, ?> metadata) {
                    addTag(openApi, entry.getKey(), stringObjectMap(metadata));
                } else {
                    LOGGER.warn("Ignoring invalid OpenAPI tag metadata for key {}", entry.getKey());
                }
            }
        }
    }

    private void removeUnusedTags(final OpenAPI openApi) {
        if (openApi.getTags() == null) {
            return;
        }
        Set<String> operationTags = new LinkedHashSet<>();
        if (openApi.getPaths() != null) {
            openApi.getPaths().values().forEach(pathItem -> pathItem.readOperations().forEach(operation -> {
                if (operation.getTags() != null) {
                    operationTags.addAll(operation.getTags());
                }
            }));
        }
        List<Tag> usedTags = openApi.getTags().stream()
                .filter(tag -> operationTags.contains(tag.getName()))
                .toList();
        openApi.setTags(new ArrayList<>(usedTags));
    }

    private void addTag(final OpenAPI openApi, final String controllerName, final Map<String, Object> metadata) {
        String tagName = metadata.get("name") instanceof String configuredName
                ? configuredName
                : controllerName;
        Tag matchingTag = openApi.getTags().stream()
                .filter(tag -> tagName.equals(tag.getName()))
                .findFirst()
                .orElseGet(() -> {
                    Tag newTag = new Tag().name(tagName);
                    openApi.addTagsItem(newTag);
                    return newTag;
                });
        if (metadata.get("description") instanceof String description) {
            matchingTag.setDescription(description);
        }
    }

    private void applySchemaDescriptions(final OpenAPI openApi) {
        if (openApi.getComponents() == null || openApi.getComponents().getSchemas() == null) {
            return;
        }
        documentation.schemas().forEach((schemaName, fieldDescriptions) -> {
            Schema<?> schema = openApi.getComponents().getSchemas().get(schemaName);
            if (schema == null || !(fieldDescriptions instanceof Map<?, ?> fields)) {
                return;
            }
            Map<?, ?> properties = fields.get("fields") instanceof Map<?, ?> nestedFields
                    ? nestedFields
                    : fields.get("properties") instanceof Map<?, ?> nestedProperties
                            ? nestedProperties
                            : fields;
            properties.forEach((fieldName, description) -> {
                if (fieldName instanceof String name && schema.getProperties() != null
                        && schema.getProperties().get(name) instanceof Schema<?> propertySchema) {
                    schemaFieldDescription(description).ifPresent(propertySchema::setDescription);
                }
            });
        });
    }

    private Optional<String> schemaFieldDescription(final Object value) {
        if (value instanceof String description) {
            return Optional.of(description);
        }
        if (value instanceof Map<?, ?> details && details.get("description") instanceof String description) {
            return Optional.of(description);
        }
        return Optional.empty();
    }
}
