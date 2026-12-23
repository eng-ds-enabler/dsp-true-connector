package it.eng.connector.integration.dcp;

import it.eng.connector.configuration.DataspaceProtocolEndpointsExceptionHandler;
import it.eng.dcp.holder.rest.DcpController;
import it.eng.dcp.holder.rest.DcpHolderExceptionHandler;
import it.eng.dcp.holder.service.HolderService;
import it.eng.dcp.common.participant.RequestParticipantContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class DcpHolderExceptionHandlerOrderTest {

    @Mock
    private HolderService holderService;

    @Mock
    private RequestParticipantContext requestParticipantContext;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        DcpController controller = new DcpController(holderService, requestParticipantContext);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(
                        new DcpHolderExceptionHandler(),
                        new DataspaceProtocolEndpointsExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("Malformed Holder JSON uses the DCP error shape before connector-wide advice")
    void malformedHolderJson_returnsDcpError() throws Exception {
        mockMvc.perform(post("/dcp/credentials")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.error").value("bad_request"))
                .andExpect(jsonPath("$.message").value("Bad Request"));
    }
}
