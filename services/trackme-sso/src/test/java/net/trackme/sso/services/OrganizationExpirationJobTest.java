package net.trackme.sso.services;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class OrganizationExpirationJobTest {

  private final OrganizationService organizationService = mock(OrganizationService.class);

  private final OrganizationExpirationJob job =
      new OrganizationExpirationJob(organizationService);

  @Test
  void blocksExpiredOrganizations() {
    when(organizationService.blockExpired(any(LocalDate.class))).thenReturn(2);

    job.blockExpiredOrganizations();

    verify(organizationService, times(1)).blockExpired(any(LocalDate.class));
  }

  @Test
  void doesNothingWhenNoExpiredOrganizations() {
    when(organizationService.blockExpired(any(LocalDate.class))).thenReturn(0);

    job.blockExpiredOrganizations();

    verify(organizationService, times(1)).blockExpired(any(LocalDate.class));
  }
}
