package it.eng.datatransfer.event;

import it.eng.datatransfer.repository.TransferProcessRepository;
import it.eng.datatransfer.util.DataTransferMockObjectUtil;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class DataTransferEventListenerTest {

    @Mock
    private TransferProcessRepository transferProcessRepository;

    @InjectMocks
    private DataTransferEventListener dataTransferEventListener;

    @Test
    @DisplayName("Handle TransferProcessChange event")
    void handleTransferProcessChange() {
        TransferProcessChangeEvent changeEvent = TransferProcessChangeEvent.Builder.newInstance()
                .oldTransferProcess(DataTransferMockObjectUtil.TRANSFER_PROCESS_REQUESTED_PROVIDER)
                .newTransferProcess(DataTransferMockObjectUtil.TRANSFER_PROCESS_STARTED)
                .build();
        assertDoesNotThrow(() -> dataTransferEventListener.handleTransferProcessChange(changeEvent));
    }

    @Test
    @DisplayName("Handle TransferStartMessage")
    void handleTransferStartMessage() {
        assertDoesNotThrow(() -> dataTransferEventListener.handleTransferStartMessage(
                DataTransferMockObjectUtil.TRANSFER_START_MESSAGE));

        verifyNoInteractions(transferProcessRepository);
    }

    @Test
    @DisplayName("Handle TransferSuspensionMessage")
    void handleTransferSuspensionMessage() {
        assertDoesNotThrow(() -> dataTransferEventListener.handleTransferSuspensionMessage(
                DataTransferMockObjectUtil.TRANSFER_SUSPENSION_MESSAGE));

        verifyNoInteractions(transferProcessRepository);
    }

    @Test
    @DisplayName("Handle TransferCompletionMessage")
    void handleTransferCompletionMessage() {
        assertDoesNotThrow(() -> dataTransferEventListener.handleTransferCompletionMessage(
                DataTransferMockObjectUtil.TRANSFER_COMPLETION_MESSAGE));

        verifyNoInteractions(transferProcessRepository);
    }

}
