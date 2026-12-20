package net.trackme.sso.services.impl;

import java.text.Collator;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.util.HtmlUtils;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.trackme.sso.config.AppProperties;
import net.trackme.sso.dao.entity.UserEntity;
import net.trackme.sso.dao.repository.UserRepository;
import net.trackme.sso.services.EmailRecipient;
import net.trackme.sso.services.EmailService;
import net.trackme.sso.services.NotificationService;

@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationServiceImpl implements NotificationService {

    private static final String NOT_ASSIGNED = "Не назначен";
    private static final String FIELD_TEAM_CARD_NAME = "teamCardName";
    private static final String FIELD_STREAM_NAME = "streamName";
    private static final String FIELD_TRACKER_FULL_NAME = "trackerFullName";
    private static final String FIELD_MEETING_LINK = "meetingLink";
    private static final String FIELD_AVERAGE_GRADE = "averageGrade";
    private static final String FIELD_MEETING_NUMBER = "meetingNumber";
    private static final String FIELD_FULL_NAME = "fullName";
    private static final String FIELD_TEAM_NAME = "teamName";
    private static final String FIELD_MEETING_DATE = "meetingDate";
    private static final String FIELD_APP_NAME = "appName";
    private static final String FIELD_SUPPORT_EMAIL = "supportEmail";
    private static final String FIELD_ORGANIZATION_ID = "organizationId";

    private static final Collator RUSSIAN_COLLATOR = Collator.getInstance(Locale.of("ru", "RU"));

    private final UserRepository userRepository;

    private final AppProperties appProperties;

    private final EmailService emailService;

    @Override
    public void sendMeetingNotHappenedNotification(String teamCardUsername,
                                                   String teamCardName,
                                                   String streamName,
                                                   String meetingLink,
                                                   String trackerFullName) {
        var emailTo = userRepository.findByUsername(teamCardUsername)
                .orElseThrow();
        if (!shouldSendTrackerEmail(emailTo)) {
            log.debug("Tracker emails are disabled; skipping not-happened notification for {}",
                    teamCardUsername);
            return;
        }

        String fullName = (trackerFullName != null && !trackerFullName.isBlank())
        ? getShortName(trackerFullName)
        : emailTo.getFullName();

        emailService.sendMail(
                emailTo.getEmail(),
                appProperties.getMail().getFrom(),
                "[" + appProperties.getMail().getSubject() + "] Пропущена встреча",
                "email-meeting-not-happened.html",
                Map.of(
                        "email", emailTo,
                        FIELD_FULL_NAME, fullName,
                        FIELD_APP_NAME, appProperties.getMail().getSubject(),
                        FIELD_SUPPORT_EMAIL, appProperties.getMail().getFrom(),
                        FIELD_TEAM_CARD_NAME, teamCardName,
                        FIELD_STREAM_NAME, streamName,
                        FIELD_MEETING_LINK, meetingLink));
    }

    @Override
    public void sendTeamCardSummary(
            List<Map<String, String>> teamCardSummaryEvents) {
        String subject = "[" + appProperties.getMail().getSubject() + "] Сводка по пропущенным встречам";
        String templateName = "email-not-happened-meetings-summary.html";

        // Формируем отдельную сводку для каждой организации, чтобы не раскрывать данные между арендаторами
        for (var entry : groupByOrganization(teamCardSummaryEvents).entrySet()) {
            String summary = buildTeamCardSummary(entry.getValue());
            sendMessageToAnyEmails(subject, templateName, summary, entry.getKey());
        }
    }

    private String buildTeamCardSummary(
            List<Map<String, String>> teamCardSummaryEvents) {
        // Группируем по потокам
        Map<String, List<Map<String, String>>> groupedByStream = groupAndSortByStream(teamCardSummaryEvents);

        List<String> infos = new ArrayList<>();

        for (var entry : groupedByStream.entrySet()) {
            String streamName = entry.getKey();
            List<Map<String, String>> streamEvents = entry.getValue();

            int rowNumber = 1;

            for (var event : streamEvents) {
                String trackerInfo = getShortName(event.getOrDefault(FIELD_TRACKER_FULL_NAME, NOT_ASSIGNED));
                String meetingNumber = event.get(FIELD_MEETING_NUMBER);

                var info = String.format("%d. Поток: %s - Команда: %s - Трекер: %s - Встреча: %s<br>Ссылка на встречу: %s",
                        rowNumber,
                        streamName,
                        event.get(FIELD_TEAM_CARD_NAME),
                        trackerInfo,
                        StringUtils.hasText(meetingNumber) ? HtmlUtils.htmlEscape(meetingNumber) : "не указан",
                        event.get(FIELD_MEETING_LINK));
                rowNumber++;
                infos.add(info);
            }
        }

        return String.join("<br><br>", infos);
    }

    @Override
    public void sendTeamCardLowGradeSummary(
            List<Map<String, String>> teamCardLowGradeSummaryEvents) {
        String subject = "[" + appProperties.getMail().getSubject() + "] Сводка по командам с низким рейтингом";
        String templateName = "email-team-card-low-grade-summary.html";

        // Формируем отдельную сводку для каждой организации, чтобы не раскрывать данные между арендаторами
        for (var entry : groupByOrganization(teamCardLowGradeSummaryEvents).entrySet()) {
            String summary = buildTeamCardLowGradeSummary(entry.getValue());
            sendMessageToAnyEmails(subject, templateName, summary, entry.getKey());
        }
    }

    private String buildTeamCardLowGradeSummary(
            List<Map<String, String>> teamCardLowGradeSummaryEvents) {
        // Группируем по потокам
        Map<String, List<Map<String, String>>> groupedByStream = groupAndSortByStream(teamCardLowGradeSummaryEvents);

        List<String> infos = new ArrayList<>();

        for (var entry : groupedByStream.entrySet()) {
            String streamName = entry.getKey();
            List<Map<String, String>> streamEvents = entry.getValue();

            int count = 1;

            for (var event : streamEvents) {
                String trackerInfo = getShortName(event.getOrDefault(FIELD_TRACKER_FULL_NAME, NOT_ASSIGNED));

                var info = String.format("%d. Поток: %s - Команда: %s - Трекер: %s - Рейтинг: %s",
                        count,
                        streamName,
                        event.get(FIELD_TEAM_CARD_NAME),
                        trackerInfo,
                        event.get(FIELD_AVERAGE_GRADE));
                count++;
                infos.add(info);
            }
        }

        return String.join("<br><br>", infos);
    }

    /**
     * Группирует события по потокам и сортирует команды внутри потока по алфавиту
     * (сначала английские названия, потом русские).
     */
    private Map<String, List<Map<String, String>>> groupAndSortByStream(
            List<Map<String, String>> events) {

        // Группируем по streamName, сохраняя порядок потоков
        Map<String, List<Map<String, String>>> grouped = new LinkedHashMap<>();

        for (var event : events) {
            String streamName = event.get(FIELD_STREAM_NAME);
            grouped.computeIfAbsent(streamName, k -> new ArrayList<>()).add(event);
        }

        // Сортируем команды внутри каждого потока
        for (var entry : grouped.entrySet()) {
            List<Map<String, String>> streamTeams = entry.getValue();
            streamTeams.sort((a, b) -> {
                String nameA = a.getOrDefault(FIELD_TEAM_CARD_NAME, "");
                String nameB = b.getOrDefault(FIELD_TEAM_CARD_NAME, "");
                return compareNamesAlphabetically(nameA, nameB);
            });
        }

        return grouped;
    }

    /**
     * Сравнивает названия: сначала английские (по алфавиту), потом русские (по алфавиту UTF-8).
     */
    private int compareNamesAlphabetically(String name1, String name2) {
        if (name1 == null) return 1;
        if (name2 == null) return -1;

        boolean isEnglish1 = name1.matches("^[A-Za-z].*");
        boolean isEnglish2 = name2.matches("^[A-Za-z].*");

        if (isEnglish1 && !isEnglish2) {
            return -1; // Английское перед русским
        } else if (!isEnglish1 && isEnglish2) {
            return 1;  // Русское после английского
        } else {
            // Оба английские или оба русские — сортируем по алфавиту
            return RUSSIAN_COLLATOR.compare(name1, name2);
        }
    }

    /**
     * Делит события сводки по организациям.
     * События без идентификатора организации попадают в общую группу
     * и обрабатываются по прежним правилам (рассылка всем получателям),
     * чтобы сохранить совместимость со старыми сообщениями.
     */
    private Map<String, List<Map<String, String>>> groupByOrganization(
            List<Map<String, String>> events) {

        Map<String, List<Map<String, String>>> grouped = new LinkedHashMap<>();

        if (events.isEmpty()) {
            grouped.put(null, List.of());
            return grouped;
        }

        for (var event : events) {
            String organizationId = event.get(FIELD_ORGANIZATION_ID);
            String key = organizationId == null || organizationId.isBlank()
                    ? null
                    : organizationId;
            grouped.computeIfAbsent(key, k -> new ArrayList<>()).add(event);
        }

        return grouped;
    }

    private void sendMessageToAnyEmails(String subject, String templateName, String summary,
                                        String organizationId) {
        var emailTos = userRepository.findAll()
                .stream()
                .filter(userEntity -> userEntity
                        .getRoles()
                        .stream()
                        .anyMatch(roleEntity -> appProperties
                                .getMail()
                                .getSummarySendRoles()
                                .contains(roleEntity.getCode())))
                .filter(UserEntity::getActive)
                .filter(user -> user.getEmail() != null && !user.getEmail().isBlank())
                .filter(user -> isUserInOrganization(user, organizationId))
                .toList();

        if (emailTos.isEmpty()) {
            log.warn("No recipients with valid email for summary");
            return;
        }
        for (var emailTo : emailTos) {
            emailService.sendMail(
                    emailTo.getEmail(),
                    appProperties.getMail().getFrom(),
                    subject,
                    templateName,
                    Map.of(
                            "email", emailTo.getEmail(),
                            FIELD_FULL_NAME, emailTo.getFullName(),
                            FIELD_APP_NAME, appProperties.getMail().getSubject(),
                            FIELD_SUPPORT_EMAIL, appProperties.getMail().getFrom(),
                            "summary", summary));
        }
    }

    /**
     * Проверяет, что пользователь относится к указанной организации.
     * Если организация не задана (старый формат события), ограничение не применяется.
     */
    private boolean isUserInOrganization(UserEntity user, String organizationId) {
        if (organizationId == null) {
            return true;
        }
        return user.getOrganization() != null
                && user.getOrganization().getId() != null
                && organizationId.equals(user.getOrganization().getId().toString());
    }

    private static final ZoneId TOMSK_ZONE = ZoneId.of("Asia/Tomsk");
    private static final DateTimeFormatter DATE_FORMATTER =
            DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

    private String formatToTomsk(OffsetDateTime dateTime) {
        if (dateTime == null) return "";
        return dateTime.atZoneSameInstant(TOMSK_ZONE).format(DATE_FORMATTER);
    }

    @Override
    public void sendMeetingEmail(EmailRecipient recipient, String teamName,
                                 String meetingLink, OffsetDateTime meetingDate,
                                 String templateName, String subject,
                                 Map<String, Object> extraParams) {
        if (!appProperties.getNotifications().isTrackerEmailsEnabled()) {
            log.debug("Tracker emails are disabled; skipping meeting email to {}", recipient.email());
            return;
        }
        String formattedDate = formatToTomsk(meetingDate);
        Map<String, Object> vars = new java.util.HashMap<>();
        vars.put(FIELD_FULL_NAME, recipient.fullName());
        vars.put(FIELD_TEAM_NAME, teamName);
        vars.put(FIELD_MEETING_DATE, formattedDate);
        vars.put(FIELD_MEETING_LINK, meetingLink);
        vars.put(FIELD_APP_NAME, appProperties.getMail().getSubject());
        vars.put(FIELD_SUPPORT_EMAIL, appProperties.getMail().getFrom());
        vars.putAll(extraParams);
        emailService.sendMail(recipient.email(), appProperties.getMail().getFrom(),
                "[" + appProperties.getMail().getSubject() + "] " + subject,
                templateName, vars);
    }

    @Override
    public void sendMeetingEmailByUsername(String username, String teamName,
                                           String meetingLink, OffsetDateTime meetingDate,
                                           String templateName, String subject,
                                           Map<String, Object> extraParams) {
        userRepository.findByUsername(username).ifPresentOrElse(
                user -> {
                    if (REMINDER_TEMPLATE.equals(templateName) && !user.isMeetingRemindersEnabled()) {
                        return;
                    }
                    if (!shouldSendTrackerEmail(user)) {
                        log.debug("Tracker emails are disabled; skipping meeting email to username {}",
                                username);
                        return;
                    }
                    if (user.getEmail() == null || user.getEmail().isBlank()) {
                        log.warn("User {} has no email, skipping meeting email", username);
                        return;
                    }
                    sendMeetingEmail(new EmailRecipient(user.getEmail(),
                            user.getFullName() != null ? user.getFullName() : username),
                            teamName, meetingLink, meetingDate,
                            templateName, subject, extraParams);
                },
                () -> log.warn("User {} not found in SSO, skipping meeting email", username)
        );
    }

    private boolean shouldSendTrackerEmail(UserEntity user) {
        if (appProperties.getNotifications().isTrackerEmailsEnabled()) {
            return true;
        }
        var adminRoles = appProperties.getMail().getSummarySendRoles();
        return adminRoles != null && user.getRoles().stream()
                .anyMatch(role -> adminRoles.contains(role.getCode()));
    }

    private String getShortName(String fullName) {
        if (fullName == null || fullName.isBlank()) {
            return NOT_ASSIGNED;
        }
        String[] parts = fullName.trim().split(" ");
        if (parts.length >= 2) {
            return parts[0] + " " + parts[1];
        }
        return fullName;
    }

}
