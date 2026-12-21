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
            var team = UUID.randomUUID();
            assignTeam(team, stream);
            saveMeeting(team, stream, date);
        }
        var all = belongsToStream(stream);
        assertEquals(2, meetings.count(all.and(calendar.included(stream))));
        assertEquals(2, meetings.count(all.and(calendar.included(null))));
        assertEquals(4, meetings.count(all));
    }

    @Test
    void transferUsesTheNewCalendarWhenTheMeetingLinkIsConfirmed() {
        var oldStream = UUID.randomUUID();
        var newStream = UUID.randomUUID();
        var team = UUID.randomUUID();
        assignTeam(team, oldStream);
        addGap(oldStream);
        var meeting = saveMeeting(team, oldStream, OffsetDateTime.parse("2027-01-07T10:00:00+07:00"));
        var forTeam = net.trackme.meetingservice.entities.MeetingSpecification.teamCardIdEquals(team);
        assertEquals(0, meetings.count(forTeam.and(calendar.included(null))));

        jdbc.update("update backend.stream_team_card set stream_id = ? where team_id = ?", newStream, team);

        assertEquals(0, meetings.count(forTeam.and(calendar.included(null))));
        assertEquals(0, meetings.count(forTeam.and(calendar.included(newStream))));

        meeting.getStreamIds().add(newStream);
        meetings.flush();

        assertEquals(1, meetings.count(forTeam.and(calendar.included(null))));
        assertEquals(1, meetings.count(forTeam.and(calendar.included(newStream))));
        assertEquals(0, meetings.count(forTeam.and(calendar.included(oldStream))));

        addGap(newStream);
        assertEquals(0, meetings.count(forTeam.and(calendar.included(null))));
        assertEquals(0, meetings.count(forTeam.and(calendar.included(newStream))));
    }

    private void assignTeam(UUID team, UUID stream) {
        jdbc.update("insert into backend.stream_team_card (team_id, stream_id) values (?, ?)", team, stream);
    }

    private void addGap(UUID stream) {
        jdbc.update("insert into backend.stream_report_gap values (?, date '2027-01-07', date '2027-01-09')",
                stream);
    }

    private Meeting saveMeeting(UUID team, UUID stream, OffsetDateTime date) {
        var meeting = new Meeting();
        meeting.setTeamCardId(team);
        meeting.getStreamIds().add(stream);
        meeting.setStatus(MeetingStatus.COMPLETED);
        meeting.setStartDate(date);
        return meetings.save(meeting);
    }
}
