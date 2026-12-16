package it.eng.connector.dcp;

import it.eng.tools.model.Tenant;
import it.eng.tools.repository.TenantRepository;
import it.eng.tools.service.TenantService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class TenantParticipantIdRekeyerTest {

    @Test
    @DisplayName("realigns every enabled tenant's participant ID exactly once per tenant")
    void rekeyMismatches_realignsEveryEnabledTenant() {
        TenantRepository tenantRepository = mock(TenantRepository.class);
        TenantService tenantService = mock(TenantService.class);
        when(tenantRepository.findByEnabled(true)).thenReturn(List.of(
                tenant("bad"), tenant("good")));
        TenantParticipantIdRekeyer rekeyer = new TenantParticipantIdRekeyer(tenantRepository, tenantService);

        rekeyer.rekeyMismatches();

        verify(tenantService).realignParticipantId("bad");
        verify(tenantService).realignParticipantId("good");
        verifyNoMoreInteractions(tenantService);
    }

    @Test
    @DisplayName("does nothing when no tenant is enabled")
    void rekeyMismatches_noEnabledTenants_doesNothing() {
        TenantRepository tenantRepository = mock(TenantRepository.class);
        TenantService tenantService = mock(TenantService.class);
        when(tenantRepository.findByEnabled(true)).thenReturn(List.of());
        TenantParticipantIdRekeyer rekeyer = new TenantParticipantIdRekeyer(tenantRepository, tenantService);

        rekeyer.rekeyMismatches();

        verifyNoMoreInteractions(tenantService);
    }

    private static Tenant tenant(String id) {
        return Tenant.Builder.newInstance().id(id).name(id).participantId("urn:" + id).enabled(true).build();
    }
}
