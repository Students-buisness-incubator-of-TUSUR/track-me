package net.trackme.sso.controller.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;
import net.trackme.sso.dto.OrganizationCreateDto;
import net.trackme.sso.dto.OrganizationDto;
import net.trackme.sso.dto.OrganizationPublicDto;
import net.trackme.sso.dto.OrganizationUpdateDto;
import net.trackme.sso.services.OrganizationService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class DefaultOrganizationControllerTest {

  private final OrganizationService organizationService = mock(OrganizationService.class);

  private final DefaultOrganizationController controller =
      new DefaultOrganizationController(organizationService);

  @Test
  void findAllReturnsOrganizations() {
    var organization = organization();
    when(organizationService.findAll()).thenReturn(List.of(organization));

    var response = controller.findAll();

    assertEquals(HttpStatus.OK, response.getStatusCode());
    assertEquals(List.of(organization), response.getBody());
  }

  @Test
  void getReturnsOrganization() {
    var id = UUID.randomUUID();
    var organization = organization();
    when(organizationService.get(id)).thenReturn(organization);

    var response = controller.get(id);

    assertSame(organization, response.getBody());
  }

  @Test
  void findAvailableReturnsPublicOrganizations() {
    var organizations = List.of(new OrganizationPublicDto("id", "Организация"));
    when(organizationService.findAvailable("Орг")).thenReturn(organizations);

    var response = controller.findAvailable("Орг");

    assertEquals(organizations, response.getBody());
  }

  @Test
  void createReturnsCreatedOrganization() {
    var request = new OrganizationCreateDto("Организация", null);
    var organization = organization();
    when(organizationService.create(request)).thenReturn(organization);

    var response = controller.create(request);

    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    assertSame(organization, response.getBody());
  }

  @Test
  void updateReturnsUpdatedOrganization() {
    var id = UUID.randomUUID();
    var request = new OrganizationUpdateDto("Новая", null);
    var organization = organization();
    when(organizationService.update(id, request)).thenReturn(organization);

    var response = controller.update(id, request);

    assertSame(organization, response.getBody());
  }

  @Test
  void blockCallsService() {
    var id = UUID.randomUUID();

    var response = controller.block(id);

    assertEquals(HttpStatus.OK, response.getStatusCode());
    verify(organizationService).block(id);
  }

  @Test
  void unblockCallsService() {
    var id = UUID.randomUUID();

    var response = controller.unblock(id);

    assertEquals(HttpStatus.OK, response.getStatusCode());
    verify(organizationService).unblock(id);
  }

  @Test
  void deleteCallsService() {
    var id = UUID.randomUUID();

    var response = controller.delete(id, "Организация");

    assertEquals(HttpStatus.NO_CONTENT, response.getStatusCode());
    verify(organizationService).delete(id, "Организация");
  }

  private static OrganizationDto organization() {
    return OrganizationDto.builder()
        .id(UUID.randomUUID().toString())
        .name("Организация")
        .build();
  }
}
