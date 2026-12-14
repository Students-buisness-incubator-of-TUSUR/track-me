package net.trackme.meetingservice.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import net.trackme.commons.acl.AclService;
import net.trackme.meetingservice.configuration.AppProperties;
import net.trackme.meetingservice.dao.MeetingRepository;
import net.trackme.meetingservice.entities.Meeting;
import net.trackme.meetingservice.entities.MeetingStatus;
import net.trackme.meetingservice.mapping.MeetingMapper;
import net.trackme.meetingservice.messaging.own.MeetingDeletedEvent;
import net.trackme.meetingservice.messaging.own.MeetingEventsProducer;
import net.trackme.meetingservice.messaging.own.MeetingUpdatedEvent;
import net.trackme.meetingservice.services.integration.backend.BackendApiClient;
import net.trackme.meetingservice.services.integration.sso.SsoApiClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.acls.model.MutableAclService;

@ExtendWith(MockitoExtension.class)
class MeetingServiceImplPassiveLifecycleTest {

  @Mock
  private MeetingRepository meetingRepository;

  @Mock
  private MeetingMapper meetingMapper;

  @Mock
  private AclService aclService;

  @Mock
  private MeetingEventsProducer meetingEventsProducer;

  @Mock(name = "userBackendApiClient")
  private BackendApiClient userBackendClient;

  @Mock
  private SsoApiClient ssoApiClient;

  @Mock
  private MutableAclService mutableAclService;

  @Mock
  private AppProperties appProperties;

  @InjectMocks
  private MeetingServiceImpl meetingService;

  private UUID teamCardId;

  private UUID meetingId;

  @BeforeEach
  void setUp() {
    teamCardId = UUID.randomUUID();
    meetingId = UUID.randomUUID();
  }

  @Test
  void closeScheduledMeetingsForPassiveTeam_closesAndMarksMeetings() {
    var meeting = meeting(MeetingStatus.SCHEDULED);
    when(meetingRepository.findAllByTeamCardIdAndStatus(teamCardId, MeetingStatus.SCHEDULED))
        .thenReturn(List.of(meeting));
    when(appProperties.getAppUrl()).thenReturn("http://frontend");

    meetingService.closeScheduledMeetingsForPassiveTeam(teamCardId);

    assertEquals(MeetingStatus.COMPLETED_AS_NOT_HAPPENED, meeting.getStatus());
    assertNull(meeting.getTeamStatus());
    assertTrue(meeting.isClosedByExpulsion());
    verify(meetingRepository).saveAllAndFlush(List.of(meeting));

    var eventCaptor = ArgumentCaptor.forClass(MeetingUpdatedEvent.class);
    verify(meetingEventsProducer).sendMeetingUpdatedEvent(eventCaptor.capture());
    var event = eventCaptor.getValue();
    assertEquals(MeetingStatus.SCHEDULED, event.oldStatus());
    assertEquals(MeetingStatus.COMPLETED_AS_NOT_HAPPENED, event.newStatus());
    assertNull(event.teamGrade());
  }

  @Test
  void closeScheduledMeetingsForPassiveTeam_withoutMeetingsDoesNothing() {
    when(meetingRepository.findAllByTeamCardIdAndStatus(teamCardId, MeetingStatus.SCHEDULED))
        .thenReturn(List.of());

    meetingService.closeScheduledMeetingsForPassiveTeam(teamCardId);

    verify(meetingRepository, never()).saveAllAndFlush(any());
    verify(meetingEventsProducer, never()).sendMeetingUpdatedEvent(any());
  }

  @Test
  void deleteMeetingsClosedForPassiveTeam_deletesMarkedMeetings() {
    var meeting = meeting(MeetingStatus.COMPLETED_AS_NOT_HAPPENED);
    meeting.setClosedByExpulsion(true);
    when(meetingRepository.findAllByTeamCardIdAndClosedByExpulsionTrue(teamCardId))
        .thenReturn(List.of(meeting));
    when(meetingRepository.findAll(any(Specification.class), any(Sort.class)))
        .thenReturn(List.of());

    meetingService.deleteMeetingsClosedForPassiveTeam(teamCardId);

    verify(meetingRepository).delete(meeting);
    verify(aclService).deleteAcl(meeting);
    verify(meetingRepository).flush();

    var eventCaptor = ArgumentCaptor.forClass(MeetingDeletedEvent.class);
    verify(meetingEventsProducer).sendMeetingDeletedEvent(eventCaptor.capture());
    assertEquals(meetingId, eventCaptor.getValue().meetingId());
    assertNotEquals(MeetingStatus.SCHEDULED, eventCaptor.getValue().status());
  }

  @Test
  void deleteMeetingsClosedForPassiveTeam_withoutMeetingsDoesNothing() {
    when(meetingRepository.findAllByTeamCardIdAndClosedByExpulsionTrue(teamCardId))
        .thenReturn(List.of());

    meetingService.deleteMeetingsClosedForPassiveTeam(teamCardId);

    verify(meetingRepository, never()).delete(any(Meeting.class));
    verify(meetingEventsProducer, never()).sendMeetingDeletedEvent(any());
  }

  private Meeting meeting(MeetingStatus status) {
    return Meeting.builder()
        .id(meetingId)
        .teamCardId(teamCardId)
        .teamCardPassive(true)
        .status(status)
        .startDate(OffsetDateTime.now())
        .build();
  }
}
