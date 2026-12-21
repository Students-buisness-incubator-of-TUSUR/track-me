package net.trackme.meetingservice.services;

import lombok.RequiredArgsConstructor;
import net.trackme.meetingservice.services.report.ReportCalendar;
import lombok.extern.slf4j.Slf4j;
import net.trackme.meetingservice.configuration.AppProperties;
import net.trackme.meetingservice.dao.MeetingRepository;
import net.trackme.meetingservice.entities.Meeting;
import net.trackme.meetingservice.entities.MeetingSpecification;
import net.trackme.meetingservice.entities.MeetingStatus;
import net.trackme.meetingservice.messaging.own.MeetingSummaryEvent;
import net.trackme.meetingservice.messaging.own.MeetingEventsProducer;
import net.trackme.meetingservice.services.organization.OrganizationContext;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DataAccessException;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class MeetingSummaryService {
    /**
     * Период выборки несостоявщихся встреч.
     */
    private static final int MEETING_SUMMARY_PERIOD = 7;
    private static final ZoneId REPORT_ZONE = ZoneId.of("Asia/Tomsk");

    /**
     * Репозиторий встреч.
     */
    private final MeetingRepository meetingRepository;
    private final ReportCalendar reportCalendar;
    private final PlatformTransactionManager transactions;

    /**
     * Отправитель сообщений.
     */
    private final MeetingEventsProducer meetingEventsProducer;

    /**
     * Настройки приложения.
     */
    private final AppProperties appProperties;

    /**
     * Сообщить о пропущенных встречах за период.
     */
    @Scheduled(cron = "0 0 9 * * 1", zone = "Asia/Tomsk")
    public void reportAboutNotHappenedMeetings() {
        log.info("Scheduled not happened meetings summary started");

        var now = OffsetDateTime.now(REPORT_ZONE);
        var dateAfter = now.minusDays(MEETING_SUMMARY_PERIOD);

        var period = MeetingSpecification.startDateAfter(dateAfter);
        meetingEventsProducer.sendMeetingSummaryEvents(findScheduledMissedMeetings(period, now));
        log.info("Scheduled not happened meetings summary completed");
    }

    @Transactional(readOnly = true)
    public List<MeetingSummaryEvent> currentMissedMeetings() {
        var now = OffsetDateTime.now(REPORT_ZONE);
        var monday = now.toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        var start = monday.atTime(LocalTime.of(9, 0)).atZone(REPORT_ZONE).toOffsetDateTime();
        var week = MeetingSpecification.startDateAfter(start).and(MeetingSpecification.startDateBefore(now));
        var organization = OrganizationContext.getOrganizationId().filter(id -> !OrganizationContext.isOverlord());
        var period = organization.map(id -> week.and(MeetingSpecification.organizationEquals(id))).orElse(week);
        return findMissedMeetings(period, now, true);
    }

    private List<MeetingSummaryEvent> findScheduledMissedMeetings(
            Specification<Meeting> period, OffsetDateTime now) {
        var read = new TransactionTemplate(transactions);
        read.setReadOnly(true);
        read.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        try {
            return read.execute(status -> findMissedMeetings(period, now, true));
        } catch (DataAccessException exception) {
            if (!(NestedExceptionUtils.getMostSpecificCause(exception) instanceof SQLException sql)
                    || !isSchemaUnavailable(sql.getSQLState())) {
                throw exception;
            }
            log.warn("Stream calendar unavailable (SQLSTATE {}). Generating weekly summary without gap filtering.",
                    sql.getSQLState());
            return read.execute(status -> findMissedMeetings(period, now, false));
        }
    }

    private static boolean isSchemaUnavailable(String state) {
        return "42P01".equals(state) || "3F000".equals(state) || "42501".equals(state);
    }

    private List<MeetingSummaryEvent> findMissedMeetings(
            Specification<Meeting> period, OffsetDateTime now, boolean applyCalendar) {
        Specification<Meeting> isCancelled = MeetingSpecification.withStatus(MeetingStatus.COMPLETED_AS_NOT_HAPPENED);
        Specification<Meeting> isScheduled = MeetingSpecification.withStatus(MeetingStatus.SCHEDULED);
        Specification<Meeting> isOverdue = MeetingSpecification.startDateBefore(now);

        Specification<Meeting> statusCondition = isCancelled.or(isScheduled.and(isOverdue));
        var baseSpec = period.and(statusCondition);
        var spec = applyCalendar ? baseSpec.and(reportCalendar.included(null)) : baseSpec;

        List<Meeting> meetings = meetingRepository.findAll(spec);
        List<MeetingSummaryEvent> meetingSummaryEvents = new ArrayList<>();
        for (Meeting meeting : meetings) {
            if (Boolean.TRUE.equals(meeting.getTeamCardPassive())) {
                continue;
            }
            String trackerFullName = meeting.getTrackerFullName() != null
                    ? meeting.getTrackerFullName()
                    : "Не назначен";

            var meetingSummaryEvent = MeetingSummaryEvent.builder()
                    .meetingNumber(meeting.getNumber())
                    .meetingLink(getMeetingLink(meeting))
                    .teamCardId(meeting.getTeamCardId())
                    .trackerFullName(trackerFullName)
                    .build();

            meetingSummaryEvents.add(meetingSummaryEvent);
        }

        return meetingSummaryEvents;
    }

    private String getMeetingLink(Meeting meeting) {
        var httpUrl = appProperties.getAppUrl() + "/meeting/{meetingId}";
        return UriComponentsBuilder.fromUriString(httpUrl, UriComponentsBuilder.ParserType.WHAT_WG)
                .queryParam("teamId", "{teamId}")
                .build(meeting.getId(), meeting.getTeamCardId())
                .toString();
    }
}
