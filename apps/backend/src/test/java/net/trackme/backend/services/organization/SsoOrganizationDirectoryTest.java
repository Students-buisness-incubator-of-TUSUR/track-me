package net.trackme.backend.services.organization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

class SsoOrganizationDirectoryTest {

  private static final UUID ORGANIZATION_ID =
      UUID.fromString("11111111-1111-1111-1111-111111111111");

  private MockRestServiceServer server;
  private SsoOrganizationDirectory directory;

  @BeforeEach
  void setUp() {
    var builder = RestClient.builder().baseUrl("http://localhost");
    server = MockRestServiceServer.bindTo(builder).build();
    directory = new SsoOrganizationDirectory(builder.build());
  }

  @Test
  void requiresHttpsForSsoUriUnlessInsecureHttpIsExplicitlyAllowed() {
    var builder = RestClient.builder();
    var httpsUri = "https://sso.example";
    var httpUri = "http://host.docker.internal:9000";
    var ftpUri = "ftp://sso.example";
    var missingHostUri = "https:///without-host";

    assertThatCode(() -> new SsoOrganizationDirectory(builder, httpsUri, false))
        .doesNotThrowAnyException();
    assertThatCode(() -> new SsoOrganizationDirectory(builder, httpUri, true))
        .doesNotThrowAnyException();
    assertThatThrownBy(() -> new SsoOrganizationDirectory(builder, httpUri, false))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("HTTPS");
    assertThatThrownBy(() -> new SsoOrganizationDirectory(builder, ftpUri, true))
        .isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> new SsoOrganizationDirectory(builder, missingHostUri, false))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("хост");
  }

  @Test
  void returnsVerifiedOrganizationFromSso() {
    server.expect(requestTo("http://localhost/api/v1/organizations/" + ORGANIZATION_ID))
        .andExpect(method(HttpMethod.GET))
        .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer overlord-token"))
        .andRespond(withSuccess("""
            {
              "id": "%s",
              "name": " ТУСУР ",
              "status": "ACTIVE",
              "expirationDate": null,
              "expired": false
            }
            """.formatted(ORGANIZATION_ID), MediaType.APPLICATION_JSON));

    var organization = directory.getOrganization(ORGANIZATION_ID, "overlord-token");

    assertThat(organization).isEqualTo(new OrganizationInfo(ORGANIZATION_ID, "ТУСУР"));
    server.verify();
  }

  @Test
  void rejectsMissingOrganizationOrTokenBeforeCallingSso() {
    assertThatThrownBy(() -> directory.getOrganization(null, "token"))
        .isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> directory.getOrganization(ORGANIZATION_ID, " "))
        .isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> directory.getOrganization(ORGANIZATION_ID, null))
        .isInstanceOf(AccessDeniedException.class);
    server.verify();
  }

  @Test
  void mapsNotFoundToBadRequest() {
    server.expect(requestTo("http://localhost/api/v1/organizations/" + ORGANIZATION_ID))
        .andRespond(withStatus(HttpStatus.NOT_FOUND));

    assertThatThrownBy(() -> directory.getOrganization(ORGANIZATION_ID, "token"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("Организация не найдена.");
    server.verify();
  }

  @Test
  void mapsForbiddenToAccessDenied() {
    server.expect(requestTo("http://localhost/api/v1/organizations/" + ORGANIZATION_ID))
        .andRespond(withStatus(HttpStatus.FORBIDDEN));

    assertThatThrownBy(() -> directory.getOrganization(ORGANIZATION_ID, "token"))
        .isInstanceOf(AccessDeniedException.class);
    server.verify();
  }

  @Test
  void mapsSsoFailuresToBadGateway() {
    server.expect(requestTo("http://localhost/api/v1/organizations/" + ORGANIZATION_ID))
        .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

    assertThatThrownBy(() -> directory.getOrganization(ORGANIZATION_ID, "token"))
        .isInstanceOfSatisfying(ResponseStatusException.class,
            exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY));
    server.verify();
  }

  @Test
  void rejectsMalformedOrForeignOrganizationResponse() {
    server.expect(requestTo("http://localhost/api/v1/organizations/" + ORGANIZATION_ID))
        .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
    assertThatThrownBy(() -> directory.getOrganization(ORGANIZATION_ID, "token"))
        .isInstanceOfSatisfying(ResponseStatusException.class,
            exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY));
    server.verify();

    var otherId = UUID.randomUUID();
    server.reset();
    server.expect(requestTo("http://localhost/api/v1/organizations/" + ORGANIZATION_ID))
        .andRespond(withSuccess("""
            {"id": "%s", "name": "Чужая организация", "status": "ACTIVE", "expired": false}
            """.formatted(otherId), MediaType.APPLICATION_JSON));
    assertThatThrownBy(() -> directory.getOrganization(ORGANIZATION_ID, "token"))
        .isInstanceOfSatisfying(ResponseStatusException.class,
            exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY));
    server.verify();

    server.reset();
    server.expect(requestTo("http://localhost/api/v1/organizations/" + ORGANIZATION_ID))
        .andRespond(withSuccess("""
            {"id": "%s", "name": "Без статуса", "expired": false}
            """.formatted(ORGANIZATION_ID), MediaType.APPLICATION_JSON));
    assertThatThrownBy(() -> directory.getOrganization(ORGANIZATION_ID, "token"))
        .isInstanceOfSatisfying(ResponseStatusException.class,
            exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY));
    server.verify();
  }

  @Test
  void rejectsBlockedOrExpiredOrganization() {
    server.expect(requestTo("http://localhost/api/v1/organizations/" + ORGANIZATION_ID))
        .andRespond(withSuccess("""
            {"id": "%s", "name": "ТУСУР", "status": "BLOCKED", "expired": false}
            """.formatted(ORGANIZATION_ID), MediaType.APPLICATION_JSON));
    assertThatThrownBy(() -> directory.getOrganization(ORGANIZATION_ID, "token"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("Организация недоступна.");
    server.verify();

    server.reset();
    server.expect(requestTo("http://localhost/api/v1/organizations/" + ORGANIZATION_ID))
        .andRespond(withSuccess("""
            {"id": "%s", "name": "ТУСУР", "status": "ACTIVE", "expired": true}
            """.formatted(ORGANIZATION_ID), MediaType.APPLICATION_JSON));
    assertThatThrownBy(() -> directory.getOrganization(ORGANIZATION_ID, "token"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("Организация недоступна.");
    server.verify();
  }
}
