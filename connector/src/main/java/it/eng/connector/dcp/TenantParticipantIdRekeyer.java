package it.eng.connector.dcp;

import it.eng.tools.repository.TenantRepository;
import it.eng.tools.service.TenantService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;

/**
 * Realigns every enabled tenant's participant ID with its DID once the application has started.
 * Delegates to {@link TenantService#realignParticipantId(String)}, which is a no-op for a tenant
 * whose participant ID already matches, making repeated runs idempotent.
 */
@Slf4j
public class TenantParticipantIdRekeyer {

    private final TenantRepository tenantRepository;
    private final TenantService tenantService;

    /**
     * Creates the re-key step.
     *
     * @param tenantRepository the connector tenant registry
     * @param tenantService the tenant service performing the realignment
     */
    public TenantParticipantIdRekeyer(TenantRepository tenantRepository, TenantService tenantService) {
        this.tenantRepository = tenantRepository;
        this.tenantService = tenantService;
    }

    /**
     * Realigns every enabled tenant's participant ID with its expected DID.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void rekeyMismatches() {
        tenantRepository.findByEnabled(true)
                .forEach(tenant -> tenantService.realignParticipantId(tenant.getId()));
    }
}
