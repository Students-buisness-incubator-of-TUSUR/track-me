package net.trackme.backend.rest.api.admin;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.trackme.backend.BaseApplicationTest;
import net.trackme.backend.domain.ReadinessLevel;
import net.trackme.backend.domain.TeamCard;
import net.trackme.backend.messaging.TeamCardLowGradeSummaryEvent;
import net.trackme.backend.messaging.TeamCardSummaryEvent;
import net.trackme.backend.models.TeamCardStatus;
import net.trackme.backend.repos.TeamCardsRepository;
import net.trackme.backend.repos.WeeklyTeamReportRepository;
import net.trackme.backend.services.teamcard.WeeklyTeamReports;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.context.support.WithMockUser;

class WeeklyTeamReportControllerTest extends BaseApplicationTest {
    private static final String REPORTS = "/api/v1/admin/reports";

    @Autowired
    private WeeklyTeamReports weeklyTeamReports;

    @Autowired
    private WeeklyTeamReportRepository repository;

    @Autowired
    private TeamCardsRepository teamCards;

    @BeforeEach
    @AfterEach
    void clearReports() {
        repository.deleteAllInBatch();
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void previousReportDownloadsArchivedRows() throws Exception {
        var rows = List.of(lowGradeRow("Команда", UUID.randomUUID()));
        var csv = WeeklyTeamReports.lowGradeCsv(rows);
        weeklyTeamReports.archiveLowGrade(Instant.now(), rows);

        mockMvc.perform(get(REPORTS + "/low-grade").param("period", "PREVIOUS"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"low-grade-previous.csv\""))
                .andExpect(content().bytes(csv.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    @WithMockUser(roles = "SUPER_ADMIN")
    void emptyArchiveIsDifferentFromMissingArchive() throws Exception {
        var request = get(REPORTS + "/missed-meetings").param("period", "PREVIOUS");
        mockMvc.perform(request).andExpect(status().isNotFound());

        weeklyTeamReports.archiveMissedMeetings(Instant.now(), List.of());

        mockMvc.perform(request).andExpect(status().isNoContent());
    }

    @Test
    void organizationAdminDownloadsOnlyOwnArchivedRows() throws Exception {
        var ownOrganization = UUID.randomUUID();
        var own = lowGradeRow("Своя команда", ownOrganization);
        weeklyTeamReports.archiveLowGrade(Instant.now(), List.of(own,
                lowGradeRow("Другая команда", UUID.randomUUID())));

        mockMvc.perform(get(REPORTS + "/low-grade").param("period", "PREVIOUS")
                        .with(jwt().jwt(token -> token.claim("organization_id", ownOrganization.toString()))
                                .authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
                .andExpect(status().isOk())
                .andExpect(content().bytes(WeeklyTeamReports.lowGradeCsv(List.of(own)).getBytes(StandardCharsets.UTF_8)));

        mockMvc.perform(get(REPORTS + "/low-grade").param("period", "PREVIOUS")
                        .with(jwt().jwt(token -> token.claim("organization_id", UUID.randomUUID().toString()))
                                .authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
                .andExpect(status().isNoContent());
    }

    @Test
    void organizationAdminDownloadsOnlyOwnCurrentRows() throws Exception {
        var organization = UUID.randomUUID();
        var own = saveLowGradeTeam("Команда для своего отчёта", organization);
        var other = saveLowGradeTeam("Команда другой организации", UUID.randomUUID());
        try {
            mockMvc.perform(get(REPORTS + "/low-grade")
                            .with(jwt().jwt(token -> token.claim("organization_id", organization.toString()))
                                    .authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString(own.getName())))
                    .andExpect(content().string(not(containsString(other.getName()))));
        } finally {
            teamCards.deleteAll(List.of(own, other));
        }
    }

    @Test
    @WithMockUser(roles = "SUPER_ADMIN")
    void missedMeetingArchiveEscapesCsvFields() throws Exception {
        var row = TeamCardSummaryEvent.builder()
                .teamCardName("  =1+1")
                .streamName("Поток; \"А\"")
                .meetingNumber("1")
                .meetingLink("https://example.org/meeting")
                .build();
        weeklyTeamReports.archiveMissedMeetings(Instant.now(), List.of(row));

        mockMvc.perform(get(REPORTS + "/missed-meetings").param("period", "PREVIOUS"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(
                        "\"'  =1+1\";\"Поток; \"\"А\"\"\";\"Не назначен\";\"1\";\"https://example.org/meeting\"")));
    }

    @Test
    @WithMockUser(roles = "SUPER_ADMIN")
    void lowGradeArchiveUsesTheMailOrderAndTrackerName() throws Exception {
        var rows = List.of(
                new TeamCardLowGradeSummaryEvent("Бета", "Поток", new BigDecimal("0.20"),
                        "Иванов Иван Иванович", null, null),
                new TeamCardLowGradeSummaryEvent("Alpha", "Поток", new BigDecimal("0.10"),
                        "Петров Пётр Петрович", null, null));
        weeklyTeamReports.archiveLowGrade(Instant.now(), rows);

        mockMvc.perform(get(REPORTS + "/low-grade").param("period", "PREVIOUS"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(
                        "\"Alpha\";\"Поток\";\"Петров Пётр\";\"0.10\"\r\n"
                                + "\"Бета\";\"Поток\";\"Иванов Иван\";\"0.20\"")));
    }

    private TeamCard saveLowGradeTeam(String name, UUID organization) {
        var team = TeamCard.builder().name(name).enabled(true).username("tracker")
                .meetingRoomLink("https://example.org/meeting")
                .readinessLevel(ReadinessLevel.LEVEL_2).streams(Set.of(stream))
                .status(TeamCardStatus.MANY_ISSUES).averageGrade(BigDecimal.ZERO).build();
        team.setOrganizationId(organization);
        return teamCards.save(team);
    }

    private TeamCardLowGradeSummaryEvent lowGradeRow(String team, UUID organization) {
        return new TeamCardLowGradeSummaryEvent(team, "Поток", new BigDecimal("0.20"), "Трекер",
                organization.toString(), "Организация");
    }

    @Test
    @WithMockUser(roles = "TRACKER")
    void trackerCannotDownloadReports() throws Exception {
        mockMvc.perform(get(REPORTS + "/low-grade")).andExpect(status().isForbidden());
        mockMvc.perform(get(REPORTS + "/missed-meetings")).andExpect(status().isForbidden());
    }
}
