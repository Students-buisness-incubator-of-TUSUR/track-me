package net.trackme.meetingservice.services.report;

import java.util.UUID;
import net.trackme.meetingservice.entities.Meeting;
import org.hibernate.query.criteria.HibernateCriteriaBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Component;

import static net.trackme.meetingservice.entities.MeetingSpecification.belongsToStream;

@Component
public class ReportCalendar {
    private final String inGap;

    public ReportCalendar(@Value("${BACKEND_DB_SCHEMA:backend}") String schema) {
        if (!schema.matches("[A-Za-z_]\\w*")) {
            throw new IllegalArgumentException("Invalid backend schema");
        }
        var prefix = "\"" + schema + "\".";
        // Prefer current links once the meeting service records them. While a transfer
        // is pending, the links already stored with the meeting remain authoritative.
        this.inGap = """
                exists (
                    with saved_links as (
                        select ms.stream_id, current_link.team_id is not null as matches_current
                        from meeting_stream ms
                        left join %1$sstream_team_card current_link
                            on current_link.team_id = ? and current_link.stream_id = ms.stream_id
                        where ms.meeting_id = ?
                    ), effective_links as (
                        select stream_id from saved_links
                        where matches_current or not exists (select 1 from saved_links where matches_current)
                    )
                    select 1 from effective_links link
                    join %1$sstream_report_gap gap on gap.stream_id = link.stream_id
                    where link.stream_id = coalesce(
                            (select stream_id from effective_links where stream_id = ?), link.stream_id)
                      and ? >= (cast(gap.first_day as timestamp) at time zone 'Asia/Tomsk')
                      and ? < (cast(gap.next_start as timestamp) at time zone 'Asia/Tomsk')
                )
                """.formatted(prefix);
    }

    public Specification<Meeting> included(UUID streamId) {
        Specification<Meeting> outsideGap = (root, query, cb) -> {
            var builder = (HibernateCriteriaBuilder) cb;
            var teamId = root.get("teamCardId");
            var meetingId = root.get("id");
            var date = root.get("startDate");
            var stream = streamId == null ? cb.nullLiteral(UUID.class) : cb.literal(streamId);
            return cb.isFalse(builder.sql(inGap, Boolean.class, teamId, meetingId, stream, date, date));
        };
        return streamId == null ? outsideGap : belongsToStream(streamId).and(outsideGap);
    }
}
