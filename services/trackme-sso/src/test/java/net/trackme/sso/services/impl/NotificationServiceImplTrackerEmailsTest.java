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

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.trackme.sso.config.AppProperties;
import net.trackme.sso.dao.entity.RoleEntity;
import net.trackme.sso.dao.entity.UserEntity;
import net.trackme.sso.dao.repository.UserRepository;
import net.trackme.sso.messaging.MeetingReminderEvent;
import net.trackme.sso.messaging.TeamCardEventsListener;
import net.trackme.sso.services.EmailRecipient;
import net.trackme.sso.services.EmailService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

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

  @Test
  void defaultRemindersRespectGlobalEmailSwitch() {
    var recipient = user("anna", "anna@example.com", "TRACKER");
    when(users.findByUsername("anna")).thenReturn(Optional.of(recipient));
    var listener = new TeamCardEventsListener(notificationService);
    var event = new MeetingReminderEvent(UUID.randomUUID(), "Team", "anna", "Anna",
        OffsetDateTime.parse("2026-10-15T10:00:00+07:00"), "link", 3);
    var record = new ConsumerRecord<>("meeting-reminder", 0, 0, "key", event);

    listener.onMeetingReminderEvent(record);
    verifyNoInteractions(emailService);
    appProperties.getNotifications().setTrackerEmailsEnabled(true);
    listener.onMeetingReminderEvent(record);
    verify(emailService).sendMail(eq(recipient.getEmail()), eq(FROM), any(),
        eq("email-meeting-reminder.html"), anyMap());
  }

  @ParameterizedTest
  @ValueSource(strings = {"TRACKER", "ADMIN"})
  void onlyScheduledRemindersFollowRecipientPreference(String role) {
    appProperties.getNotifications().setTrackerEmailsEnabled(true);
    var recipient = user("anna", "anna@example.com", role);
    when(users.findByUsername("anna")).thenReturn(Optional.of(recipient));
    var listener = new TeamCardEventsListener(notificationService);
    var start = OffsetDateTime.parse("2026-10-15T10:00:00+07:00");
    var meetingId = UUID.randomUUID();

    recipient.setMeetingRemindersEnabled(false);
    for (int days : List.of(3, 1)) {
      var event = new MeetingReminderEvent(meetingId, "Team", "anna", "Anna", start, "link", days);
      listener.onMeetingReminderEvent(new ConsumerRecord<>("meeting-reminder", 0, 0, "key", event));
    }
    verifyNoInteractions(emailService);

    notificationService.sendMeetingEmailByUsername("anna", "Team", "link", start,
        "email-meeting-invite.html", "Invite", Map.of());
    verify(emailService).sendMail(eq(recipient.getEmail()), eq(FROM), any(),
        eq("email-meeting-invite.html"), anyMap());

    recipient.setMeetingRemindersEnabled(true);
    var event = new MeetingReminderEvent(meetingId, "Team", "anna", "Anna", start, "link", 1);
    listener.onMeetingReminderEvent(new ConsumerRecord<>("meeting-reminder", 0, 0, "key", event));
    verify(emailService).sendMail(eq(recipient.getEmail()), eq(FROM), any(),
        eq("email-meeting-reminder.html"), anyMap());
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
