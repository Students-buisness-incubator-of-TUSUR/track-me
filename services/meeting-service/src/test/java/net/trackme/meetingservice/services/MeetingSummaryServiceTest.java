package net.trackme.meetingservice.services;

import net.trackme.meetingservice.AbstractIntegrationTest;
import net.trackme.meetingservice.dao.MeetingRepository;
import net.trackme.meetingservice.entities.Meeting;
import net.trackme.meetingservice.entities.MeetingStatus;
import net.trackme.meetingservice.messaging.own.MeetingSummaryEvent;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.Message;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class MeetingSummaryServiceTest extends AbstractIntegrationTest {

    @Autowired
    private MeetingRepository meetingRepository;

    @Autowired
    private MeetingSummaryService meetingSummaryService;

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private KafkaTemplate<String, Object> kafkaTemplate;

    @Captor
    private ArgumentCaptor<Message<?>> messageCaptor;

    @Test
    void currentReportForOrganizationWithoutMissedMeetingsReturnsEmptyList() throws Exception {
        mockMvc.perform(get("/api/v1/admin/reports/missed-meetings")
                        .with(jwt().jwt(token -> token.claim("organization_id", UUID.randomUUID().toString()))
                                .authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
                .andExpect(status().isOk())
                .andExpect(content().json("[]"));
    }

    @Test
    void reportAboutNotHappenedMeetings_success() {
        UUID teamId = UUID.randomUUID();
        meetingRepository.deleteAll();
        
        Meeting cancelledMeeting = new Meeting();
        cancelledMeeting.setTeamCardId(teamId);
        cancelledMeeting.setNumber("CANCELLED-1");
        cancelledMeeting.setStartDate(OffsetDateTime.now().minusDays(3));
        cancelledMeeting.setStatus(MeetingStatus.COMPLETED_AS_NOT_HAPPENED);
        cancelledMeeting.setTrackerFullName("Трекер Трекерович");
        meetingRepository.save(cancelledMeeting);

        Meeting overdueMeeting = new Meeting();
        overdueMeeting.setTeamCardId(teamId);
        overdueMeeting.setNumber("OVERDUE-2");
        overdueMeeting.setStartDate(OffsetDateTime.now().minusDays(3));
        overdueMeeting.setStatus(MeetingStatus.SCHEDULED);
        meetingRepository.save(overdueMeeting);

        Meeting futureMeeting = new Meeting();
        futureMeeting.setTeamCardId(teamId);
        futureMeeting.setNumber("FUTURE-3");
        futureMeeting.setStartDate(OffsetDateTime.now().plusDays(14));
        futureMeeting.setStatus(MeetingStatus.SCHEDULED);
        meetingRepository.save(futureMeeting);

        Meeting tooOldMeeting = new Meeting();
        tooOldMeeting.setTeamCardId(teamId);
        tooOldMeeting.setNumber("OLD-4");
        tooOldMeeting.setStartDate(OffsetDateTime.now().minusDays(14));
        tooOldMeeting.setStatus(MeetingStatus.SCHEDULED);
        meetingRepository.save(tooOldMeeting);

        Meeting passiveMeeting = new Meeting();
        passiveMeeting.setTeamCardId(UUID.randomUUID());
        passiveMeeting.setNumber("PASSIVE-5");
        passiveMeeting.setStartDate(OffsetDateTime.now().minusDays(3));
        passiveMeeting.setStatus(MeetingStatus.COMPLETED_AS_NOT_HAPPENED);
        passiveMeeting.setTeamCardPassive(true);
        meetingRepository.save(passiveMeeting);

        meetingSummaryService.reportAboutNotHappenedMeetings();

        verify(kafkaTemplate).send(messageCaptor.capture());
        Message<?> capturedMessage = messageCaptor.getValue();

        @SuppressWarnings("unchecked")
        List<MeetingSummaryEvent> sentEvents = (List<MeetingSummaryEvent>) capturedMessage.getPayload();

        boolean hasCancelled = sentEvents
            .stream()
            .anyMatch(e -> "CANCELLED-1".equals(e.meetingNumber()));
        boolean hasOverdue = sentEvents
            .stream()
            .anyMatch(e -> "OVERDUE-2".equals(e.meetingNumber()));

        assertEquals(2, sentEvents.size(),
            "Должны быть найдены только отмененные и просроченные встречи в рамках 7 дней");
        assertTrue(hasCancelled, "В отчете должна быть явно отмененная встреча");
        assertTrue(hasOverdue, "В отчете должна быть забытая (просроченная) встреча");
    }

    @Test
    void weeklyMissedMeetingsArePublishedBeforeTheCalendarMigrationIsAvailable() {
        Meeting missed = new Meeting();
        missed.setTeamCardId(UUID.randomUUID());
        missed.setNumber("BEFORE-MIGRATION");
        missed.setStatus(MeetingStatus.COMPLETED_AS_NOT_HAPPENED);
        missed.setStartDate(OffsetDateTime.now(ZoneId.of("Asia/Tomsk")).minusDays(1));
        missed = meetingRepository.save(missed);

        jdbc.execute("alter table backend.stream_report_gap rename to stream_report_gap_unavailable");
        try {
            meetingSummaryService.reportAboutNotHappenedMeetings();
        } finally {
            jdbc.execute("alter table backend.stream_report_gap_unavailable rename to stream_report_gap");
            meetingRepository.deleteById(missed.getId());
        }

        verify(kafkaTemplate).send(messageCaptor.capture());
        var date = missed.getStartDate().atZoneSameInstant(ZoneId.of("Asia/Tomsk")).toLocalDate().toString();
        assertTrue(((List<?>) messageCaptor.getValue().getPayload()).stream()
                .map(MeetingSummaryEvent.class::cast)
                .anyMatch(event -> "BEFORE-MIGRATION".equals(event.meetingNumber()) && date.equals(event.meetingDate())));
    }
}
