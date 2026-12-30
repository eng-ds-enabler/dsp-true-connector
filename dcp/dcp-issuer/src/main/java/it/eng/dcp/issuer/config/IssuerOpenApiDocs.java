package it.eng.dcp.issuer.config;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

record IssuerOpenApiDocs(
        List<Map<String, Object>> tags,
        Map<String, IssuerOpenApiOperationDocs> operations,
        Map<String, Object> schemas) {

    IssuerOpenApiDocs {
        tags = tags.stream()
                .map(tag -> Collections.unmodifiableMap(new LinkedHashMap<>(tag)))
                .toList();
        operations = Collections.unmodifiableMap(new LinkedHashMap<>(operations));
        schemas = Collections.unmodifiableMap(new LinkedHashMap<>(schemas));
    }
}

record IssuerOpenApiOperationDocs(
        String methodName,
        Optional<List<String>> methodParameters,
        Map<String, Object> properties) {

    IssuerOpenApiOperationDocs {
        methodParameters = methodParameters.map(List::copyOf);
        properties = Collections.unmodifiableMap(new LinkedHashMap<>(properties));
    }
}
