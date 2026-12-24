package it.eng.datatransfer.service;

import it.eng.datatransfer.model.TCKRequest;
import it.eng.datatransfer.model.TransferProcess;
import it.eng.datatransfer.properties.DataTransferProperties;
import it.eng.datatransfer.repository.TransferProcessRepository;
import it.eng.datatransfer.repository.TransferRequestMessageRepository;
import it.eng.tools.client.rest.OkHttpRestClient;
import it.eng.tools.s3.service.TemporaryBucketUserService;
import it.eng.tools.service.AuditEventPublisher;
import it.eng.tools.service.FieldEncryptionService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

@Service
@Slf4j
@Profile("!tck")
public class DataTransferService extends AbstractDataTransferService {

    public DataTransferService(TransferProcessRepository transferProcessRepository,
                               TransferRequestMessageRepository transferRequestMessageRepository,
                               AuditEventPublisher publisher,
                               OkHttpRestClient okHttpRestClient,
                               DataTransferProperties transferProperties,
                               TemporaryBucketUserService temporaryBucketUserService,
                               FieldEncryptionService fieldEncryptionService) {
        super(transferProcessRepository, publisher, okHttpRestClient, transferRequestMessageRepository, transferProperties, temporaryBucketUserService, fieldEncryptionService);
    }

    @Override
    public TransferProcess requestTransfer(TCKRequest tckRequest) {
        throw new UnsupportedOperationException("Not supported!");
    }

}
