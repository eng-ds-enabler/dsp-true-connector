package it.eng.dcp.common.response;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DcpErrorResponseTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @DisplayName("Error response serializes only the generic error code and message")
    void from_serializesGenericErrorShape() throws Exception {
        DcpErrorResponse response = DcpErrorResponse.from(HttpStatus.INTERNAL_SERVER_ERROR);

        JsonNode json = objectMapper.readTree(objectMapper.writeValueAsString(response));

        assertEquals(2, json.size());
        assertEquals("internal_server_error", json.get("error").asText());
        assertEquals("Internal Server Error", json.get("message").asText());
    }

    @Test
    @DisplayName("Error response can use a fixed caller-facing message")
    void from_withMessage_usesProvidedMessage() {
        DcpErrorResponse response = DcpErrorResponse.from(HttpStatus.BAD_REQUEST, "audience is required");

        assertEquals("bad_request", response.error());
        assertEquals("audience is required", response.message());
    }
}
