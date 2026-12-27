package net.trackme.backend.rest.api.admin;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.io.ByteArrayInputStream;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.springframework.test.web.servlet.ResultMatcher;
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
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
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
        weeklyTeamReports.archiveLowGrade(Instant.now(), rows);

        mockMvc.perform(get(REPORTS + "/low-grade").param("period", "PREVIOUS"))
                .andExpect(status().isOk())
                .andExpect(downloadName("Сводка низкий рейтинг — прошлая неделя.xlsx"))
                .andExpect(workbookContains("Команда", "Средний рейтинг"));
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
                .andExpect(result -> {
                    var bytes = result.getResponse().getContentAsByteArray();
                    try (var workbook = WorkbookFactory.create(new ByteArrayInputStream(bytes))) {
                        var sheet = workbook.getSheetAt(0);
                        assertThat(sheet.getPhysicalNumberOfRows()).isEqualTo(3);
                        assertThat(sheet.getRow(2).getCell(0).getStringCellValue()).isEqualTo("Своя команда");
                    }
                });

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
                    .andExpect(downloadName("Сводка низкий рейтинг — текущая неделя.xlsx"))
                    .andExpect(workbookContains(own.getName(), "Средний рейтинг"))
                    .andExpect(result -> assertThat(workbookText(result.getResponse().getContentAsByteArray()))
                            .doesNotContain(other.getName(), "/teamcard/" + other.getId()));
        } finally {
            teamCards.deleteAll(List.of(own, other));
        }
    }

    @Test
    @WithMockUser(roles = "SUPER_ADMIN")
    void missedMeetingArchiveEscapesCsvFields() throws Exception {
        var teamId = UUID.randomUUID();
        var row = TeamCardSummaryEvent.builder()
                .teamCardId(teamId)
                .teamCardName("  =1+1")
                .streamName("Поток; \"А\"")
                .meetingNumber("01")
                .meetingLink("https://example.org/meeting")
                .build();
        weeklyTeamReports.archiveMissedMeetings(Instant.now(), List.of(row));

        mockMvc.perform(get(REPORTS + "/missed-meetings").param("period", "PREVIOUS"))
                .andExpect(status().isOk())
                .andExpect(downloadName("Сводка пропущенные встречи — прошлая неделя.xlsx"))
                .andExpect(result -> {
                    var bytes = result.getResponse().getContentAsByteArray();
                    try (var workbook = WorkbookFactory.create(new ByteArrayInputStream(bytes))) {
                        assertThat(workbook.getSheetAt(0).getRow(2).getCell(3).getStringCellValue()).isEqualTo("01");
                    }
                })
                .andExpect(workbookContains("Номер встречи", "Открыть команду", "Открыть встречу", "/teamcard/" + teamId,
                        "'  =1+1", "Поток; \"А\"", "https://example.org/meeting"));
    }

    private static ResultMatcher downloadName(String name) {
        return result -> assertThat(ContentDisposition.parse(
                result.getResponse().getHeader(HttpHeaders.CONTENT_DISPOSITION)).getFilename()).isEqualTo(name);
    }

    private static ResultMatcher workbookContains(String... values) {
        return result -> assertThat(workbookText(result.getResponse().getContentAsByteArray())).contains(values);
    }

    private static String workbookText(byte[] bytes) throws java.io.IOException {
        try (var workbook = WorkbookFactory.create(new ByteArrayInputStream(bytes))) {
            var sheet = workbook.getSheetAt(0);
            assertThat(sheet.getNumMergedRegions()).isEqualTo(1);
            var formatter = new DataFormatter();
            var text = new StringBuilder();
            for (var row : sheet) {
                for (var cell : row) {
                    text.append(formatter.formatCellValue(cell)).append('\n');
                    if (cell.getHyperlink() != null) {
                        text.append(cell.getHyperlink().getAddress()).append('\n');
                    }
                }
            }
            return text.toString();
        }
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
                organization.toString(), "Организация", UUID.randomUUID());
    }

    @Test
    @WithMockUser(roles = "TRACKER")
    void trackerCannotDownloadReports() throws Exception {
        mockMvc.perform(get(REPORTS + "/low-grade")).andExpect(status().isForbidden());
        mockMvc.perform(get(REPORTS + "/missed-meetings")).andExpect(status().isForbidden());
    }
}
