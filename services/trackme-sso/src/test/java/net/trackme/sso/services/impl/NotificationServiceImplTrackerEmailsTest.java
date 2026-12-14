package net.trackme.sso.services.impl;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.trackme.sso.config.AppProperties;
import net.trackme.sso.dao.entity.RoleEntity;
import net.trackme.sso.dao.entity.UserEntity;
import net.trackme.sso.dao.repository.UserRepository;
import net.trackme.sso.services.EmailRecipient;
import net.trackme.sso.services.EmailService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class NotificationServiceImplTrackerEmailsTest {

  private static final String FROM = "noreply@trackme.test";
  private static final String SUBJECT = "TrackMe";

  private final UserRepository users = mock(UserRepository.class);

  private final EmailService emailService = mock(EmailService.class);

  private final AppProperties appProperties = new AppProperties();

  private NotificationServiceImpl notificationService;

  @BeforeEach
  void setUp() {
    appProperties.getMail().setFrom(FROM);
    appProperties.getMail().setSubject(SUBJECT);
    appProperties.getMail().setSummarySendRoles(List.of("ADMIN", "SUPER_ADMIN"));
    appProperties.getNotifications().setTrackerEmailsEnabled(false);
    notificationService = new NotificationServiceImpl(users, appProperties, emailService);
  }

  @Test
  void trackerNotificationsDisabledSkipsNotHappenedNotification() {
    when(users.findByUsername("tracker"))
        .thenReturn(Optional.of(user("tracker", "tracker@example.com", "TRACKER")));

    assertDoesNotThrow(() -> notificationService.sendMeetingNotHappenedNotification(
        "tracker", "Team", "Stream", "link", "Tracker"));

    verifyNoInteractions(emailService);
  }

  @Test
  void trackerNotificationsDisabledSkipsMeetingEmailByUsername() {
    when(users.findByUsername("tracker"))
        .thenReturn(Optional.of(user("tracker", "tracker@example.com", "TRACKER")));

    notificationService.sendMeetingEmailByUsername(
        "tracker", "Team", "link", null, "template.html", "Subject", Map.of());

    verifyNoInteractions(emailService);
  }

  @Test
  void adminStillReceivesDirectEmailWhenTrackerNotificationsAreDisabled() {
    when(users.findByUsername("admin"))
        .thenReturn(Optional.of(user("admin", "admin@example.com", "ADMIN")));

    assertDoesNotThrow(() -> notificationService.sendMeetingNotHappenedNotification(
        "admin", "Team", "Stream", "link", "Администратор"));

    verify(emailService).sendMail(
        eq("admin@example.com"),
        eq(FROM),
        any(),
        eq("email-meeting-not-happened.html"),
        anyMap());
  }

  @Test
  void trackerNotificationsDisabledSkipsMeetingEmail() {
    notificationService.sendMeetingEmail(
        new EmailRecipient("tracker@example.com", "Tracker"),
        "Team", "link", null, "template.html", "Subject", Map.of());

    verifyNoInteractions(emailService);
  }

  @Test
  void adminSummaryIsStillSentWhenTrackerEmailsAreDisabled() {
    var admin = user("admin", "admin@example.com", "ADMIN");
    when(users.findAll()).thenReturn(List.of(admin));
    var event = Map.of(
        "teamCardName", "Team",
        "streamName", "Stream",
        "trackerFullName", "Tracker",
        "meetingLink", "link");

    notificationService.sendTeamCardSummary(List.of(event));

    verify(emailService).sendMail(
        eq("admin@example.com"),
        eq(FROM),
        eq("[" + SUBJECT + "] Сводка по пропущенным встречам"),
        eq("email-not-happened-meetings-summary.html"),
        anyMap());
  }

  @Test
  void trackerNotificationsEnabledSendsToTracker() {
    appProperties.getNotifications().setTrackerEmailsEnabled(true);
    when(users.findByUsername("tracker"))
        .thenReturn(Optional.of(user("tracker", "tracker@example.com", "TRACKER")));

    notificationService.sendMeetingNotHappenedNotification(
        "tracker", "Team", "Stream", "link", "Tracker");

    verify(emailService).sendMail(
        eq("tracker@example.com"),
        eq(FROM),
        any(),
        eq("email-meeting-not-happened.html"),
        anyMap());
    verify(emailService, never()).sendMail(
        eq("admin@example.com"),
        any(), any(), any(), anyMap());
  }

  private static UserEntity user(String username, String email, String roleCode) {
    var role = new RoleEntity();
    role.setCode(roleCode);
    role.setName(roleCode);
    role.setActive(true);

    var user = new UserEntity();
    user.setUsername(username);
    user.setEmail(email);
    user.setFullName(username);
    user.setActive(true);
    user.setRoles(Set.of(role));
    return user;
  }
}
