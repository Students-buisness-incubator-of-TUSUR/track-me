package net.trackme.sso.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.trackme.sso.dao.entity.OrganizationEntity;
import net.trackme.sso.dao.entity.UserEntity;
import net.trackme.sso.dao.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

class CurrentUserServiceTest {

  private final UserRepository users = mock(UserRepository.class);

  private final CurrentUserService service = new CurrentUserService(users);

  @AfterEach
  void tearDown() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void readsOrganizationAndRolesFromJwt() {
    var organizationId = UUID.randomUUID();
    var jwt = Jwt.withTokenValue("token")
        .header("alg", "none")
        .subject("tracker")
        .claim("organization_id", organizationId.toString())
        .claim("organization_name", "Организация А")
        .build();
    authenticate(new JwtAuthenticationToken(jwt,
        List.of(new SimpleGrantedAuthority("ROLE_OVERLORD")), "tracker"));

    assertEquals(organizationId, service.getOrganizationId());
    assertEquals("Организация А", service.getOrganizationName());
    assertEquals("token", service.getBearerToken());
    assertEquals("tracker", service.getUsername());
    assertTrue(service.isOverlord());
  }

  @Test
  void jwtWithoutClaimsReturnsEmptyValues() {
    var jwt = Jwt.withTokenValue("token")
        .header("alg", "none")
        .subject("tracker")
        .build();
    authenticate(new JwtAuthenticationToken(jwt,
        List.of(new SimpleGrantedAuthority("ROLE_TRACKER")), "tracker"));

    assertNull(service.getOrganizationId());
    assertNull(service.getOrganizationName());
    assertFalse(service.isOverlord());
  }

  @Test
  void readsOrganizationFromDatabaseForSessionAuthentication() {
    var organization = organization("Организация Б");
    var user = new UserEntity();
    user.setUsername("admin");
    user.setOrganization(organization);
    when(users.findByUsername("admin")).thenReturn(Optional.of(user));
    authenticate(new UsernamePasswordAuthenticationToken("admin", "n/a",
        List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));

    assertEquals(organization.getId(), service.getOrganizationId());
    assertEquals("Организация Б", service.getOrganizationName());
    assertNull(service.getBearerToken());
    assertFalse(service.isOverlord());
  }

  @Test
  void sessionAuthenticationWithoutUserReturnsEmptyValues() {
    when(users.findByUsername("unknown")).thenReturn(Optional.empty());
    authenticate(new UsernamePasswordAuthenticationToken("unknown", "n/a",
        List.of(new SimpleGrantedAuthority("ROLE_TRACKER"))));

    assertNull(service.getOrganizationId());
    assertNull(service.getOrganizationName());
    assertNull(service.getBearerToken());
  }

  @Test
  void anonymousAuthenticationIsIgnored() {
    authenticate(new AnonymousAuthenticationToken("key", "anonymous",
        List.of(new SimpleGrantedAuthority("ROLE_ANONYMOUS"))));

    assertNull(service.getOrganizationId());
    assertNull(service.getOrganizationName());
    assertNull(service.getUsername());
    assertNull(service.getBearerToken());
    assertFalse(service.isOverlord());
  }

  @Test
  void noAuthenticationIsHandled() {
    SecurityContextHolder.clearContext();

    assertNull(service.getOrganizationId());
    assertNull(service.getOrganizationName());
    assertNull(service.getUsername());
    assertNull(service.getBearerToken());
    assertFalse(service.isOverlord());
  }

  private static void authenticate(org.springframework.security.core.Authentication authentication) {
    SecurityContextHolder.getContext().setAuthentication(authentication);
  }

  private static OrganizationEntity organization(String name) {
    var organization = new OrganizationEntity();
    organization.setId(UUID.randomUUID());
    organization.setName(name);
    return organization;
  }
}
