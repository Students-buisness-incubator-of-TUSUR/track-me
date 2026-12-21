package net.trackme.backend.repositories;

import net.trackme.backend.AbstractIntegrationTest;
import net.trackme.backend.domain.ReadinessLevel;
import net.trackme.backend.domain.Stream;
import net.trackme.backend.domain.TeamCard;
import net.trackme.backend.models.TeamCardStatus;
import net.trackme.backend.repos.StreamRepository;
import net.trackme.backend.repos.TeamCardsRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;


import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = "MEETING_DB_SCHEMA=meeting_report_test")
@Transactional
@ActiveProfiles("test")
class TeamCardsRepositoryTest extends AbstractIntegrationTest {

    @Autowired
    private TeamCardsRepository teamCardsRepository;

    @Autowired
    private StreamRepository streamRepository;

    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    @Test
    void excludesOnlyCompletedMeetingsStrictlyBetweenStages() {
        var day = java.time.LocalDate.of(2027, 1, 4);
        stream2024.setTrackingStages(java.util.List.of(
                new net.trackme.backend.domain.TrackingStage(day, day.plusDays(2)),
                new net.trackme.backend.domain.TrackingStage(day.plusDays(5), day.plusDays(8))));
        streamRepository.saveAndFlush(stream2024);
        saveTeamCard("gap-user", "Gap test", 0.5, stream2024, stream2025);
        teamCardsRepository.flush();
        var card = teamCardsRepository.findByUsername("gap-user").getFirst();
        card.setMeetingsCompletedCount(12);
        teamCardsRepository.flush();
        jdbc.execute("create schema if not exists meeting_report_test");
        jdbc.execute("""
                create table if not exists meeting_report_test.meeting (
                    id uuid primary key, team_card_id uuid, start_date timestamptz, status varchar(32))
                """);
        jdbc.execute("""
                create table if not exists meeting_report_test.meeting_stream (
                    meeting_id uuid not null, stream_id uuid not null, primary key (meeting_id, stream_id))
                """);
        for (int offset = 2; offset <= 5; offset++) {
            var id = java.util.UUID.randomUUID();
            var time = day.plusDays(offset).atStartOfDay(java.time.ZoneId.of("Asia/Tomsk"));
            jdbc.update("insert into meeting_report_test.meeting (id, team_card_id, start_date, status) values (?,?,?,?)",
                    id, card.getId(), time.toOffsetDateTime(), offset == 4 ? "SCHEDULED" : "COMPLETED");
            jdbc.update("insert into meeting_report_test.meeting_stream (meeting_id, stream_id) values (?,?)",
                    id, stream2024.getId());
            if (offset != 4) {
                jdbc.update("insert into backend.meeting_grade (id, team_card_id, meeting_id, grade) values (?,?,?,?)",
                        java.util.UUID.randomUUID(), card.getId(), id, offset == 3 ? 0 : 1);
            }
        }
        var otherMeeting = java.util.UUID.randomUUID();
        var duringGap = day.plusDays(3).atStartOfDay(java.time.ZoneId.of("Asia/Tomsk")).toOffsetDateTime();
        jdbc.update("insert into meeting_report_test.meeting (id, team_card_id, start_date, status) values (?,?,?,?)",
                otherMeeting, card.getId(), duringGap, "COMPLETED");
        jdbc.update("insert into meeting_report_test.meeting_stream (meeting_id, stream_id) values (?,?)",
                otherMeeting, stream2025.getId());
        jdbc.update("insert into backend.meeting_grade (id, team_card_id, meeting_id, grade) values (?,?,?,?)",
                java.util.UUID.randomUUID(), card.getId(), otherMeeting, 2);

        Specification<TeamCard> filter = (root, query, cb) -> cb.equal(root.get("id"), card.getId());
        var originalSearchPath = jdbc.queryForObject("select current_setting('search_path')", String.class);
        var changes = teamCardsRepository.reportAdjustments(filter);
        assertThat(jdbc.queryForObject("select current_setting('search_path')", String.class))
                .isEqualTo(originalSearchPath);
        assertThat(changes.get(card.getId()).completedMeetings()).isEqualTo(3);
        assertThat(card.getMeetingsCompletedCount()).isEqualTo(12);
        assertThat(changes.get(card.getId()).grade()).isEqualByComparingTo("1.33");
        assertThat(teamCardsRepository.getAverageGradesByUser(filter)).containsEntry("gap-user", 0.5);
        assertThat(card.getAverageGrade()).isEqualByComparingTo("0.5");
        assertThat(teamCardsRepository.reportAdjustments((root, query, cb) -> cb.disjunction())).isEmpty();

        // The meeting service still has the old links when the team moves.
        card.addStream(stream2025);
        teamCardsRepository.saveAndFlush(card);
        assertThat(teamCardsRepository.reportAdjustments(filter).get(card.getId()).completedMeetings()).isEqualTo(3);

        jdbc.update("""
                insert into meeting_report_test.meeting_stream (meeting_id, stream_id)
                select id, ? from meeting_report_test.meeting where team_card_id = ?
                on conflict do nothing
                """, stream2025.getId(), card.getId());
        assertThat(teamCardsRepository.reportAdjustments(filter)).isEmpty();

        stream2025.setTrackingStages(stream2024.getTrackingStages());
        streamRepository.saveAndFlush(stream2025);
        assertThat(teamCardsRepository.reportAdjustments(filter).get(card.getId()).completedMeetings()).isEqualTo(2);
    }

    private Stream stream2024;
    private Stream stream2025;

    @Test
    void streamRequirementExcludesOrphansBeforePaginationWithoutDuplicatingTeams() {
        saveTeamCard("tracker1", "Orphan", 1.0);
        saveTeamCard("tracker1", "Linked", 2.0, stream2024);
        var both = TeamCard.builder().username("tracker1").name("Multiple streams").status(TeamCardStatus.OK)
            .meetingRoomLink("https://example.com").readinessLevel(ReadinessLevel.LEVEL_1)
            .streams(Set.of(stream2024, stream2025)).build();
        teamCardsRepository.saveAndFlush(both);

        var firstPage = teamCardsRepository.findAll(
            net.trackme.backend.domain.spec.TeamCardSpecification.hasStream(),
            org.springframework.data.domain.PageRequest.of(0, 1));
        var secondPage = teamCardsRepository.findAll(
            net.trackme.backend.domain.spec.TeamCardSpecification.hasStream(),
            org.springframework.data.domain.PageRequest.of(1, 1));

        assertThat(firstPage.getTotalElements()).isEqualTo(2);
        assertThat(firstPage.getTotalPages()).isEqualTo(2);
        assertThat(java.util.stream.Stream.concat(firstPage.stream(), secondPage.stream()).map(TeamCard::getName))
            .containsExactlyInAnyOrder("Linked", "Multiple streams");
    }

    @BeforeEach
    void setUp() {
        teamCardsRepository.deleteAll();
        streamRepository.deleteAll();

        stream2024 = streamRepository.save(Stream.builder().name("Поток 2024").build());
        stream2025 = streamRepository.save(Stream.builder().name("Поток 2025").build());
    }

    @Test
    void getAverageGradesByUser_shouldCalculateCorrectAverages() {
        // Arrange
        saveTeamCard("tracker1", "Team A", 4.0);
        saveTeamCard("tracker1", "Team B", 5.0);
        saveTeamCard("tracker2", "Team C", 3.0);

        // Act
        Map<String, Double> results = teamCardsRepository.getAverageGradesByUser(null);

        // Assert
        assertThat(results).hasSize(2);
        assertThat(results).containsEntry("tracker1", 4.5);
        assertThat(results).containsEntry("tracker2", 3.0);
    }

    @Test
    void getAverageGradesByUser_withSpecification_shouldFilterDataBeforeAggregation() {
        // Arrange
        saveTeamCard("tracker1", "Apple", 5.0);
        saveTeamCard("tracker1", "Banana", 1.0);
        saveTeamCard("tracker2", "Apple Pie", 4.0);

        Specification<TeamCard> spec = (root, query, cb) ->
                cb.like(root.get("name"), "%Apple%");

        // Act
        Map<String, Double> results = teamCardsRepository.getAverageGradesByUser(spec);

        assertThat(results).containsEntry("tracker1", 5.0);
        assertThat(results).containsEntry("tracker2", 4.0);
        assertThat(results).hasSize(2);
    }

    @Test
    void getAverageGradesByUser_shouldReturnEmptyMapWhenNoData() {
        // Act
        Map<String, Double> results = teamCardsRepository.getAverageGradesByUser(null);

        // Assert
        assertThat(results).isEmpty();
    }

    @Test
    void getAverageGradesByUser_shouldHandleNullGradesAsZero() {
        // Arrange
        saveTeamCard("tracker1", "No Grade Team", null);

        // Act
        Map<String, Double> results = teamCardsRepository.getAverageGradesByUser(null);

        // Assert
        assertThat(results).containsEntry("tracker1", 0.0);
    }

    @Test
    void getAverageGradesByUser_withStreamFilter_shouldCalculateTrackerRatingForSpecificStream() {
        // Arrange
        saveTeamCard("ivanov", "Alpha", 5.0, stream2024);
        saveTeamCard("ivanov", "Beta", 3.0, stream2025);
        saveTeamCard("petrov", "Gamma", 4.0, stream2024);

        // Act & Assert
        Map<String, Double> allTimeGrades = teamCardsRepository.getAverageGradesByUser(null);
        assertThat(allTimeGrades).containsEntry("ivanov", 4.0);
        assertThat(allTimeGrades).containsEntry("petrov", 4.0);

        Specification<TeamCard> spec2024 = (root, query, cb) ->
                cb.equal(root.join("streams").get("name"), "Поток 2024");

        Map<String, Double> grades2024 = teamCardsRepository.getAverageGradesByUser(spec2024);
        assertThat(grades2024).containsEntry("ivanov", 5.0);
        assertThat(grades2024).containsEntry("petrov", 4.0);

        Specification<TeamCard> spec2025 = (root, query, cb) ->
                cb.equal(root.join("streams").get("name"), "Поток 2025");

        Map<String, Double> grades2025 = teamCardsRepository.getAverageGradesByUser(spec2025);
        assertThat(grades2025).containsEntry("ivanov", 3.0);
        assertThat(grades2025).doesNotContainKey("petrov");
    }

    private void saveTeamCard(String username, String teamName, Double grade, Stream... streams) {
        teamCardsRepository.save(TeamCard.builder()
                .username(username)
                .name(teamName)
                .status(TeamCardStatus.OK)
                .readinessLevel(ReadinessLevel.LEVEL_3)
                .meetingRoomLink("https://test-link.com")
                .averageGrade(grade == null ? null : BigDecimal.valueOf(grade))
                .streams(new HashSet<>(Set.of(streams)))
                .enabled(true)
                .build());
    }

}
