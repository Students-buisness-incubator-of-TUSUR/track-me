package net.trackme.backend.services.teamcard.report;

import lombok.RequiredArgsConstructor;

import net.trackme.backend.domain.TeamCard;
import net.trackme.backend.mapping.TeamCardMapper;
import net.trackme.backend.repos.TeamCardsRepository;
import net.trackme.backend.rest.api.teamcard.dto.TeamCardReportRecordDto;
import net.trackme.backend.services.organization.OrganizationContext;
import net.trackme.commons.filters.Filter;

import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;

import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.trackme.backend.repos.TeamCardsRepositoryCustom.Adjustment;
import java.util.stream.IntStream;

import static net.trackme.backend.domain.spec.TeamCardSpecification.*;

@Service
@RequiredArgsConstructor
public class TeamCardsReportServiceImpl implements TeamCardsReportService {
    private static final Sort DEFAULT_REPORT_SORT =
            Sort.by(Sort.Direction.ASC, "organizationName");

    private static final String ORGANIZATION_CACHE_KEY =
            "T(java.util.Objects).toString("
                    + "@organizationContext.getOrganizationId().orElse(null), 'none')";

    private final TeamCardsReportExcelGenerator excelGenerator;

    private final TeamCardsRepository teamCardsRepository;

    private final TeamCardMapper teamCardMapper;

    private final OrganizationContext organizationContext;
    private final PlatformTransactionManager transactions;

    @Override
    @Cacheable(value = "team-cards-report-all",
               key = ORGANIZATION_CACHE_KEY + " + '-' + #filters.hashCode()")
    public List<TeamCardReportRecordDto> getReportRecords(List<Filter> filters) {
        var queryContext = prepareReportQueryContext(filters);
        var allCards = teamCardsRepository.findAll(queryContext.fetchSpec(), DEFAULT_REPORT_SORT);
        return mapAndEnrichToDto(allCards, queryContext);
    }

    @Override
    @Cacheable(value = "team-cards-report-page",
               key = ORGANIZATION_CACHE_KEY + " + '-' + #filters.hashCode()"
                       + " + '-' + #pageable.pageNumber + '-' + #pageable.pageSize"
                       + " + '-' + #pageable.sort")
    public Page<TeamCardReportRecordDto> getReportRecords(List<Filter> filters, Pageable pageable) {
        var queryContext = prepareReportQueryContext(filters);
        var effectivePageable = withDefaultSort(pageable);

        Page<TeamCard> cardPage = teamCardsRepository.findAll(
                queryContext.fetchSpec(),
                effectivePageable
        );

        if (cardPage.isEmpty()) {
            return Page.empty(effectivePageable);
        }

        var enrichedContent = mapAndEnrichToDto(cardPage.getContent(), queryContext);
        return new PageImpl<>(enrichedContent, effectivePageable, cardPage.getTotalElements());
    }

    @Override
    public void streamRecordsToExcel(
            List<Filter> filters,
            int fetchPageSize,
            int exportLimit,
            OutputStream outputStream
    ) throws IOException {
        var queryContext = prepareReportQueryContext(filters);
        var recordStream = IntStream.iterate(0, i -> i + 1)
                .mapToObj(page -> {
                    var cardPage = teamCardsRepository.findAll(
                            queryContext.fetchSpec(),
                            PageRequest.of(page, fetchPageSize, DEFAULT_REPORT_SORT)
                    );
                    if (cardPage.isEmpty()) {
                        return List.<TeamCardReportRecordDto>of();
                    }
                    return mapAndEnrichToDto(cardPage.getContent(), queryContext);
                })
                .takeWhile(batch -> !batch.isEmpty())
                .flatMap(Collection::stream)
                .limit(exportLimit);

        excelGenerator.generate(recordStream, outputStream);
    }


    /**
     * Строит спецификацию для выборки карточек команд в отчёте.
     *
     * @param filters список фильтров от клиента
     * @return спецификация для запроса к БД
     */
    private Specification<TeamCard> buildTeamCardSpecForReport(List<Filter> filters) {
        Specification<TeamCard> spec = withFilters(filters).and(hasStream());
        var organizationId = organizationContext.getOrganizationId();
        if (organizationId.isPresent() && !organizationContext.isOverlord()) {
            spec = spec.and(organizationEquals(organizationId.get()));
        }
        return spec;
    }

    /**
     * Добавляет сортировку по названию организации, если клиент её не указал.
     *
     * @param pageable параметры страницы
     * @return параметры страницы с сортировкой по организации
     */
    private Pageable withDefaultSort(Pageable pageable) {
        if (pageable.isUnpaged() || pageable.getSort().isSorted()) {
            return pageable;
        }
        return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                DEFAULT_REPORT_SORT);
    }

    /**
     * Вспомогательный контекст для агрегации данных отчёта.
     * Хранит спецификацию для выборки карточек и мапу средних оценок.
     *
     * @param changes корректировки только для команд со встречами в перерыве
     * @param fetchSpec   спецификация для выборки {@link TeamCard} с необходимыми связями (Fetch JOIN)
     * @param gradeByUser мапа, где ключ — имя пользователя (трекера), значение — средняя оценка его команд
     */
    private record ReportQueryContext(
            Specification<TeamCard> baseSpec,
            Specification<TeamCard> fetchSpec,
            Map<String, Double> gradeByUser,
            Map<UUID, Adjustment> changes
    ) {}

    /**
     * Подготавливает контекст для выполнения запросов к БД при формировании отчёта.
     * Сначала строит базовую спецификацию, затем на её основе рассчитывает средние оценки,
     * и в конце добавляет условия для загрузки связанных сущностей (решение проблемы N+1).
     *
     * @param filters список фильтров, переданных клиентом
     * @return объект {@link ReportQueryContext}, содержащий готовую спецификацию и рассчитанные оценки
     */
    private ReportQueryContext prepareReportQueryContext(List<Filter> filters) {
        var baseSpec = buildTeamCardSpecForReport(filters);
        Map<UUID, Adjustment> changes = CalendarReportRead.withFallback(transactions,
                () -> teamCardsRepository.reportAdjustments(baseSpec), Map::of);
        // The grade filter and the report both use the same stored grade.
        var gradeByUser = teamCardsRepository.getAverageGradesByUser(baseSpec);
        var fetchSpec = baseSpec.and(withFetchJoins());
        return new ReportQueryContext(baseSpec, fetchSpec, gradeByUser, changes);
    }

    /**
     * Преобразует коллекцию сущностей {@link TeamCard} в список DTO для отчёта
     * и обогащает каждую запись средней оценкой пользователя (трекера).
     *
     * @param teamCards   коллекция сущностей карточек команд
     * @param context оценки и поправки для текущей выборки
     * @return список готовых к отправке клиенту {@link TeamCardReportRecordDto}
     */
    private List<TeamCardReportRecordDto> mapAndEnrichToDto(
            Collection<TeamCard> teamCards,
            ReportQueryContext context) {

        return teamCards.stream()
                .map(teamCardMapper::mapToReportDto)
                .map(record -> {
                    var change = record.teamId() == null ? null : context.changes().get(record.teamId());
                    return change == null ? record
                            : record.withMeetingsCountFact(change.completedMeetings());
                })
                .map(record -> applyUserGrade(record, context.gradeByUser()))
                .toList();
    }

    /**
     * Применяет рассчитанную среднюю оценку пользователя к записи отчёта.
     * Если оценка для пользователя не найдена, возвращает запись без изменений.
     *
     * @param record      запись отчёта
     * @param gradeByUser map: username → средняя оценка
     * @return запись с заполненным полем {@code averageUserGrade}, либо исходная запись
     */
    private TeamCardReportRecordDto applyUserGrade(TeamCardReportRecordDto record,
                                                   Map<String, Double> gradeByUser) {
        var userGrade = gradeByUser.get(record.username());
        return userGrade != null
                ? record.withAverageUserGrade(BigDecimal.valueOf(userGrade)
                .setScale(2, RoundingMode.HALF_UP))
                : record;
    }
}
