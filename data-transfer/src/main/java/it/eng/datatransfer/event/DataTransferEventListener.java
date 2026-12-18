package it.eng.datatransfer.event;

import it.eng.datatransfer.model.*;
import it.eng.datatransfer.repository.TransferProcessRepository;
import it.eng.tools.event.datatransfer.InitializeTransferProcess;
import it.eng.tools.model.IConstants;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.time.Instant;

@Component
@Slf4j
public class DataTransferEventListener {

    private final TransferProcessRepository transferProcessRepository;

    /**
     * Creates the listener.
     *
     * @param transferProcessRepository repository used to persist initialized transfer processes
     */
    public DataTransferEventListener(TransferProcessRepository transferProcessRepository) {
        super();
        this.transferProcessRepository = transferProcessRepository;
    }

    @EventListener
    public void initializeTransferProcess(InitializeTransferProcess initializeTransferProcess) {
        log.info("Initializing transfer process");
        TransferProcess.Builder transferProcessBuilder = TransferProcess.Builder.newInstance()
                .callbackAddress(initializeTransferProcess.getCallbackAddress())
                .agreementId(initializeTransferProcess.getAgreementId())
                .datasetId(initializeTransferProcess.getDatasetId())
                .state(TransferState.INITIALIZED)
                .created(Instant.now())
                .modified(Instant.now())
                .tenantId(initializeTransferProcess.getTenantId())
                .role(initializeTransferProcess.getRole());

        if (initializeTransferProcess.getRole().equals(IConstants.ROLE_CONSUMER)) {
            transferProcessBuilder.providerPid(IConstants.TEMPORARY_PROVIDER_PID);
        }
        if (initializeTransferProcess.getRole().equals(IConstants.ROLE_PROVIDER)) {
            transferProcessBuilder.consumerPid(IConstants.TEMPORARY_CONSUMER_PID);
        }

        transferProcessRepository.save(transferProcessBuilder.build());
    }

    @EventListener
    public void handleTransferProcessChange(TransferProcessChangeEvent transferProcessEvent) {
        log.info("Transferring process {} from state '{}' to '{}'",
                transferProcessEvent.getOldTransferProcess().getId(), transferProcessEvent.getOldTransferProcess().getState(),
                transferProcessEvent.getNewTransferProcess().getState());
    }

    /**
     * Logs a received transfer start message.
     *
     * @param transferStartMessage the received start message
     */
    @EventListener
    public void handleTransferStartMessage(TransferStartMessage transferStartMessage) {
        log.info("Transfer Start message event received");
    }

    /**
     * Logs a received transfer suspension message.
     *
     * @param transferSuspensionMessage the received suspension message
     */
    @EventListener
    public void handleTransferSuspensionMessage(TransferSuspensionMessage transferSuspensionMessage) {
        log.info("Suspending transfer with code {} and reason {}", transferSuspensionMessage.getCode(), transferSuspensionMessage.getReason());
    }

    /**
     * Logs a received transfer completion message.
     *
     * @param transferCompletionMessage the received completion message
     */
    @EventListener
    public void handleTransferCompletionMessage(TransferCompletionMessage transferCompletionMessage) {
        log.info("Completeing transfer with consumerPid {} and providerPid {}", transferCompletionMessage.getConsumerPid(), transferCompletionMessage.getProviderPid());
    }

    @EventListener
    public void handleTransferTerminationMessage(TransferTerminationMessage transferTerminationMessage) {
        log.info("Terminating transfer with consumerPid {} and providerPid {}", transferTerminationMessage.getConsumerPid(), transferTerminationMessage.getProviderPid());
    }

}
