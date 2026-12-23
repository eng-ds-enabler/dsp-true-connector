package it.eng.datatransfer.service.api;

import it.eng.datatransfer.exceptions.DataTransferAPIException;
import it.eng.datatransfer.model.DataTransferFormat;
import it.eng.datatransfer.service.api.strategy.HttpPullTransferStrategy;
import it.eng.datatransfer.service.api.strategy.HttpPushTransferStrategy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Map;

@Slf4j
@Service
public class DataTransferStrategyFactory {

    private final Map<DataTransferFormat, DataTransferStrategy> strategies;

    /**
     * Creates a factory with the supported data-transfer strategies.
     *
     * @param httpPullStrategy strategy for HTTP-PULL transfers
     * @param httpPushStrategy strategy for HTTP-PUSH transfers
     */
    public DataTransferStrategyFactory(
            HttpPullTransferStrategy httpPullStrategy,
            HttpPushTransferStrategy httpPushStrategy) {
        strategies = Map.of(
                DataTransferFormat.HTTP_PULL, httpPullStrategy,
                DataTransferFormat.HTTP_PUSH, httpPushStrategy
        );
    }

    /**
     * Resolves the transfer strategy for the given DSP endpoint type.
     *
     * @param endpointType the DSP format identifier (e.g. {@code HttpData-PULL}, {@code HttpData-PUSH})
     * @return the matching {@link DataTransferStrategy}
     * @throws DataTransferAPIException if the endpoint type is invalid or has no registered strategy
     */
    public DataTransferStrategy getStrategy(String endpointType) {
        log.debug("Getting strategy for endpointType {}", endpointType);
        try {
            DataTransferFormat format = DataTransferFormat.fromString(endpointType);
            DataTransferStrategy strategy = strategies.get(format);
            if (strategy == null) {
                throw new DataTransferAPIException("No strategy found for endpoint type: " + endpointType);
            }
            return strategy;
        } catch (IllegalArgumentException e) {
            throw new DataTransferAPIException("Invalid endpoint type: " + endpointType, e);
        }
    }

}
