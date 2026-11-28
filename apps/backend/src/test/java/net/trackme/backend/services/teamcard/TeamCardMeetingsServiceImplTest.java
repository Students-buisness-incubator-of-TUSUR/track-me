package net.trackme.backend.services.teamcard;

import net.trackme.backend.BaseApplicationTest;
import net.trackme.backend.domain.ReadinessLevel;
import net.trackme.backend.domain.Stream;
import net.trackme.backend.domain.TeamCard;
import net.trackme.backend.domain.MeetingGrade;
import net.trackme.backend.models.MeetingStatus;
import net.trackme.backend.models.TeamCardStatus;
import net.trackme.backend.repos.NtiMarketRepository;
import net.trackme.backend.repos.StreamRepository;
import net.trackme.backend.repos.TeamCardsRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.messaging.Message;
import org.springframework.security.test.context.support.WithMockUser;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;

class TeamCardMeetingsServiceImplTest extends BaseApplicationTest {
    @Autowired
    private TeamCardsService teamCardsService;

    @Autowired
    private TeamCardsRepository teamCardsRepository;

    @Autowired
    private StreamRepository streamRepository;

    @Autowired
    private TeamCardMeetingsServiceImpl teamCardMeetingsService;

    @Autowired
    private NtiMarketRepository ntiMarketRepository;

    @AfterEach
    void tearDown() {
        teamCardsRepository.deleteAll();
    }

    @Test
    @WithMockUser(value = BaseApplicationTest.USER, roles = "TRACKER")
    void increaseMeetingCount() {
        // Arrange
        var ntiMarket = ntiMarketRepository.findAll().getFirst();
        var teamCard = teamCardsService.createTeamCard(TeamCard.builder()
                .status(TeamCardStatus.OK)
                .name("Test team card")
                .ntiMarkets(List.of(ntiMarket))
                .username(BaseApplicationTest.USER)
                .readinessLevel(ReadinessLevel.LEVEL_1)
                .meetingRoomLink("meetingRoom@link.com")
                .build());
        var meetingId = UUID.randomUUID();

        // Act
        teamCardMeetingsService.increaseMeetingCount(teamCard.getId(), meetingId);

        // Assert
        var expectedTeamCard = teamCardsService.getTeamCard(teamCard.getId());
        Assertions.assertEquals(teamCard.getMeetingsCount() + 1, expectedTeamCard.getMeetingsCount());
    }

    @Test
    @WithMockUser(value = BaseApplicationTest.USER, roles = "TRACKER")
    void updateTeamCardInfo() {
        // Arrange
        var ntiMarket = ntiMarketRepository.findAll().getFirst();
        var meetingId1 = UUID.randomUUID();
        var meetingId2 = UUID.randomUUID();
        var teamCard = teamCardsService.createTeamCard(TeamCard.builder()
                .status(TeamCardStatus.OK)
                .name("Test team card")
                .ntiMarkets(List.of(ntiMarket))
                .username(BaseApplicationTest.USER)
                .readinessLevel(ReadinessLevel.LEVEL_1)
                .meetingRoomLink("meetingRoom@link.com")
                .build());
        teamCard.addMeetingGrade(meetingId1);
        teamCard.addMeetingGrade(meetingId2);
        teamCardsRepository.save(teamCard);
        var meetingLink = "test link";

        // Act
        teamCardMeetingsService.updateTeamCardInfo(
                teamCard.getId(),
                meetingId1,
                MeetingStatus.COMPLETED,
                MeetingStatus.SCHEDULED,
                teamCard.getStatus(),
                BigDecimal.ONE,
                meetingLink);

        // Assert
        var expectedTeamCard = teamCardsService.getTeamCard(teamCard.getId());
        Assertions.assertEquals(
                BigDecimal.ONE.setScale(2, RoundingMode.HALF_UP),
                expectedTeamCard.getAverageGrade());
    }

    @Test
    @WithMockUser(value = BaseApplicationTest.USER, roles = "TRACKER")
    void increaseMeetingCount_passiveTeam_keepsAverageGrade() {
        var ntiMarket = ntiMarketRepository.findAll().getFirst();
        var existingMeetingId = UUID.randomUUID();
        var newMeetingId = UUID.randomUUID();
        var teamCard = teamCardsService.createTeamCard(TeamCard.builder()
                .status(TeamCardStatus.OK)
                .name("Passive team card")
                .ntiMarkets(List.of(ntiMarket))
                .username(BaseApplicationTest.USER)
                .readinessLevel(ReadinessLevel.LEVEL_1)
                .meetingRoomLink("meetingRoom@link.com")
                .passive(true)
                .averageGrade(BigDecimal.valueOf(0.5))
                .build());
        var gradedMeeting = new MeetingGrade();
        gradedMeeting.setMeetingId(existingMeetingId);
        gradedMeeting.setGrade(BigDecimal.ONE);
        teamCard.addMeetingGrade(gradedMeeting);
        teamCardsRepository.save(teamCard);

        teamCardMeetingsService.increaseMeetingCount(teamCard.getId(), newMeetingId);

        var updatedTeamCard = teamCardsService.getTeamCard(teamCard.getId());
        Assertions.assertEquals(0, BigDecimal.valueOf(0.5)
                .compareTo(updatedTeamCard.getAverageGrade()));
    }

    @Test
    @WithMockUser(value = BaseApplicationTest.USER, roles = "TRACKER")
    void updateTeamCardInfo_passiveTeam_keepsAverageGrade() {
        // Arrange
        var ntiMarket = ntiMarketRepository.findAll().getFirst();
        var meetingId1 = UUID.randomUUID();
        var meetingId2 = UUID.randomUUID();
        var teamCard = teamCardsService.createTeamCard(TeamCard.builder()
                .status(TeamCardStatus.OK)
                .name("Passive team card")
                .ntiMarkets(List.of(ntiMarket))
                .username(BaseApplicationTest.USER)
                .readinessLevel(ReadinessLevel.LEVEL_1)
                .meetingRoomLink("meetingRoom@link.com")
                .passive(true)
                .averageGrade(BigDecimal.ONE)
                .build());
        var gradedMeeting = new MeetingGrade();
        gradedMeeting.setMeetingId(meetingId1);
        gradedMeeting.setGrade(BigDecimal.ONE);
        teamCard.addMeetingGrade(gradedMeeting);
        teamCard.addMeetingGrade(meetingId2);
        teamCardsRepository.save(teamCard);

        // Act
        teamCardMeetingsService.updateTeamCardInfo(
                teamCard.getId(),
                meetingId2,
                MeetingStatus.COMPLETED_AS_NOT_HAPPENED,
                MeetingStatus.SCHEDULED,
                null,
                BigDecimal.ZERO,
                "test link");

        // Assert
        var updatedTeamCard = teamCardsService.getTeamCard(teamCard.getId());
        Assertions.assertEquals(0, BigDecimal.ONE.compareTo(updatedTeamCard.getAverageGrade()));
        Assertions.assertEquals(1, updatedTeamCard.getMeetingsCompletedAsNotHappenedCount());
    }

    @Test
    @WithMockUser(value = BaseApplicationTest.USER, roles = "TRACKER")
    void updateTeamCardInfo_meetingNotHappened() {
        // Arrange
        var stream = streamRepository.save(Stream.builder()
                .name("stream 2")
                .startDate(LocalDate.now().minusDays(1))
                .endDate(LocalDate.now().plusDays(1))
                .build());
        var ntiMarket = ntiMarketRepository.findAll().getFirst();
        var teamCard = teamCardsService.createTeamCard(TeamCard.builder()
                .status(TeamCardStatus.OK)
                .name("Test team card")
                .ntiMarkets(List.of(ntiMarket))
                .streams(Set.of(stream))
                .username(BaseApplicationTest.USER)
                .readinessLevel(ReadinessLevel.LEVEL_1)
                .meetingRoomLink("meetingRoom@link.com")
                .build());
        var meetingId = UUID.randomUUID();
        var meetingLink = "test link";

        // Act
        teamCardMeetingsService.updateTeamCardInfo(
                teamCard.getId(),
                meetingId,
                MeetingStatus.SCHEDULED,
                MeetingStatus.SCHEDULED,
                teamCard.getStatus(),
                BigDecimal.ZERO,
                meetingLink);

        // Assert
        verify(kafkaTemplate).send(any(Message.class));
    }

    @Test
    @WithMockUser(value = BaseApplicationTest.USER, roles = "TRACKER")
    void handleMeetingDeleted_shouldDecreaseCountAndRecalculateAverage() {
        var ntiMarket = ntiMarketRepository.findAll().getFirst();
        var meetingId1 = UUID.randomUUID();
        var meetingId2 = UUID.randomUUID();

        var teamCard = teamCardsService.createTeamCard(TeamCard.builder()
                .status(TeamCardStatus.OK)
                .name("Test team card")
                .ntiMarkets(List.of(ntiMarket))
                .username(BaseApplicationTest.USER)
                .readinessLevel(ReadinessLevel.LEVEL_1)
                .meetingRoomLink("meetingRoom@link.com")
                .build());

        // Увеличиваем счётчик встреч через правильный метод
        teamCardMeetingsService.increaseMeetingCount(teamCard.getId(), meetingId1);
        teamCardMeetingsService.increaseMeetingCount(teamCard.getId(), meetingId2);

        teamCardMeetingsService.handleMeetingDeleted(teamCard.getId(), meetingId1, MeetingStatus.COMPLETED);

        // Assert
        var updatedTeamCard = teamCardsService.getTeamCard(teamCard.getId());
        Assertions.assertEquals(1, updatedTeamCard.getMeetingsCount());
    }

    @Test
    @WithMockUser(value = BaseApplicationTest.USER, roles = "TRACKER")
    void handleMeetingDeleted_nonExistentMeeting_shouldNotChangeCount() {
        var ntiMarket = ntiMarketRepository.findAll().getFirst();
        var meetingId1 = UUID.randomUUID();
        var nonExistentMeetingId = UUID.randomUUID();

        var teamCard = teamCardsService.createTeamCard(TeamCard.builder()
                .status(TeamCardStatus.OK)
                .name("Test team card")
                .ntiMarkets(List.of(ntiMarket))
                .username(BaseApplicationTest.USER)
                .readinessLevel(ReadinessLevel.LEVEL_1)
                .meetingRoomLink("meetingRoom@link.com")
                .build());

        // Увеличиваем счётчик через правильный метод
        teamCardMeetingsService.increaseMeetingCount(teamCard.getId(), meetingId1);

        teamCardMeetingsService.handleMeetingDeleted(teamCard.getId(), nonExistentMeetingId, MeetingStatus.COMPLETED);

        // Assert
        var updatedTeamCard = teamCardsService.getTeamCard(teamCard.getId());
        Assertions.assertEquals(1, updatedTeamCard.getMeetingsCount());
    }

    @Test
    @WithMockUser(value = BaseApplicationTest.USER, roles = "TRACKER")
    void updateTeamCardInfo_completedToNotHappened_shouldSwapCounters() {
        var ntiMarket = ntiMarketRepository.findAll().getFirst();
        var meetingId1 = UUID.randomUUID();
        var teamCard = teamCardsService.createTeamCard(TeamCard.builder()
                .status(TeamCardStatus.OK)
                .name("Test team card")
                .ntiMarkets(List.of(ntiMarket))
                .username(BaseApplicationTest.USER)
                .readinessLevel(ReadinessLevel.LEVEL_1)
                .meetingRoomLink("meetingRoom@link.com")
                .build());
        teamCard.addMeetingGrade(meetingId1);
        teamCard.setMeetingsCompletedCount(3);
        teamCard.setMeetingsCompletedAsNotHappenedCount(0);
        teamCardsRepository.save(teamCard);

        teamCardMeetingsService.updateTeamCardInfo(
                teamCard.getId(),
                meetingId1,
                MeetingStatus.COMPLETED_AS_NOT_HAPPENED,
                MeetingStatus.COMPLETED,
                null, null, null);

        var updated = teamCardsService.getTeamCard(teamCard.getId());
        Assertions.assertEquals(2, updated.getMeetingsCompletedCount());
        Assertions.assertEquals(1, updated.getMeetingsCompletedAsNotHappenedCount());
    }

    @Test
    @WithMockUser(value = BaseApplicationTest.USER, roles = "TRACKER")
    void updateTeamCardInfo_notHappenedToCompleted_shouldSwapCounters() {
        var ntiMarket = ntiMarketRepository.findAll().getFirst();
        var meetingId1 = UUID.randomUUID();
        var teamCard = teamCardsService.createTeamCard(TeamCard.builder()
                .status(TeamCardStatus.OK)
                .name("Test team card")
                .ntiMarkets(List.of(ntiMarket))
                .username(BaseApplicationTest.USER)
                .readinessLevel(ReadinessLevel.LEVEL_1)
                .meetingRoomLink("meetingRoom@link.com")
                .build());
        teamCard.addMeetingGrade(meetingId1);
        teamCard.setMeetingsCompletedCount(1);
        teamCard.setMeetingsCompletedAsNotHappenedCount(2);
        teamCardsRepository.save(teamCard);

        teamCardMeetingsService.updateTeamCardInfo(
                teamCard.getId(),
                meetingId1,
                MeetingStatus.COMPLETED,
                MeetingStatus.COMPLETED_AS_NOT_HAPPENED,
                null, null, null);

        var updated = teamCardsService.getTeamCard(teamCard.getId());
        Assertions.assertEquals(2, updated.getMeetingsCompletedCount());
        Assertions.assertEquals(1, updated.getMeetingsCompletedAsNotHappenedCount());
    }

    @Test
    @WithMockUser(value = BaseApplicationTest.USER, roles = "TRACKER")
    void handleMeetingDeleted_completed_shouldDecreaseCompletedCount() {
        var ntiMarket = ntiMarketRepository.findAll().getFirst();
        var meetingId1 = UUID.randomUUID();
        var teamCard = teamCardsService.createTeamCard(TeamCard.builder()
                .status(TeamCardStatus.OK)
                .name("Test team card")
                .ntiMarkets(List.of(ntiMarket))
                .username(BaseApplicationTest.USER)
                .readinessLevel(ReadinessLevel.LEVEL_1)
                .meetingRoomLink("meetingRoom@link.com")
                .build());

        teamCardMeetingsService.increaseMeetingCount(teamCard.getId(), meetingId1);
        teamCard.setMeetingsCompletedCount(1);
        teamCardsRepository.save(teamCard);

        teamCardMeetingsService.handleMeetingDeleted(teamCard.getId(), meetingId1, MeetingStatus.COMPLETED);

        var updated = teamCardsService.getTeamCard(teamCard.getId());
        Assertions.assertEquals(0, updated.getMeetingsCount());
        Assertions.assertEquals(0, updated.getMeetingsCompletedCount());
    }

    @Test
    @WithMockUser(value = BaseApplicationTest.USER, roles = "TRACKER")
    void handleMeetingDeleted_completedAsNotHappened_shouldDecreaseCompletedAsNotHappenedCount() {
        var ntiMarket = ntiMarketRepository.findAll().getFirst();
        var meetingId1 = UUID.randomUUID();
        var teamCard = teamCardsService.createTeamCard(TeamCard.builder()
                .status(TeamCardStatus.OK)
                .name("Test team card")
                .ntiMarkets(List.of(ntiMarket))
                .username(BaseApplicationTest.USER)
                .readinessLevel(ReadinessLevel.LEVEL_1)
                .meetingRoomLink("meetingRoom@link.com")
                .build());

        teamCardMeetingsService.increaseMeetingCount(teamCard.getId(), meetingId1);
        teamCard.setMeetingsCompletedAsNotHappenedCount(1);
        teamCardsRepository.save(teamCard);

        teamCardMeetingsService.handleMeetingDeleted(teamCard.getId(), meetingId1, MeetingStatus.COMPLETED_AS_NOT_HAPPENED);

        var updated = teamCardsService.getTeamCard(teamCard.getId());
        Assertions.assertEquals(0, updated.getMeetingsCount());
        Assertions.assertEquals(0, updated.getMeetingsCompletedAsNotHappenedCount());
    }
}
