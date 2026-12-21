package net.trackme.meetingservice.services.report;

import java.util.UUID;
import net.trackme.meetingservice.entities.Meeting;
import org.hibernate.query.criteria.HibernateCriteriaBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Component;

@Component
public class ReportCalendar {
    private final String inBreak;

    public ReportCalendar(@Value("${BACKEND_DB_SCHEMA:backend}") String schema) {
        if (!schema.matches("[A-Za-z_]\\w*")) {
            throw new IllegalArgumentException("Invalid backend schema");
        }
        var prefix = "\"" + schema + "\".";
        // Use the requested stream for its report. For the tracker report prefer links
        // present in both services, keeping saved links until a transfer is confirmed.
        // start_date is a timestamp without time zone in the session's time zone.
        this.inBreak = """
                exists (
                    with saved_links as (
                        select ms.stream_id, current_link.team_id is not null as matches_current
                        from meeting_stream ms
                        left join %1$sstream_team_card current_link
                            on current_link.team_id = ? and current_link.stream_id = ms.stream_id
                        where ms.meeting_id = ?
                    )
                    select 1
                    from saved_links link
                    join %1$sstream s on s.id = link.stream_id
                    cross join lateral (
                        select start_day, lag(end_day) over (order by start_day) as previous_end
                        from (
                            select cast(translate(stage ->> 'startDate', ',[] ', '-') as date) as start_day,
                                   cast(translate(stage ->> 'endDate', ',[] ', '-') as date) as end_day
                            from jsonb_array_elements(
                                case when jsonb_typeof(s.tracking_stages) = 'array'
                                     then s.tracking_stages else '[]'::jsonb end
                            ) as stages(stage)
                        ) dates
                    ) gap
                    where link.stream_id = coalesce(?, link.stream_id)
                      and (link.stream_id = ? or link.matches_current
                           or not exists (select 1 from saved_links where matches_current))
                      and cast(cast(? as timestamptz) at time zone 'Asia/Tomsk' as date) > gap.previous_end
                      and cast(cast(? as timestamptz) at time zone 'Asia/Tomsk' as date) < gap.start_day
                )
                """.formatted(prefix);
    }

    public Specification<Meeting> outsideBreak(UUID streamId) {
        return (root, query, cb) -> {
            var builder = (HibernateCriteriaBuilder) cb;
            var stream = streamId == null ? cb.nullLiteral(UUID.class) : cb.literal(streamId);
            var date = root.get("startDate");
            return cb.isFalse(builder.sql(inBreak, Boolean.class,
                    root.get("teamCardId"), root.get("id"), stream, stream, date, date));
        };
    }
}
