package net.trackme.backend.services.teamcard;

import jakarta.persistence.EntityManager;
import net.trackme.backend.domain.Stream;
import net.trackme.backend.domain.TeamCard;
import net.trackme.backend.messaging.TeamCardLowGradeSummaryEvent;
import net.trackme.backend.repos.TeamCardsRepository;
import net.trackme.backend.repos.TeamCardsRepositoryCustom.Adjustment;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.SliceImpl;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TeamCardLowGradeSummaryTest {

    @Mock
    private TeamCardsService teamCardsService;

    @Mock
    private TeamCardsRepository teamCardsRepository;

    @Mock
    private TeamCardEventsProducer teamCardEventsProducer;

    @Mock
    private EntityManager entityManager;

    @Mock
    private WeeklyTeamReports weeklyTeamReports;
    @Mock
    private PlatformTransactionManager transactions;

    @InjectMocks
    private TeamCardSummaryService summaryService;

    @Captor
    private ArgumentCaptor<List<TeamCardLowGradeSummaryEvent>> eventsCaptor;

    @Test
    void mixedTeams_includeOnlyNonExpelledTeamsWithLowGrades() {
        givenTeams(List.of(
                team("Low grade", "0", false),
                team("At threshold", "0.25", false),
                team("Expelled", "0.1", true),
                team("Above threshold", "0.26", false)));

        summaryService.reportAboutTeamCardLowGrades();

        verify(teamCardEventsProducer).sendTeamCardLowGradeSummaryEvent(eventsCaptor.capture());
        assertEquals(List.of(
                new TeamCardLowGradeSummaryEvent(
                        "Low grade", "Active stream", BigDecimal.ZERO, "Test tracker", null, null, null),
                new TeamCardLowGradeSummaryEvent(
                        "At threshold", "Active stream", new BigDecimal("0.25"), "Test tracker", null, null, null)),
                eventsCaptor.getValue());
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "0.25"})
    void expelledTeam_isExcludedRegardlessOfLowGrade(String grade) {
        givenTeams(List.of(team("Expelled", grade, true)));

        summaryService.reportAboutTeamCardLowGrades();

        verifyNoInteractions(teamCardEventsProducer);
    }

    @Test
    void allLowGradeTeamsExpelled_doesNotSendSummary() {
        givenTeams(List.of(
                team("Expelled zero", "0", true),
                team("Expelled at threshold", "0.25", true),
                team("Above threshold", "0.5", false)));

        summaryService.reportAboutTeamCardLowGrades();

        verifyNoInteractions(teamCardEventsProducer);
    }

    @Test
    void gradeAtThreshold_isIncludedButAboveThresholdIsExcluded() {
        givenTeams(List.of(
                team("At threshold", "0.25", false),
                team("Above threshold", "0.2501", false)));

        summaryService.reportAboutTeamCardLowGrades();

        verify(teamCardEventsProducer).sendTeamCardLowGradeSummaryEvent(eventsCaptor.capture());
        assertEquals(List.of("At threshold"), eventTeamNames());
    }

    @Test
    void summaryUsesGradeAfterRemovingMeetingsBetweenStages() {
        var excluded = team("Above threshold after correction", "0.1", false);
        excluded.setId(UUID.randomUUID());
        var included = team("Below threshold after correction", "0.8", false);
        included.setId(UUID.randomUUID());
        var correctedGrade = new BigDecimal("0.20");
        givenTeams(List.of(excluded, included));
        when(teamCardsRepository.reportAdjustments(any())).thenReturn(Map.of(
                excluded.getId(), new Adjustment(1, new BigDecimal("0.50")),
                included.getId(), new Adjustment(1, correctedGrade)));

        summaryService.reportAboutTeamCardLowGrades();

        verify(teamCardEventsProducer).sendTeamCardLowGradeSummaryEvent(eventsCaptor.capture());
        assertEquals(List.of(included.getName()), eventTeamNames());
        assertEquals(correctedGrade, eventsCaptor.getValue().getFirst().averageGrade());
    }

    @Test
    void restoredTeam_participatesInNextSummary() {
        var restoredTeam = team("Restored", "0.1", true);
        givenTeams(List.of(restoredTeam));

        summaryService.reportAboutTeamCardLowGrades();
        verifyNoInteractions(teamCardEventsProducer);

        restoredTeam.setPassive(false);
        summaryService.reportAboutTeamCardLowGrades();

        verify(teamCardEventsProducer).sendTeamCardLowGradeSummaryEvent(eventsCaptor.capture());
        assertEquals(List.of("Restored"), eventTeamNames());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void teamWithoutActiveStream_isExcluded(boolean hasInactiveStream) {
        var teamWithoutActiveStream = team("Without active stream", "0", false);
        teamWithoutActiveStream.setStreams(hasInactiveStream
                ? Set.of(Stream.builder()
                        .name("Ended stream")
                        .endDate(LocalDate.now(ZoneId.systemDefault()).minusDays(1))
                        .build())
                : Set.of());
        givenTeams(List.of(teamWithoutActiveStream));

        summaryService.reportAboutTeamCardLowGrades();

        verifyNoInteractions(teamCardEventsProducer);
    }

    @Test
    void nullPassive_isNotConsideredExpelled() {
        givenTeams(List.of(team("Legacy team", "0.1", null)));

        summaryService.reportAboutTeamCardLowGrades();

        verify(teamCardEventsProducer).sendTeamCardLowGradeSummaryEvent(eventsCaptor.capture());
        assertEquals(List.of("Legacy team"), eventTeamNames());
    }

    @Test
    void multiplePages_sendOneCombinedSummaryAfterReadingAllPages() {
        var teams = teams(21, false);
        var firstPage = PageRequest.of(0, 10, Sort.by("id"));
        givenPage(firstPage, teams.subList(0, 10), true);
        givenPage(firstPage.next(), teams.subList(10, 20), true);
        givenPage(firstPage.next().next(), teams.subList(20, 21), false);

        summaryService.reportAboutTeamCardLowGrades();

        var order = inOrder(teamCardsRepository, teamCardEventsProducer, entityManager);
        for (int page = 0; page < 3; page++) {
            order.verify(teamCardsRepository).findAllBy(firstPage.withPage(page));
            order.verify(teamCardsRepository).reportAdjustments(any());
            order.verify(entityManager).clear();
        }
        order.verify(teamCardEventsProducer)
                .sendTeamCardLowGradeSummaryEvent(eventsCaptor.capture());
        verifyNoMoreInteractions(teamCardsRepository, teamCardEventsProducer, entityManager);
        assertEquals(teams.stream().map(TeamCard::getName).toList(), eventTeamNames());
    }

    @Test
    void organizationFromTeamCard_isPropagatedToEvent() {
        var organizationId = UUID.randomUUID();
        var organizationTeam = team("Organization team", "0.1", false);
        organizationTeam.setOrganizationId(organizationId);
        organizationTeam.setOrganizationName("Organization");
        givenTeams(List.of(organizationTeam));

        summaryService.reportAboutTeamCardLowGrades();

        verify(teamCardEventsProducer).sendTeamCardLowGradeSummaryEvent(eventsCaptor.capture());
        var event = eventsCaptor.getValue().getFirst();
        assertEquals(organizationId.toString(), event.organizationId());
        assertEquals("Organization", event.organizationName());
    }

    @Test
    void organizationFromStream_isUsedWhenTeamCardHasNoOrganization() {
        var organizationId = UUID.randomUUID();
        var organizationTeam = team("Stream organization team", "0.1", false);
        organizationTeam.setStreams(Set.of(Stream.builder()
                .name("Active stream")
                .organizationId(organizationId)
                .organizationName("Stream organization")
                .build()));
        givenTeams(List.of(organizationTeam));

        summaryService.reportAboutTeamCardLowGrades();

        verify(teamCardEventsProducer).sendTeamCardLowGradeSummaryEvent(eventsCaptor.capture());
        var event = eventsCaptor.getValue().getFirst();
        assertEquals(organizationId.toString(), event.organizationId());
        assertEquals("Stream organization", event.organizationName());
    }

    @Test
    void fullyFilteredPage_doesNotStopFollowingPages() {
        var firstPage = PageRequest.of(0, 10, Sort.by("id"));
        givenPage(firstPage, teams(10, true), true);
        givenPage(firstPage.next(), List.of(
                team("Eligible", "0.25", false),
                team("Expelled", "0", true),
                team("Above threshold", "0.26", false)), false);

        summaryService.reportAboutTeamCardLowGrades();

        var order = inOrder(teamCardsRepository, teamCardEventsProducer, entityManager);
        order.verify(teamCardsRepository).findAllBy(firstPage);
        order.verify(teamCardsRepository).reportAdjustments(any());
        order.verify(entityManager).clear();
        order.verify(teamCardsRepository).findAllBy(firstPage.next());
        order.verify(teamCardsRepository).reportAdjustments(any());
        order.verify(entityManager).clear();
        order.verify(teamCardEventsProducer).sendTeamCardLowGradeSummaryEvent(eventsCaptor.capture());
        verifyNoMoreInteractions(teamCardsRepository, teamCardEventsProducer, entityManager);
        assertEquals(List.of("Eligible"), eventTeamNames());
    }

    @Test
    void sparsePagesWithDifferentTrackers_sendOneSummaryAcrossFilteredMiddlePage() {
        var firstPage = PageRequest.of(0, 10, Sort.by("id"));
        var firstBatch = teams(10, true);
        var firstTeam = firstBatch.getFirst();
        firstTeam.setPassive(false);
        firstTeam.setTrackerFullName("First tracker");
        var lastTeam = team("Last team", "0.25", false);
        lastTeam.setTrackerFullName("Second tracker");
        givenPage(firstPage, firstBatch, true);
        givenPage(firstPage.next(), teams(10, true), true);
        givenPage(firstPage.next().next(), List.of(lastTeam), false);

        summaryService.reportAboutTeamCardLowGrades();

        verify(teamCardEventsProducer).sendTeamCardLowGradeSummaryEvent(eventsCaptor.capture());
        verifyNoMoreInteractions(teamCardEventsProducer);
        assertEquals(List.of(firstTeam.getName(), lastTeam.getName()), eventTeamNames());
        assertEquals(List.of("First tracker", "Second tracker"), eventsCaptor.getValue().stream()
                .map(TeamCardLowGradeSummaryEvent::trackerFullName).toList());
    }

    @Test
    void laterPageFails_doesNotSendPartialSummary() {
        var firstPage = PageRequest.of(0, 10, Sort.by("id"));
        givenPage(firstPage, teams(10, false), true);
        when(teamCardsRepository.findAllBy(firstPage.next()))
                .thenThrow(new IllegalStateException("Page loading failed"));

        assertThrows(IllegalStateException.class, summaryService::reportAboutTeamCardLowGrades);

        verify(entityManager).clear();
        verifyNoInteractions(teamCardEventsProducer);
    }

    @Test
    void allPagesExpelled_doesNotSendSummary() {
        var firstPage = PageRequest.of(0, 10, Sort.by("id"));
        givenPage(firstPage, teams(10, true), true);
        givenPage(firstPage.next(), teams(1, true), false);

        summaryService.reportAboutTeamCardLowGrades();

        verify(teamCardsRepository).findAllBy(firstPage);
        verify(teamCardsRepository).findAllBy(firstPage.next());
        verify(teamCardsRepository, times(2)).reportAdjustments(any());
        verifyNoMoreInteractions(teamCardsRepository);
        verifyNoInteractions(teamCardEventsProducer);
    }

    @Test
    void fullLastPage_doesNotFetchAnExtraPage() {
        givenTeams(teams(10, false));

        summaryService.reportAboutTeamCardLowGrades();

        verify(teamCardsRepository).findAllBy(PageRequest.of(0, 10, Sort.by("id")));
        verify(teamCardsRepository).reportAdjustments(any());
        verifyNoMoreInteractions(teamCardsRepository);
        verify(teamCardEventsProducer).sendTeamCardLowGradeSummaryEvent(eventsCaptor.capture());
        assertEquals(10, eventsCaptor.getValue().size());
    }

    @Test
    void emptyRepository_doesNotSendSummaryOrLoadAllTeams() {
        givenTeams(List.of());

        summaryService.reportAboutTeamCardLowGrades();

        verify(teamCardsRepository).findAllBy(PageRequest.of(0, 10, Sort.by("id")));
        verify(teamCardsRepository, never()).findAll();
        verifyNoMoreInteractions(teamCardsRepository);
        verifyNoInteractions(teamCardEventsProducer);
    }

    private void givenTeams(List<TeamCard> teams) {
        givenPage(PageRequest.of(0, 10, Sort.by("id")), teams, false);
    }

    private void givenPage(PageRequest page, List<TeamCard> teams, boolean hasNext) {
        when(teamCardsRepository.findAllBy(page)).thenReturn(new SliceImpl<>(teams, page, hasNext));
    }

    private List<TeamCard> teams(int count, Boolean passive) {
        return IntStream.range(0, count)
                .mapToObj(index -> team("Team " + index, "0.1", passive))
                .toList();
    }

    private TeamCard team(String name, String grade, Boolean passive) {
        return TeamCard.builder()
                .name(name)
                .averageGrade(new BigDecimal(grade))
                .passive(passive)
                .trackerFullName("Test tracker")
                .streams(Set.of(Stream.builder().name("Active stream").build()))
                .build();
    }

    private List<String> eventTeamNames() {
        return eventsCaptor.getValue().stream()
                .map(TeamCardLowGradeSummaryEvent::teamCardName)
                .toList();
    }
}
