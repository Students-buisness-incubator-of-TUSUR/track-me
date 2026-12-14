package net.trackme.sso.services;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.util.Map;
import java.util.UUID;
import net.trackme.sso.config.AppProperties;
import net.trackme.sso.dao.entity.OrganizationEntity;
import net.trackme.sso.dao.entity.UserEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class OrganizationAccessNotifierTest {

  private final EmailService emailService = mock(EmailService.class);

  private final AppProperties appProperties = new AppProperties();

  private OrganizationAccessNotifier notifier;

  @BeforeEach
  void setUp() {
    appProperties.getMail().setFrom("noreply@trackme.local");
    appProperties.getMail().setSubject("TrackMe");
    notifier = new OrganizationAccessNotifier(emailService, appProperties);
  }

  @Test
  void skipsUserWithoutEmail() {
    var user = user(null, null);

    notifier.notifyAccessDenied(user, null);

    verifyNoInteractions(emailService);
  }

  @Test
  void sendsNotificationWithOrganizationAndUsernameFallback() {
    var organization = organization("Организация А");
    var user = user("user@example.com", null);

    notifier.notifyAccessDenied(user, organization);

    var variables = captureVariables();
    assertEquals("user", variables.get("fullName"));
    assertEquals("Организация А", variables.get("organizationName"));
    assertEquals("TrackMe", variables.get("appName"));
    assertEquals("noreply@trackme.local", variables.get("supportEmail"));
    verify(emailService).sendMail(
        eq("user@example.com"),
        eq("noreply@trackme.local"),
        eq("[TrackMe] Доступ ограничен"),
        eq("email-organization-blocked.html"),
        anyMap());
  }

  @Test
  void sendsNotificationWhenOrganizationIsNotAssigned() {
    var user = user("user@example.com", "Иван Иванов");

    notifier.notifyAccessDenied(user, null);

    var variables = captureVariables();
    assertEquals("Иван Иванов", variables.get("fullName"));
    assertEquals("не назначена", variables.get("organizationName"));
  }

  @Test
  void emailFailureDoesNotBreakLogin() {
    var user = user("user@example.com", "Иван Иванов");
    doThrow(new IllegalStateException("smtp down"))
        .when(emailService).sendMail(any(), any(), any(), any(), anyMap());

    assertDoesNotThrow(() -> notifier.notifyAccessDenied(user, null));
  }

  @SuppressWarnings("unchecked")
  private Map<String, Object> captureVariables() {
    var captor = ArgumentCaptor.forClass(Map.class);
    verify(emailService).sendMail(any(), any(), any(), any(), captor.capture());
    return (Map<String, Object>) captor.getValue();
  }

  private static UserEntity user(String email, String fullName) {
    var user = new UserEntity();
    user.setId(UUID.randomUUID());
    user.setUsername("user");
    user.setEmail(email);
    user.setFullName(fullName);
    return user;
  }

  private static OrganizationEntity organization(String name) {
    var organization = new OrganizationEntity();
    organization.setId(UUID.randomUUID());
    organization.setName(name);
    return organization;
  }
}
