package net.trackme.backend.services.teamcard;

import net.trackme.backend.BaseApplicationTest;
import net.trackme.backend.domain.ReadinessLevel;
import net.trackme.backend.domain.Stream;
import net.trackme.backend.domain.TeamCard;
import net.trackme.backend.domain.TrackingStage;
import net.trackme.backend.models.TeamCardStatus;
import net.trackme.backend.repos.TeamCardsRepository;
import net.trackme.backend.repos.WeeklyTeamReportRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.messaging.Message;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TeamCardSummaryServiceTest extends BaseApplicationTest {

    @Autowired
    private TeamCardsRepository teamCardsRepository;

    @Autowired
    private TeamCardSummaryService teamCardSummaryService;
    @Autowired
    private WeeklyTeamReports weeklyTeamReports;
    @Autowired
    private WeeklyTeamReportRepository weeklyTeamReportRepository;

    protected TeamCard teamCard;

    @BeforeEach
    void initUser() {
        stream = streamRepository.save(Stream.builder()
                .name("stream 1")
                .startDate(LocalDate.now().minusDays(1))
                .endDate(LocalDate.now().plusDays(1))
                .build());

        teamCard = teamCardsRepository.save(TeamCard.builder()
                .name("test team card")
                .enabled(true)
                .username("tracker")
                .readinessLevel(ReadinessLevel.LEVEL_2)
                .streams(Set.of(stream))
                .status(TeamCardStatus.MANY_ISSUES)
                .meetingRoomLink("meetingLink@gmail.com")
                .averageGrade(BigDecimal.ZERO)
                .build());
    }

    @AfterEach
    void deleteUser() {
        streamRepository.deleteAllInBatch();
        teamCardsRepository.deleteAllInBatch();
    }

    @Test
    void sendTeamCardsSummary_success() {
        // Arrange
        Map<String, String> meetingSummaryEvent =
                new LinkedHashMap<>();

        meetingSummaryEvent.put("teamCardId", String.valueOf(teamCard.getId()));
        meetingSummaryEvent.put("meetingNumber", "test meeting");
        meetingSummaryEvent.put("meetingLink", "test link");

        List<Map<String, String>> teamCardSummaryEvents =
                new ArrayList<>();
        teamCardSummaryEvents.add(meetingSummaryEvent);

        // Act
        teamCardSummaryService.sendTeamCardsSummary(Instant.now(), teamCardSummaryEvents);

        // Assert
        verify(kafkaTemplate).send(any(Message.class));
    }

    @Test
    void reportAboutTeamCardLowGrades_success() {
        // Act
        teamCardSummaryService.reportAboutTeamCardLowGrades();

        // Assert
        verify(kafkaTemplate).send(any(Message.class));
    }

    @Test
    void weeklyLowGradeSummaryIsArchivedWhenMeetingSchemaIsUnavailable() {
        weeklyTeamReportRepository.deleteAllInBatch();
        var today = LocalDate.now(ZoneId.of("Asia/Tomsk"));
        stream.setTrackingStages(List.of(new TrackingStage(today.minusDays(1), today.minusDays(1)),
                new TrackingStage(today.plusDays(1), today.plusDays(1))));
        streamRepository.saveAndFlush(stream);

        try {
            assertThrows(DataAccessException.class, teamCardSummaryService::buildLowGradeSummary);
            teamCardSummaryService.reportAboutTeamCardLowGrades();

            verify(kafkaTemplate).send(any(Message.class));
            assertThat(weeklyTeamReports.previous(WeeklyTeamReports.Kind.LOW_GRADE))
                    .hasValueSatisfying(csv -> assertThat(csv).contains(teamCard.getName()));
        } finally {
            weeklyTeamReportRepository.deleteAllInBatch();
        }
    }

    @Test
    void sendTeamCardsSummary_emptyList_shouldNotSend() {
        teamCardSummaryService.sendTeamCardsSummary(Instant.now(), List.of());
        // Проверяем, что kafka-продюсер не вызывался
        verify(kafkaTemplate, never()).send(any(Message.class));
    }

    @Test
    void sendTeamCardsSummary_teamCardNotFound_shouldSkipAndContinue() {
        var event = new LinkedHashMap<String, String>();
        event.put("teamCardId", UUID.randomUUID().toString());
        event.put("meetingNumber", "1");
        event.put("meetingLink", "http://test.com");
        
        // Не падает — просто логирует предупреждение
        teamCardSummaryService.sendTeamCardsSummary(Instant.now(), List.of(event));
        
        // Проверяем, что kafka-продюсер не вызывался (нет валидной карточки)
        verify(kafkaTemplate, never()).send(any(Message.class));
    }
}
