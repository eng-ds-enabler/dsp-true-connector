package it.eng.connector.configuration;

import it.eng.datatransfer.rest.api.DataTransferAPIController;
import it.eng.negotiation.rest.api.ContractNegotiationAPIController;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.web.bind.annotation.RequestMapping;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;

class NegotiationTransferOpenApiDocsTest {

    private static final List<Class<?>> FULLY_DOCUMENTED_CONTROLLERS = List.of(
            ContractNegotiationAPIController.class,
            DataTransferAPIController.class);
    private static final List<Class<?>> DOCUMENTED_CONTROLLERS = List.of(
            ContractNegotiationAPIController.class,
            DataTransferAPIController.class);

    @Test
    @DisplayName("Negotiation and transfer operations have summaries and descriptions")
    void fullyDocumentedControllerOperationsHaveSummariesAndDescriptions() {
        OpenApiDocs documentation = docsLoader().load();
        List<String> undocumentedOperations = operations(FULLY_DOCUMENTED_CONTROLLERS).stream()
                .map(operation -> missingDocumentation(operation.controller(), operation.method(),
                        documentation.operations(), true))
                .filter(message -> !message.isEmpty())
                .toList();

        assertTrue(undocumentedOperations.isEmpty(),
                () -> "Negotiation and transfer operations are missing OpenAPI documentation: "
                        + String.join("; ", undocumentedOperations));
    }

    @Test
    @DisplayName("Negotiation and transfer controllers have tags and generated request examples")
    void controllersHaveTagsAndExamples() {
        OpenApiDocs documentation = docsLoader().load();
        List<String> missingTags = DOCUMENTED_CONTROLLERS.stream()
                .map(Class::getSimpleName)
                .filter(controllerName -> documentation.tags().stream()
                        .noneMatch(tag -> tag.containsKey(controllerName)))
                .toList();

        assertTrue(missingTags.isEmpty(),
                () -> "Controllers are missing OpenAPI tags: " + String.join("; ", missingTags));
        assertTrue(documentation.examples().keySet().containsAll(List.of(
                        "contract-request.plain",
                        "contract-counteroffer.plain",
                        "contract-offer.plain",
                        "offer-counteroffer.plain",
                        "transfer-request.plain")),
                "OpenAPI request example references must resolve to generated module examples");
    }

    private static OpenApiDocsLoader docsLoader() {
        return new OpenApiDocsLoader(new PathMatchingResourcePatternResolver());
    }

    private static List<ControllerOperation> operations(final List<Class<?>> controllers) {
        return controllers.stream()
                .flatMap(controller -> Arrays.stream(controller.getDeclaredMethods())
                        .filter(NegotiationTransferOpenApiDocsTest::isRequestMapping)
                        .map(method -> new ControllerOperation(controller, method)))
                .toList();
    }

    private static boolean isRequestMapping(final Method method) {
        return AnnotatedElementUtils.hasAnnotation(method, RequestMapping.class);
    }

    private static String missingDocumentation(
            final Class<?> controller,
            final Method method,
            final Map<String, OpenApiOperationDocs> operations,
            final boolean requireDescription) {
        OpenApiOperationDocs operation = operations.get(method.getName());
        if (operation == null || !operation.methodName().equals(method.getName())
                || operation.methodParameters()
                .map(expected -> !expected.equals(Arrays.stream(method.getParameterTypes())
                        .map(Class::getTypeName)
                        .toList()))
                .orElse(false)) {
            return controller.getSimpleName() + "." + method.getName() + " has no matching OpenAPI operation";
        }
        if (isBlank(operation.properties().get("summary"))) {
            return controller.getSimpleName() + "." + method.getName() + " is missing an OpenAPI summary";
        }
        if (requireDescription && isBlank(operation.properties().get("description"))) {
            return controller.getSimpleName() + "." + method.getName() + " is missing an OpenAPI description";
        }
        return "";
    }

    private static boolean isBlank(final Object value) {
        return !(value instanceof String text) || text.isBlank();
    }

    private record ControllerOperation(Class<?> controller, Method method) {
    }
}
