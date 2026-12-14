package net.trackme.meetingservice.services;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.trackme.commons.acl.AclService;
import net.trackme.meetingservice.api.dto.MeetingCreateDto;
import net.trackme.meetingservice.api.dto.MeetingDto;
import net.trackme.meetingservice.configuration.AppProperties;
import net.trackme.meetingservice.dao.MeetingRepository;
import net.trackme.meetingservice.entities.Meeting;
import net.trackme.meetingservice.mapping.MeetingMapper;
import net.trackme.meetingservice.messaging.own.MeetingEventsProducer;
import net.trackme.meetingservice.services.integration.backend.BackendApiClient;
import net.trackme.meetingservice.services.integration.backend.dto.TeamCardDto;
import net.trackme.meetingservice.services.integration.sso.SsoApiClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.acls.model.MutableAclService;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

@ExtendWith(MockitoExtension.class)
class MeetingServiceImplCreateMeetingPassiveTest {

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

  @BeforeEach
  void setUp() {
    SecurityContextHolder.getContext().setAuthentication(
        new UsernamePasswordAuthenticationToken(
            "admin", "n/a", List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
  }

  @AfterEach
  void tearDown() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void createMeetingForPassiveTeamMarksMeetingAsPassive() {
    var teamCardId = UUID.randomUUID();
    var meetingId = UUID.randomUUID();
    var createDto = MeetingCreateDto.builder()
        .startDate(OffsetDateTime.now().plusDays(1))
        .build();
    var meeting = Meeting.builder().id(meetingId).build();

    when(meetingRepository.existsByTeamCardIdAndStartDateGreaterThanEqualAndStartDateLessThan(
        eq(teamCardId), any(), any())).thenReturn(false);
    when(meetingMapper.mapToEntity(createDto)).thenReturn(meeting);
    when(userBackendClient.getTeamCardById(teamCardId)).thenReturn(TeamCardDto.builder()
        .id(teamCardId)
        .name("Passive team")
        .passive(true)
        .streams(List.of())
        .build());
    when(meetingRepository.saveAndFlush(meeting)).thenReturn(meeting);
    when(meetingRepository.findAll(any(Specification.class), any(Sort.class)))
        .thenReturn(List.of());
    when(meetingRepository.findById(meetingId)).thenReturn(Optional.of(meeting));
    when(meetingMapper.mapToDto(meeting)).thenReturn(mock(MeetingDto.class));
    when(appProperties.getAppUrl()).thenReturn("http://frontend");

    var result = meetingService.createMeeting(teamCardId, createDto);

    assertNotNull(result);
    assertTrue(meeting.getTeamCardPassive());
    verify(meetingEventsProducer).sendMeetingCreatedEvent(any());
    verify(meetingEventsProducer).sendMeetingInviteEvent(any());
  }
}
