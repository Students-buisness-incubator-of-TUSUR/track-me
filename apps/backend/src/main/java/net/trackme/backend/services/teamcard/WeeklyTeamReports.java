package net.trackme.backend.services.teamcard;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Optional;
import java.util.StringJoiner;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.trackme.backend.configuration.AppProperties;
import net.trackme.backend.domain.WeeklyTeamReport;
import net.trackme.backend.messaging.TeamCardLowGradeSummaryEvent;
import net.trackme.backend.messaging.TeamCardSummaryEvent;
import net.trackme.backend.repos.WeeklyTeamReportRepository;
import net.trackme.backend.services.organization.OrganizationContext;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Slf4j
@Service
@RequiredArgsConstructor
public class WeeklyTeamReports {
    private static final ZoneId REPORT_ZONE = ZoneId.of("Asia/Tomsk");
    private final WeeklyTeamReportRepository reports;
    private final PlatformTransactionManager transactions;
    private final OrganizationContext organizationContext;
    private final AppProperties appProperties;

    public enum Kind {
        LOW_GRADE, MISSED_MEETINGS
    }

    public Optional<String> previous(Kind kind) {
        var key = key(kind, previousMonday(Instant.now()));
        var organization = organizationId();
        if (organization.isEmpty()) {
            return reports.findById(key).map(WeeklyTeamReport::getCsv);
        }
        return reports.findById(key + ":" + organization.get()).map(WeeklyTeamReport::getCsv)
                .or(() -> reports.existsById(key) ? Optional.of("") : Optional.empty());
    }

    public String currentLowGradeCsv(List<TeamCardLowGradeSummaryEvent> rows) {
        return lowGradeCsv(visibleRows(rows, TeamCardLowGradeSummaryEvent::organizationId));
    }

    public String currentMissedMeetingsCsv(List<TeamCardSummaryEvent> rows) {
        return missedMeetingsCsv(visibleRows(rows, TeamCardSummaryEvent::organizationId));
    }

    private <T> List<T> visibleRows(List<T> rows, Function<T, String> rowOrganization) {
        return organizationId()
                .map(id -> rows.stream().filter(row -> id.equals(rowOrganization.apply(row))).toList())
                .orElse(rows);
    }

    private Optional<String> organizationId() {
        return organizationContext.getOrganizationId()
                .filter(id -> !organizationContext.isOverlord()).map(java.util.UUID::toString);
    }

    public void archiveLowGrade(Instant runAt, List<TeamCardLowGradeSummaryEvent> rows) {
        archive(Kind.LOW_GRADE, runAt, rows, TeamCardLowGradeSummaryEvent::organizationId,
                this::lowGradeCsv);
    }

    public void archiveMissedMeetings(Instant runAt, List<TeamCardSummaryEvent> rows) {
        archive(Kind.MISSED_MEETINGS, runAt, rows, TeamCardSummaryEvent::organizationId,
                this::missedMeetingsCsv);
    }

    private <T> void archive(Kind kind, Instant runAt, List<T> rows,
                             Function<T, String> rowOrganization, Function<List<T>, String> toCsv) {
        var key = key(kind, previousMonday(runAt));
        var transaction = new TransactionTemplate(transactions);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        try {
            transaction.executeWithoutResult(status -> {
                if (!reports.existsById(key)) {
                    reports.save(new WeeklyTeamReport(key, toCsv.apply(rows)));
                    var byOrganization = rows.stream().filter(row -> rowOrganization.apply(row) != null)
                            .collect(Collectors.groupingBy(rowOrganization));
                    byOrganization.forEach((id, group) ->
                            reports.save(new WeeklyTeamReport(key + ":" + id, toCsv.apply(group))));
                }
            });
        } catch (DataAccessException | TransactionException exception) {
            log.error("Could not archive weekly report {}", key, exception);
        }
    }

    private static LocalDate previousMonday(Instant runAt) {
        return runAt.atZone(REPORT_ZONE).toLocalDate()
                .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(1);
    }

    private static String key(Kind kind, LocalDate week) {
        return kind.name() + ":" + week;
    }

    public String lowGradeCsv(List<TeamCardLowGradeSummaryEvent> rows) {
        if (rows.isEmpty()) {
            return "";
        }
        var csv = new StringJoiner("\r\n", "\uFEFF", "\r\n");
        csv.add("Команда;Поток;Трекер;Средний рейтинг;Ссылка на команду");
        rows.forEach(row -> csv.add(line(row.teamCardName(), row.streamName(),
                row.trackerFullName(), row.averageGrade().toPlainString(), teamLink(row.teamCardId()))));
        return csv.toString();
    }

    public String missedMeetingsCsv(List<TeamCardSummaryEvent> rows) {
        if (rows.isEmpty()) {
            return "";
        }
        var csv = new StringJoiner("\r\n", "\uFEFF", "\r\n");
        csv.add("Команда;Поток;Трекер;Номер встречи;Ссылка;Ссылка на команду");
        rows.forEach(row -> csv.add(line(row.teamCardName(), row.streamName(),
                row.trackerFullName(), row.meetingNumber(), row.meetingLink(), teamLink(row.teamCardId()))));
        return csv.toString();
    }

    private String teamLink(UUID id) {
        if (id == null) {
            return "";
        }
        var base = appProperties.getAppUrl();
        return base + (base.endsWith("/") ? "" : "/") + "teamcard/" + id;
    }

    private static String line(String... cells) {
        var line = new StringJoiner(";");
        for (String cell : cells) {
            var value = cell == null ? "" : cell;
            var trimmed = value.stripLeading();
            if ((!trimmed.isEmpty() && "=+-@".indexOf(trimmed.charAt(0)) >= 0)
                    || value.startsWith("\t") || value.startsWith("\r") || value.startsWith("\n")) {
                value = "'" + value;
            }
            line.add("\"" + value.replace("\"", "\"\"") + "\"");
        }
        return line.toString();
    }
}
