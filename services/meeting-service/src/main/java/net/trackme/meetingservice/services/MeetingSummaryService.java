package net.trackme.meetingservice.services;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.trackme.meetingservice.configuration.AppProperties;
import net.trackme.meetingservice.dao.MeetingRepository;
import net.trackme.meetingservice.entities.Meeting;
import net.trackme.meetingservice.entities.MeetingSpecification;
import net.trackme.meetingservice.entities.MeetingStatus;
import net.trackme.meetingservice.messaging.own.MeetingSummaryEvent;
import net.trackme.meetingservice.messaging.own.MeetingEventsProducer;
import net.trackme.meetingservice.services.organization.OrganizationContext;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.UriComponentsBuilder;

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
    private static final LocalTime WEEKLY_REPORT_TIME = LocalTime.of(9, 0);
    private static final ZoneId REPORT_ZONE = ZoneId.of("Asia/Tomsk");

    /**
     * Репозиторий встреч.
     */
    private final MeetingRepository meetingRepository;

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
    @Transactional
    @Scheduled(cron = "0 0 9 * * 1", zone = "Asia/Tomsk")
    public void reportAboutNotHappenedMeetings() {
        log.info("Scheduled not happened meetings summary started");

        publishMissedMeetings(OffsetDateTime.now(REPORT_ZONE));
        log.info("Scheduled not happened meetings summary completed");
    }

    void publishMissedMeetings(OffsetDateTime now) {
        var cutoff = reportWeekStart(now);
        meetingEventsProducer.sendMeetingSummaryEvents(findMissedMeetings(
                meetingsInPeriod(cutoff.minusWeeks(1), cutoff)));
    }

    @Transactional(readOnly = true)
    public List<MeetingSummaryEvent> currentMissedMeetings() {
        return currentMissedMeetings(OffsetDateTime.now(REPORT_ZONE));
    }

    List<MeetingSummaryEvent> currentMissedMeetings(OffsetDateTime now) {
        var week = meetingsInPeriod(reportWeekStart(now), now);
        var organization = OrganizationContext.getOrganizationId().filter(id -> !OrganizationContext.isOverlord());
        var period = organization.map(id -> week.and(MeetingSpecification.organizationEquals(id))).orElse(week);
        return findMissedMeetings(period);
    }

    private static OffsetDateTime reportWeekStart(OffsetDateTime now) {
        var monday = now.atZoneSameInstant(REPORT_ZONE).toLocalDate()
                .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        var start = monday.atTime(WEEKLY_REPORT_TIME).atZone(REPORT_ZONE).toOffsetDateTime();
        return now.isBefore(start) ? start.minusWeeks(1) : start;
    }

    private static Specification<Meeting> meetingsInPeriod(OffsetDateTime from, OffsetDateTime until) {
        return MeetingSpecification.startDateAfter(from).and(MeetingSpecification.startDateBefore(until));
    }

    private List<MeetingSummaryEvent> findMissedMeetings(Specification<Meeting> period) {
        var missed = MeetingSpecification.withStatus(MeetingStatus.COMPLETED_AS_NOT_HAPPENED)
                .or(MeetingSpecification.withStatus(MeetingStatus.SCHEDULED));
        var spec = period.and(missed);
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
