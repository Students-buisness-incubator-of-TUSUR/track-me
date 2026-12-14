package net.trackme.sso.services.impl;

import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class MeetingClientImplHttpTest {

  private final RestClient.Builder builder = RestClient.builder();

  private final MockRestServiceServer server =
      MockRestServiceServer.bindTo(builder).build();

  private final MeetingClientImpl client = new MeetingClientImpl(builder.build());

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
