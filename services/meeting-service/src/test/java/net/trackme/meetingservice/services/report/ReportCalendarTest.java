package net.trackme.meetingservice.services.report;

import net.trackme.meetingservice.AbstractIntegrationTest;
import net.trackme.meetingservice.dao.MeetingRepository;
import net.trackme.meetingservice.entities.Meeting;
import net.trackme.meetingservice.entities.MeetingStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.UUID;

import static net.trackme.meetingservice.entities.MeetingSpecification.belongsToStream;
import static org.junit.jupiter.api.Assertions.assertEquals;

@Transactional
class ReportCalendarTest extends AbstractIntegrationTest {
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ReportCalendar calendar;
    @Autowired private MeetingRepository meetings;

    @Test
    void excludesOnlyTheBreakAndKeepsTheMeetings() {
        var stream = UUID.randomUUID();
        jdbc.update("insert into backend.stream_report_gap values (?, date '2027-01-07', date '2027-01-09')",
                stream);
        var first = OffsetDateTime.parse("2027-01-07T00:00:00+07:00");
        for (var date : java.util.List.of(first.minusSeconds(1), first, first.plusDays(2).minusSeconds(1),
                first.plusDays(2))) {
            var meeting = new Meeting();
            meeting.setTeamCardId(UUID.randomUUID());
            meeting.getStreamIds().add(stream);
            meeting.setStatus(MeetingStatus.COMPLETED);
            meeting.setStartDate(date);
            meetings.save(meeting);
        }
        var all = belongsToStream(stream);
        assertEquals(2, meetings.count(all.and(calendar.included(stream))));
        assertEquals(2, meetings.count(all.and(calendar.included(null))));
        assertEquals(4, meetings.count(all));
    }
}
