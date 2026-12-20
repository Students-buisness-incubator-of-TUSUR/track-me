package net.trackme.meetingservice.services.report;

import java.util.UUID;
import net.trackme.meetingservice.entities.Meeting;
import org.hibernate.query.criteria.HibernateCriteriaBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Component;

@Component
public class ReportCalendar {
    private final String inStream;
    private final String inGap;

    public ReportCalendar(@Value("${BACKEND_DB_SCHEMA:backend}") String schema) {
        if (!schema.matches("[A-Za-z_]\\w*")) {
            throw new IllegalArgumentException("Invalid backend schema");
        }
        var prefix = "\"" + schema + "\".";
        // A transfer replaces the card's links before meeting metadata is synced.
        // For cards still in several streams, use the meeting's link within that current set.
        var currentLinks = """
                from %1$sstream_team_card link
                where link.team_id = ?
                  and (exists (
                      select 1 from meeting_stream ms
                      where ms.meeting_id = ? and ms.stream_id = link.stream_id
                  ) or not exists (
                      select 1 from %1$sstream_team_card other
                      where other.team_id = link.team_id and other.stream_id <> link.stream_id
                  ))
                """.formatted(prefix);
        this.inStream = "exists (select 1 " + currentLinks + " and link.stream_id = ?)";
        this.inGap = "exists (select 1 " + currentLinks + """
                  and link.stream_id = coalesce(?, link.stream_id)
                  and exists (
                      select 1 from %sstream_report_gap gap
                      where gap.stream_id = link.stream_id
                        and ? >= (cast(gap.first_day as timestamp) at time zone 'Asia/Tomsk')
                        and ? < (cast(gap.next_start as timestamp) at time zone 'Asia/Tomsk')
                  ))
                """.formatted(prefix);
    }

    public Specification<Meeting> included(UUID streamId) {
        return (root, query, cb) -> {
            var builder = (HibernateCriteriaBuilder) cb;
            var teamId = root.get("teamCardId");
            var meetingId = root.get("id");
            var date = root.get("startDate");
            var stream = streamId == null ? cb.nullLiteral(UUID.class) : cb.literal(streamId);
            var outsideGap = cb.isFalse(builder.sql(inGap, Boolean.class, teamId, meetingId, stream, date, date));
            if (streamId == null) {
                return outsideGap;
            }
            return cb.and(cb.isTrue(builder.sql(inStream, Boolean.class, teamId, meetingId, stream)), outsideGap);
        };
    }
}
