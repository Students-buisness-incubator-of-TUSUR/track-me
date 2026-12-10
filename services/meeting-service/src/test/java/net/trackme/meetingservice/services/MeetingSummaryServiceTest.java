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
import org.springframework.messaging.Message;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.OffsetDateTime;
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
        var cutoff = OffsetDateTime.parse("2026-12-07T09:00:00+07:00");
        UUID teamId = UUID.randomUUID();
        meetingRepository.deleteAll();
        
        Meeting cancelledMeeting = new Meeting();
        cancelledMeeting.setTeamCardId(teamId);
        cancelledMeeting.setNumber("CANCELLED-1");
        cancelledMeeting.setStartDate(cutoff.minusWeeks(1));
        cancelledMeeting.setStatus(MeetingStatus.COMPLETED_AS_NOT_HAPPENED);
        cancelledMeeting.setTrackerFullName("Трекер Трекерович");
        meetingRepository.save(cancelledMeeting);

        Meeting overdueMeeting = new Meeting();
        overdueMeeting.setTeamCardId(teamId);
        overdueMeeting.setNumber("OVERDUE-2");
        overdueMeeting.setStartDate(cutoff.minusDays(3));
        overdueMeeting.setStatus(MeetingStatus.SCHEDULED);
        meetingRepository.save(overdueMeeting);

        Meeting futureMeeting = new Meeting();
        futureMeeting.setTeamCardId(teamId);
        futureMeeting.setNumber("FUTURE-3");
        futureMeeting.setStartDate(cutoff.plusDays(1));
        futureMeeting.setStatus(MeetingStatus.COMPLETED_AS_NOT_HAPPENED);
        meetingRepository.save(futureMeeting);

        Meeting tooOldMeeting = new Meeting();
        tooOldMeeting.setTeamCardId(teamId);
        tooOldMeeting.setNumber("OLD-4");
        tooOldMeeting.setStartDate(cutoff.minusWeeks(1).minusSeconds(1));
        tooOldMeeting.setStatus(MeetingStatus.SCHEDULED);
        meetingRepository.save(tooOldMeeting);

        Meeting passiveMeeting = new Meeting();
        passiveMeeting.setTeamCardId(UUID.randomUUID());
        passiveMeeting.setNumber("PASSIVE-5");
        passiveMeeting.setStartDate(cutoff.minusDays(3));
        passiveMeeting.setStatus(MeetingStatus.COMPLETED_AS_NOT_HAPPENED);
        passiveMeeting.setTeamCardPassive(true);
        meetingRepository.save(passiveMeeting);

        var liveRows = meetingSummaryService.currentMissedMeetings(cutoff.minusSeconds(1));
        meetingSummaryService.publishMissedMeetings(cutoff.plusMinutes(2));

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

        assertEquals(liveRows, sentEvents);
        assertEquals(2, sentEvents.size(),
            "Должны быть найдены только отмененные и просроченные встречи в рамках 7 дней");
        assertTrue(hasCancelled, "В отчете должна быть явно отмененная встреча");
        assertTrue(hasOverdue, "В отчете должна быть забытая (просроченная) встреча");
    }
}
