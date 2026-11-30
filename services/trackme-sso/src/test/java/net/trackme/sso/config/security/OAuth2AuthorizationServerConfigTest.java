package net.trackme.sso.config.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.trackme.sso.dao.entity.OrganizationEntity;
import net.trackme.sso.dao.entity.UserEntity;
import net.trackme.sso.dao.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;

class OAuth2AuthorizationServerConfigTest {

  private final UserRepository users = mock(UserRepository.class);

  private final OAuth2AuthorizationServerConfig config =
      new OAuth2AuthorizationServerConfig(users);

  @Test
  void accessTokenContainsRolesOrganizationAndAuthorizationId() {
    var organization = organization("Организация А");
    var user = new UserEntity();
    user.setUsername("tracker");
    user.setOrganization(organization);
    when(users.findByUsername("tracker")).thenReturn(Optional.of(user));

    var context = mock(JwtEncodingContext.class);
    var claims = JwtClaimsSet.builder();
    var principal = new UsernamePasswordAuthenticationToken(
        "tracker", "", List.of(new SimpleGrantedAuthority("ROLE_TRACKER")));
    var authorization = mock(OAuth2Authorization.class);
    when(authorization.getId()).thenReturn("authorization-id");
    when(context.getTokenType()).thenReturn(OAuth2TokenType.ACCESS_TOKEN);
    when(context.getAuthorizationGrantType()).thenReturn(
        AuthorizationGrantType.AUTHORIZATION_CODE);
    when(context.getPrincipal()).thenReturn(principal);
    when(context.getClaims()).thenReturn(claims);
    when(context.getAuthorization()).thenReturn(authorization);

    config.jwtTokenCustomizer().customize(context);

    var result = claims.build().getClaims();
    assertEquals(Set.of("TRACKER"), result.get("roles"));
    assertEquals(organization.getId().toString(), result.get("organization_id"));
    assertEquals("Организация А", result.get("organization_name"));
    assertEquals("authorization-id", result.get("authorization_id"));
  }

  @Test
  void accessTokenForUserWithoutOrganizationHasNoOrganizationClaims() {
    var user = new UserEntity();
    user.setUsername("tracker");
    when(users.findByUsername("tracker")).thenReturn(Optional.of(user));

    var context = mock(JwtEncodingContext.class);
    var claims = JwtClaimsSet.builder();
    var principal = new UsernamePasswordAuthenticationToken(
        "tracker", "", List.of(new SimpleGrantedAuthority("ROLE_TRACKER")));
    when(context.getTokenType()).thenReturn(OAuth2TokenType.ACCESS_TOKEN);
    when(context.getAuthorizationGrantType()).thenReturn(
        AuthorizationGrantType.AUTHORIZATION_CODE);
    when(context.getPrincipal()).thenReturn(principal);
    when(context.getClaims()).thenReturn(claims);

    config.jwtTokenCustomizer().customize(context);

    var result = claims.build().getClaims();
    assertFalse(result.containsKey("organization_id"));
    assertFalse(result.containsKey("organization_name"));
  }

  @Test
  void clientCredentialsTokenGetsAdminRolesWithoutDatabaseLookup() {
    var context = mock(JwtEncodingContext.class);
    var claims = JwtClaimsSet.builder();
    when(context.getTokenType()).thenReturn(OAuth2TokenType.ACCESS_TOKEN);
    when(context.getAuthorizationGrantType()).thenReturn(
        AuthorizationGrantType.CLIENT_CREDENTIALS);
    when(context.getClaims()).thenReturn(claims);

    config.jwtTokenCustomizer().customize(context);

    var result = claims.build().getClaims();
    assertEquals(Set.of("ADMIN", "SUPER_ADMIN"), result.get("roles"));
    assertFalse(result.containsKey("organization_id"));
    verify(users, never()).findByUsername("tracker");
  }

  @Test
  void nonAccessTokenIsNotCustomized() {
    var context = mock(JwtEncodingContext.class);
    when(context.getTokenType()).thenReturn(OAuth2TokenType.REFRESH_TOKEN);

    config.jwtTokenCustomizer().customize(context);

    verify(context, never()).getClaims();
  }

  private static OrganizationEntity organization(String name) {
    var organization = new OrganizationEntity();
    organization.setId(UUID.randomUUID());
    organization.setName(name);
    return organization;
  }
}
