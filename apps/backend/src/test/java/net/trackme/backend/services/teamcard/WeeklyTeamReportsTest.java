package net.trackme.backend.services.teamcard;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import net.trackme.backend.configuration.AppProperties;
import net.trackme.backend.messaging.TeamCardLowGradeSummaryEvent;
import net.trackme.backend.messaging.TeamCardSummaryEvent;
import org.junit.jupiter.api.Test;

class WeeklyTeamReportsTest {

    @Test
    void teamLinkHandlesFrontendUrlWithTrailingSlash() {
        var properties = new AppProperties();
        properties.setAppUrl("https://trackme.example.org/");
        var reports = new WeeklyTeamReports(null, null, null, properties);
        var teamId = UUID.randomUUID();
        var row = TeamCardLowGradeSummaryEvent.builder()
                .teamCardId(teamId)
                .teamCardName("Команда")
                .averageGrade(BigDecimal.ZERO)
                .build();

        assertThat(reports.lowGradeCsv(List.of(row)))
                .contains("https://trackme.example.org/teamcard/" + teamId);
    }

    @Test
    void missingTeamIdLeavesTheTeamLinkCellEmpty() {
        var properties = new AppProperties();
        properties.setAppUrl("https://trackme.example.org");
        var reports = new WeeklyTeamReports(null, null, null, properties);
        var row = TeamCardSummaryEvent.builder()
                .teamCardName("Команда")
                .meetingLink("https://meet.example.org/1")
                .build();

        assertThat(reports.missedMeetingsCsv(List.of(row)))
                .contains("Ссылка на команду\r\n")
                .endsWith("\"https://meet.example.org/1\";\"\"\r\n");
    }
}
