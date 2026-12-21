package net.trackme.meetingservice.services.report;

import static net.trackme.meetingservice.entities.MeetingSpecification.belongsToStream;
import static net.trackme.meetingservice.entities.MeetingSpecification.teamCardIdEquals;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.OffsetDateTime;
import java.util.UUID;
import net.trackme.meetingservice.AbstractIntegrationTest;
import net.trackme.meetingservice.dao.MeetingRepository;
import net.trackme.meetingservice.entities.Meeting;
import net.trackme.meetingservice.entities.MeetingStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class ReportCalendarTest extends AbstractIntegrationTest {
    private static final String STAGES = """
            [{"startDate":[2027,1,1],"endDate":[2027,1,6]},
             {"startDate":"2027-01-09","endDate":"2027-01-12"}]
            """;

    @Autowired private JdbcTemplate jdbc;
    @Autowired private ReportCalendar calendar;
    @Autowired private MeetingRepository meetings;

    @Test
    void removesOnlyMeetingsBetweenStagesInTomskTime() {
        var stream = createStream(STAGES);
        var team = UUID.randomUUID();
        assignTeam(team, stream);
        var firstGapDay = OffsetDateTime.parse("2027-01-06T17:00:00Z");
        var secondStage = firstGapDay.plusDays(2);
        var before = saveMeeting(team, stream, firstGapDay.minusSeconds(1));
        saveMeeting(team, stream, firstGapDay);
        saveMeeting(team, stream, secondStage.minusSeconds(1));
        var after = saveMeeting(team, stream, secondStage);

        var inStream = belongsToStream(stream);
        assertThat(meetings.findAll(inStream.and(calendar.outsideBreak(stream))))
                .extracting(Meeting::getId).containsExactlyInAnyOrder(before.getId(), after.getId());
        assertThat(meetings.findAll(teamCardIdEquals(team).and(calendar.outsideBreak(null))))
                .extracting(Meeting::getId).containsExactlyInAnyOrder(before.getId(), after.getId());
        assertEquals(4, meetings.count(inStream));
    }

    @Test
    void trackerUsesConfirmedStreamWhileTheReportForTheOldStreamUsesItsOwnCalendar() {
        var previous = createStream(STAGES);
        var current = createStream(null);
        var team = UUID.randomUUID();
        assignTeam(team, previous);
        var meeting = saveMeeting(team, previous, OffsetDateTime.parse("2027-01-07T10:00:00+07:00"));
        var forTeam = teamCardIdEquals(team);
        jdbc.update("update backend.stream_team_card set stream_id = ? where team_id = ?", current, team);
        assertEquals(0, meetings.count(forTeam.and(calendar.outsideBreak(null))));

        meeting.getStreamIds().add(current);
        meetings.flush();

        assertEquals(1, meetings.count(forTeam.and(calendar.outsideBreak(null))));
        assertEquals(1, meetings.count(belongsToStream(current).and(calendar.outsideBreak(current))));
        assertEquals(0, meetings.count(belongsToStream(previous).and(calendar.outsideBreak(previous))));
    }

    private UUID createStream(String stages) {
        var stream = UUID.randomUUID();
        jdbc.update("insert into backend.stream (id, tracking_stages) values (?, cast(? as jsonb))", stream, stages);
        return stream;
    }

    private void assignTeam(UUID team, UUID stream) {
        jdbc.update("insert into backend.stream_team_card (team_id, stream_id) values (?, ?)", team, stream);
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
