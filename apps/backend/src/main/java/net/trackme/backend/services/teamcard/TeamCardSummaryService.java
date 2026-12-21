package net.trackme.backend.services.teamcard;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.trackme.backend.domain.Stream;
import net.trackme.backend.domain.TeamCard;
import net.trackme.backend.services.exceptions.TeamCardNotFoundException;
import net.trackme.backend.messaging.TeamCardLowGradeSummaryEvent;
import net.trackme.backend.messaging.TeamCardSummaryEvent;
import net.trackme.backend.repos.TeamCardsRepository;
import net.trackme.backend.repos.TeamCardsRepositoryCustom.Adjustment;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DataAccessException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.data.domain.Sort;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Сервис для формирования сводок по карточкам команд.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TeamCardSummaryService {

    /**
     * Низкий рейтинг.
     */
    private static final double LOW_GRADE = 0.25;

    /**
     * Количество команд на странице сводки.
     */
    private static final int SUMMARY_PAGE_SIZE = 10;

    /**
     * Сервис карточек команд.
     */
    private final TeamCardsService teamCardsService;

    /**
     * Репозиторий карточек команд.
     */
    private final TeamCardsRepository teamCardsRepository;

    /**
     * Поставщик сообщений карточек команд.
     */
    private final TeamCardEventsProducer teamCardEventsProducer;

    /**
     * Контекст загруженных сущностей, освобождаемый после каждой страницы.
     */
    private final EntityManager entityManager;
    private final WeeklyTeamReports weeklyTeamReports;
    private final PlatformTransactionManager transactions;

    /**
     * Сообщить о командах с низким рейтингом.
     */
    @Scheduled(cron = "0 0 9 * * 1", zone = "Asia/Tomsk")
    public void reportAboutTeamCardLowGrades() {
        log.info("Scheduled team card low grade summary started");
        var runAt = Instant.now();
        var rows = collectScheduledLowGradeRows();
        if (!rows.isEmpty()) {
            teamCardEventsProducer.sendTeamCardLowGradeSummaryEvent(rows);
        }
        weeklyTeamReports.archiveLowGrade(runAt, rows);
        log.info("Scheduled team card low grade summary completed");
    }

    /**
     * Отправить сводку о командах с пропущенными встречами.
     *
     * @param meetingSummaryEvents Событие пропущенных встреч
     */
    public void sendTeamCardsSummary(
            Instant sentAt, List<Map<String, String>> meetingSummaryEvents) {
        var rows = buildMissedMeetingSummary(meetingSummaryEvents);
        if (!rows.isEmpty()) {
            teamCardEventsProducer.sendTeamCardSummaryEvent(rows);
        }
        weeklyTeamReports.archiveMissedMeetings(sentAt, rows);
    }

    public List<TeamCardSummaryEvent> buildMissedMeetingSummary(
            List<Map<String, String>> meetingSummaryEvents) {
        List<TeamCardSummaryEvent> teamCardSummaryEvents = new ArrayList<>();

        for (var meetingSummaryEvent : meetingSummaryEvents) {
            var teamCardId = UUID.fromString(meetingSummaryEvent.get("teamCardId"));

            try {
                var teamCard = teamCardsService.getTeamCard(teamCardId);
                if (Boolean.TRUE.equals(teamCard.getPassive())) {
                    continue;
                }

                getStreamByTeamCard(teamCard).ifPresentOrElse(stream -> {
                    String trackerFullName = meetingSummaryEvent.getOrDefault(
                            "trackerFullName", "Не назначен");

                    TeamCardSummaryEvent teamCardSummaryEvent =
                            TeamCardSummaryEvent.builder()
                                    .teamCardId(teamCard.getId())
                                    .teamCardName(teamCard.getName())
                                    .streamName(stream.getName())
                                    .meetingNumber(meetingSummaryEvent.get("meetingNumber"))
                                    .meetingLink(meetingSummaryEvent.get("meetingLink"))
                                    .trackerFullName(trackerFullName)
                                    .organizationId(resolveOrganizationId(teamCard, stream))
                                    .organizationName(resolveOrganizationName(teamCard, stream))
                                    .build();

                    teamCardSummaryEvents.add(teamCardSummaryEvent);
                }, () -> log.info("Team card {} has no active streams.", teamCard.getId()));
            } catch (TeamCardNotFoundException e) {
                log.warn("Team card {} not found, skipping: {}", teamCardId, e.getMessage());
            }
        }

        return teamCardSummaryEvents;
    }

    /**
     * Отправляет сводку о командах с низким рейтингом.
     */
    @Transactional(readOnly = true)
    public List<TeamCardLowGradeSummaryEvent> buildLowGradeSummary() {
        return collectLowGradeRows(true);
    }

    private List<TeamCardLowGradeSummaryEvent> collectScheduledLowGradeRows() {
        var read = new TransactionTemplate(transactions);
        read.setReadOnly(true);
        read.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        try {
            return read.execute(status -> collectLowGradeRows(true));
        } catch (DataAccessException exception) {
            if (!(NestedExceptionUtils.getMostSpecificCause(exception) instanceof SQLException sql)
                    || !isSchemaUnavailable(sql.getSQLState())) {
                throw exception;
            }
            log.warn("Calendar adjustment unavailable (SQLSTATE {}). Generating weekly summary using stored grades.",
                    sql.getSQLState());
            return read.execute(status -> collectLowGradeRows(false));
        }
    }

    private static boolean isSchemaUnavailable(String state) {
        return "42P01".equals(state) || "3F000".equals(state) || "42501".equals(state);
    }

    private List<TeamCardLowGradeSummaryEvent> collectLowGradeRows(boolean adjustGrades) {
        var pageRequest = PageRequest.of(0, SUMMARY_PAGE_SIZE, Sort.by("id"));
        List<TeamCardLowGradeSummaryEvent> summaryEvents = new ArrayList<>();
        Slice<TeamCard> teamCards;

        do {
            teamCards = teamCardsRepository.findAllBy(pageRequest);
            summaryEvents.addAll(buildTeamCardLowGradeSummaryEvents(teamCards.getContent(), adjustGrades));
            entityManager.clear();
            pageRequest = pageRequest.next();
        } while (teamCards.hasNext());

        return summaryEvents;
    }

    /**
     * Формирует строки общей сводки для одной страницы, не отправляя отдельное письмо.
     *
     * @param batch страница команд
     * @param adjustGrades учитывать перерывы в календаре потока
     * @return строки сводки без ссылок на загруженные сущности
     */
    private List<TeamCardLowGradeSummaryEvent> buildTeamCardLowGradeSummaryEvents(
            List<TeamCard> batch, boolean adjustGrades) {
        List<TeamCardLowGradeSummaryEvent> teamCardLowGradeSummaryEvents = new ArrayList<>();

        if (batch.isEmpty()) {
            return List.of();
        }
        var ids = batch.stream().map(TeamCard::getId).toList();
        var changes = adjustGrades
                ? teamCardsRepository.reportAdjustments((root, query, cb) -> root.get("id").in(ids))
                : Map.<UUID, Adjustment>of();
        java.util.function.Function<TeamCard, BigDecimal> grade = card -> {
            var adjusted = changes.get(card.getId());
            return adjusted == null ? card.getAverageGrade() : adjusted.grade();
        };
        var teamCards = batch.stream()
                .filter(teamCard -> !Boolean.TRUE.equals(teamCard.getPassive()))
                .filter(teamCard -> grade.apply(teamCard)
                        .compareTo(BigDecimal.valueOf(LOW_GRADE)) <= 0)
                .toList();

        log.info("Found {} team cards with low grade", teamCards.size());

        if (teamCards.isEmpty()) {
            log.info("No team cards with low grade");
            return List.of();
        }

        for (var teamCard : teamCards) {
            log.info("Processing teamCard: name={}, avgGrade={}, trackerFullName={}",
                teamCard.getName(), grade.apply(teamCard), teamCard.getTrackerFullName());

            getStreamByTeamCard(teamCard).ifPresentOrElse(stream -> {
                String trackerFullName = teamCard.getTrackerFullName() != null
                        ? teamCard.getTrackerFullName()
                        : "Не назначен";

                log.info("Adding to summary: stream={}, team={}, tracker={}, grade={}",
                    stream.getName(), teamCard.getName(), trackerFullName,
                    grade.apply(teamCard));

                TeamCardLowGradeSummaryEvent event = TeamCardLowGradeSummaryEvent.builder()
                        .teamCardId(teamCard.getId())
                        .teamCardName(teamCard.getName())
                        .streamName(stream.getName())
                        .averageGrade(grade.apply(teamCard))
                        .trackerFullName(trackerFullName)
                        .organizationId(resolveOrganizationId(teamCard, stream))
                        .organizationName(resolveOrganizationName(teamCard, stream))
                        .build();

                teamCardLowGradeSummaryEvents.add(event);
            }, () -> log.info("Team card {} has no active streams.", teamCard.getId()));
        }

        return teamCardLowGradeSummaryEvents;
    }

    /**
     * Получает активный поток для карточки команды.
     *
     * @param teamCard карточка команды
     * @return Optional с активным потоком или пустой Optional
     */
    private Optional<Stream> getStreamByTeamCard(TeamCard teamCard) {
        return teamCard.getStreams().stream().filter(Stream::isActive).findFirst();
    }

    /**
     * Определяет идентификатор организации для сводки.
     * Если у карточки команды организация не указана, используется организация потока.
     *
     * @param teamCard карточка команды
     * @param stream   активный поток
     * @return идентификатор организации или {@code null}, если организация неизвестна
     */
    private String resolveOrganizationId(TeamCard teamCard, Stream stream) {
        if (teamCard.getOrganizationId() != null) {
            return teamCard.getOrganizationId().toString();
        }
        return stream.getOrganizationId() != null
                ? stream.getOrganizationId().toString()
                : null;
    }

    /**
     * Определяет название организации для сводки.
     * Если у карточки команды название не указано, используется название организации потока.
     *
     * @param teamCard карточка команды
     * @param stream   активный поток
     * @return название организации или {@code null}, если организация неизвестна
     */
    private String resolveOrganizationName(TeamCard teamCard, Stream stream) {
        if (teamCard.getOrganizationName() != null && !teamCard.getOrganizationName().isBlank()) {
            return teamCard.getOrganizationName();
        }
        return stream.getOrganizationName();
    }
}
