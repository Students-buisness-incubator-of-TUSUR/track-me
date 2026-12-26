package net.trackme.backend.services.organization;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.Duration;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

/**
 * Получает данные организации из SSO API от имени текущего пользователя.
 *
 * <p>Использует публичный origin {@code SSO_URI} (HTTPS в dev/prod), чтобы не
 * передавать пользовательский JWT по внутреннему HTTP-соединению.</p>
 */
@Service
public class SsoOrganizationDirectory implements OrganizationDirectory {

  private final RestClient restClient;

  @Autowired
  public SsoOrganizationDirectory(
      RestClient.Builder builder,
      @Value("${SSO_URI:http://localhost:9000}") String ssoUri) {
    this(createClient(builder, ssoUri));
  }

  SsoOrganizationDirectory(RestClient restClient) {
    this.restClient = restClient;
  }

  private static RestClient createClient(RestClient.Builder builder, String ssoUri) {
    var factory = new SimpleClientHttpRequestFactory();
    factory.setConnectTimeout(Duration.ofSeconds(3));
    factory.setReadTimeout(Duration.ofSeconds(5));
    var baseUrl = StringUtils.trimTrailingCharacter(ssoUri.trim(), '/');
    return builder.baseUrl(baseUrl).requestFactory(factory).build();
  }

  @Override
  public OrganizationInfo getOrganization(UUID organizationId, String bearerToken) {
    if (organizationId == null || bearerToken == null || bearerToken.isBlank()) {
      throw new AccessDeniedException("Не удалось подтвердить доступ к организации.");
    }
    try {
      var response = restClient.get()
          .uri("/api/v1/organizations/{id}", organizationId)
          .headers(headers -> headers.setBearerAuth(bearerToken))
          .retrieve()
          .onStatus(status -> status.value() == 404,
              (request, result) -> {
                throw new IllegalArgumentException("Организация не найдена.");
              })
          .onStatus(status -> status.value() == 401 || status.value() == 403,
              (request, result) -> {
                throw new AccessDeniedException("Нет доступа к организации.");
              })
          .body(OrganizationResponse.class);
      if (response == null
          || response.name() == null
          || response.name().isBlank()
          || response.id() == null
          || response.status() == null
          || response.expired() == null
          || !organizationId.toString().equalsIgnoreCase(response.id())) {
        throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
            "SSO вернул некорректные данные организации.");
      }
      if (!"ACTIVE".equals(response.status()) || response.expired()) {
        throw new IllegalArgumentException("Организация недоступна.");
      }
      return new OrganizationInfo(organizationId, response.name().trim());
    } catch (RestClientException exception) {
      throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
          "Не удалось проверить организацию в SSO.", exception);
    }
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  private record OrganizationResponse(String id, String name, String status, Boolean expired) {
  }
}
