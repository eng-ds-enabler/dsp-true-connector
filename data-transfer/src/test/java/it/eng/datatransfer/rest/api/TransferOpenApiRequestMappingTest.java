package it.eng.datatransfer.rest.api;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.Method;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.GetMapping;

class TransferOpenApiRequestMappingTest {

    @Test
    @DisplayName("Transfer API GET methods have no consumes restriction")
    void getMethodsHaveNoConsumesRestriction() {
        for (Method method : DataTransferAPIController.class.getDeclaredMethods()) {
            if (method.isAnnotationPresent(GetMapping.class)) {
                assertEquals(0, method.getAnnotation(GetMapping.class).consumes().length, method.getName());
            }
        }
    }
}
