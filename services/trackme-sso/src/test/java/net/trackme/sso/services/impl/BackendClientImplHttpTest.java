package net.trackme.sso.services.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class BackendClientImplHttpTest {

  private final RestClient.Builder builder = RestClient.builder();

  private final MockRestServiceServer server =
      MockRestServiceServer.bindTo(builder).build();

  private final BackendClientImpl client = new BackendClientImpl(builder.build());

  @Test
  void getUserTeamsSendsAuthorizedRequest() {
    server.expect(once(), requestTo("/api/v1/admin/team-cards/by-user?username=tracker"))
        .andExpect(method(HttpMethod.GET))
        .andExpect(header("Authorization", "Bearer token"))
        .andRespond(withSuccess("[{\"id\":\"1\"}]", MediaType.APPLICATION_JSON));

    var teams = client.getUserTeams("tracker", "token");

    assertEquals(1, teams.size());
    server.verify();
  }

  @Test
  void reassignTeamsToRoninSendsAuthorizedRequest() {
    server.expect(once(), requestTo("/api/v1/admin/team-cards/reassign"))
        .andExpect(method(HttpMethod.POST))
        .andExpect(header("Authorization", "Bearer token"))
        .andRespond(withSuccess());

    client.reassignTeamsToRonin(Map.of("fromUsername", "user"), "token");

    server.verify();
  }

  @Test
  void deleteOrganizationSendsAuthorizedRequest() {
    var organizationId = UUID.randomUUID();
    server.expect(once(),
            requestTo("/api/v1/admin/organizations/" + organizationId))
        .andExpect(method(HttpMethod.DELETE))
        .andExpect(header("Authorization", "Bearer token"))
        .andRespond(withSuccess());

    client.deleteOrganization(organizationId, "token");

    server.verify();
  }

  @Test
  void renameOrganizationSendsAuthorizedRequest() {
    var organizationId = UUID.randomUUID();
    server.expect(once(),
            requestTo("/api/v1/admin/organizations/" + organizationId
                + "/name?name=NewName"))
        .andExpect(method(HttpMethod.PATCH))
        .andExpect(header("Authorization", "Bearer token"))
        .andRespond(withSuccess());

    client.renameOrganization(organizationId, "NewName", "token");

    server.verify();
  }
}
