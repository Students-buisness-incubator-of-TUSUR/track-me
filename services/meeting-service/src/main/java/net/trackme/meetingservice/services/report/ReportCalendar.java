package net.trackme.meetingservice.services.report;

import net.trackme.meetingservice.entities.Meeting;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.UUID;

import static net.trackme.meetingservice.entities.MeetingSpecification.belongsToStream;

@Component
public class ReportCalendar {
    private static final ZoneId ZONE = ZoneId.of("Asia/Tomsk");
    private final JdbcTemplate jdbc;
    private final String select;

    public ReportCalendar(JdbcTemplate jdbc, @Value("${BACKEND_DB_SCHEMA:backend}") String schema) {
        if (!schema.matches("[A-Za-z_][A-Za-z_0-9]*")) {
            throw new IllegalArgumentException("Invalid backend schema");
        }
        this.jdbc = jdbc;
        this.select = "select stream_id, first_day, next_start from " + schema + ".stream_report_gap";
    }

    public Specification<Meeting> included(UUID streamId) {
        var sql = streamId == null ? select : select + " where stream_id = ?";
        var args = streamId == null ? new Object[0] : new Object[] {streamId};
        var gaps = jdbc.query(sql, (rs, row) -> new Gap(rs.getObject(1, UUID.class),
                rs.getObject(2, LocalDate.class), rs.getObject(3, LocalDate.class)), args);
        Specification<Meeting> result = (root, query, cb) -> cb.conjunction();
        for (var gap : gaps) {
            Specification<Meeting> during = (root, query, cb) -> {
                var date = root.<OffsetDateTime>get("startDate");
                return cb.and(cb.greaterThanOrEqualTo(date, gap.first().atStartOfDay(ZONE).toOffsetDateTime()),
                        cb.lessThan(date, gap.next().atStartOfDay(ZONE).toOffsetDateTime()));
            };
            result = result.and(Specification.not(streamId == null
                    ? belongsToStream(gap.streamId()).and(during) : during));
        }
        return result;
    }

    private record Gap(UUID streamId, LocalDate first, LocalDate next) {}
}
