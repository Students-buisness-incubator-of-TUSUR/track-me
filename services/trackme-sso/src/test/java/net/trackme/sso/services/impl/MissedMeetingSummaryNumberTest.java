package net.trackme.sso.services.impl;

import net.trackme.sso.config.AppProperties;
import net.trackme.sso.dao.entity.RoleEntity;
import net.trackme.sso.dao.entity.UserEntity;
import net.trackme.sso.dao.repository.UserRepository;
import net.trackme.sso.services.EmailService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MissedMeetingSummaryNumberTest {
    @Test
    void summaryUsesMeetingNumbersFromTeamCardsAfterSorting() {
        UserRepository users = mock(UserRepository.class);
        EmailService emailService = mock(EmailService.class);
        var properties = new AppProperties();
        properties.getMail().setFrom("noreply@trackme.test");
        properties.getMail().setSubject("TrackMe");
        properties.getMail().setSummarySendRoles(List.of("ADMIN"));

        var role = new RoleEntity();
        role.setCode("ADMIN");
        var admin = new UserEntity();
        admin.setEmail("admin@trackme.test");
        admin.setFullName("Администратор");
        admin.setActive(true);
        admin.setRoles(Set.of(role));
        when(users.findAll()).thenReturn(List.of(admin));

        var notificationService = new NotificationServiceImpl(users, properties, emailService);
        notificationService.sendTeamCardSummary(List.of(
                meeting("Бета", "08", "https://example.test/beta/8"),
                meeting("Альфа", "12", "https://example.test/alpha/12"),
                meeting("Альфа", "08", "https://example.test/alpha/8")));

        ArgumentCaptor<Map<String, Object>> variables = ArgumentCaptor.captor();
        verify(emailService).sendMail(eq("admin@trackme.test"), eq("noreply@trackme.test"), anyString(),
                eq("email-not-happened-meetings-summary.html"), variables.capture());
        assertEquals(String.join("<br><br>",
                "1. Поток: Поток - Команда: Альфа - Трекер: Не назначен - Встреча: 12"
                        + "<br>Ссылка на встречу: https://example.test/alpha/12",
                "2. Поток: Поток - Команда: Альфа - Трекер: Не назначен - Встреча: 08"
                        + "<br>Ссылка на встречу: https://example.test/alpha/8",
                "3. Поток: Поток - Команда: Бета - Трекер: Не назначен - Встреча: 08"
                        + "<br>Ссылка на встречу: https://example.test/beta/8"), variables.getValue().get("summary"));
    }

    private static Map<String, String> meeting(String team, String number, String link) {
        return Map.of("streamName", "Поток", "teamCardName", team,
                "meetingNumber", number, "meetingLink", link);
    }
}
