package net.trackme.backend.repos;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Tuple;
import jakarta.persistence.criteria.Selection;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import net.trackme.backend.domain.TeamCard;
import net.trackme.backend.domain.spec.TeamCardOrdering;
import net.trackme.backend.domain.spec.TeamCardSpecification;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.support.PageableExecutionUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.UUID;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public class TeamCardsRepositoryImpl implements TeamCardsRepositoryCustom {
    @Value("${MEETING_DB_SCHEMA:meeting_service}")
    private String meetingSchema;

    @Value("${BACKEND_DB_SCHEMA:backend}")
    private String backendSchema;

    private static final String USERNAME_FIELD = "username";

    @PersistenceContext
    private EntityManager entityManager;

    @Override
    public Page<TeamCard> findAllByStreamOrder(Specification<TeamCard> spec, Pageable pageable) {
        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        CriteriaQuery<Tuple> query = cb.createTupleQuery();
        Root<TeamCard> root = query.from(TeamCard.class);
        var filters = spec == null ? TeamCardSpecification.hasStream()
                : spec.and(TeamCardSpecification.hasStream());
        Predicate predicate = filters.toPredicate(root, query, cb);
        var ordering = pageable.getSort().getOrderFor(TeamCardOrdering.TEAM_ACTIVITY_SORT_PROPERTY) != null
                ? TeamCardOrdering.byTeamDetails(root, cb)
                : TeamCardOrdering.byStreamEndDate(root, query, cb);
        List<Selection<?>> selections = new ArrayList<>();
        selections.add(root.alias("teamCard"));
        selections.addAll(ordering.orders().stream().map(Order::getExpression).toList());
        query.multiselect(selections).distinct(true)
                .where(predicate, ordering.selectedStream()).orderBy(ordering.orders());

        var typedQuery = entityManager.createQuery(query);
        if (pageable.isPaged()) {
            typedQuery.setFirstResult(Math.toIntExact(pageable.getOffset()));
            typedQuery.setMaxResults(pageable.getPageSize());
        }
        var cards = typedQuery.getResultList().stream()
                .map(tuple -> tuple.get("teamCard", TeamCard.class)).toList();
        return PageableExecutionUtils.getPage(cards, pageable, () -> {
            CriteriaQuery<Long> count = cb.createQuery(Long.class);
            Root<TeamCard> countRoot = count.from(TeamCard.class);
            count.select(cb.countDistinct(countRoot)).where(filters.toPredicate(countRoot, count, cb));
            return entityManager.createQuery(count).getSingleResult();
        });
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, Adjustment> reportAdjustments(Specification<TeamCard> spec) {
        var hasGaps = entityManager.createNativeQuery(
                "select exists (select 1 from {h-schema}stream_report_gap)", Boolean.class)
                .getSingleResult();
        if (Boolean.FALSE.equals(hasGaps)) {
            return Map.of();
        }
        var cb = entityManager.getCriteriaBuilder();
        var query = cb.createQuery(UUID.class);
        var root = query.from(TeamCard.class);
        query.select(root.get("id")).distinct(true);
        if (spec != null) {
            var predicate = spec.toPredicate(root, query, cb);
            if (predicate != null) {
                query.where(predicate);
            }
        }
        var ids = entityManager.createQuery(query).getResultList();
        if (ids.isEmpty()) {
            return Map.of();
        }

        var previousSearchPath = entityManager.createNativeQuery(
                "select current_setting('search_path')", String.class).getSingleResult();
        // Check the meeting relations explicitly before putting both schemas on the search path.
        // A missing meeting schema must not cause the query to read the legacy backend table.
        entityManager.createNativeQuery("""
                        select set_config('search_path',
                            quote_ident(:meetingSchema) || ', ' || quote_ident(:backendSchema) || ', pg_temp', true)
                        where cast(quote_ident(:meetingSchema) || '.meeting' as regclass) is not null
                          and cast(quote_ident(:meetingSchema) || '.meeting_stream' as regclass) is not null
                        """, String.class)
                .setParameter("meetingSchema", meetingSchema)
                .setParameter("backendSchema", backendSchema)
                .getSingleResult();
        var changes = new HashMap<UUID, Adjustment>();
        for (int i = 0; i < ids.size(); i += 500) {
            loadAdjustments(ids.subList(i, Math.min(i + 500, ids.size())), changes);
        }
        entityManager.createNativeQuery("select set_config('search_path', :path, true)", String.class)
                .setParameter("path", previousSearchPath).getSingleResult();
        return changes;
    }

    private void loadAdjustments(List<UUID> ids, Map<UUID, Adjustment> changes) {
        var rows = entityManager.createNativeQuery("""
                with excluded as (
                    select m.team_card_id, m.id, m.status
                    from meeting m
                    where m.team_card_id in (:ids)
                      and exists (
                          select 1
                          from meeting_stream link
                          join {h-schema}stream_report_gap g on g.stream_id = link.stream_id
                          where link.meeting_id = m.id
                            and (exists (
                                select 1 from {h-schema}stream_team_card current_link
                                where current_link.team_id = m.team_card_id
                                  and current_link.stream_id = link.stream_id
                            ) or not exists (
                                select 1 from meeting_stream saved
                                join {h-schema}stream_team_card current_link
                                  on current_link.stream_id = saved.stream_id
                                  and current_link.team_id = m.team_card_id
                                where saved.meeting_id = m.id
                            ))
                            and m.start_date >= (cast(g.first_day as timestamp) at time zone 'Asia/Tomsk')
                            and m.start_date < (cast(g.next_start as timestamp) at time zone 'Asia/Tomsk')
                      )
                )
                select e.team_card_id, count(*) filter (where e.status = 'COMPLETED'),
                       coalesce((select round(avg(mg.grade), 2) from {h-schema}meeting_grade mg
                                 where mg.team_card_id = e.team_card_id
                                 and not exists (select 1 from excluded x where x.id = mg.meeting_id)), 0)
                from excluded e group by e.team_card_id
                """, Object[].class)
                .setParameter("ids", ids).getResultList();
        for (Object value : rows) {
            var row = (Object[]) value;
            changes.put((UUID) row[0], new Adjustment(((Number) row[1]).intValue(), (BigDecimal) row[2]));
        }
    }

    @Override
    public Map<String, Double> getAverageGradesByUser(Specification<TeamCard> spec) {
        return getAverageGradesByUser(spec, Map.of());
    }

    @Override
    public Map<String, Double> getAverageGradesByUser(Specification<TeamCard> spec,
                                                      Map<UUID, Adjustment> changes) {
        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        CriteriaQuery<Tuple> query = cb.createTupleQuery();
        Root<TeamCard> root = query.from(TeamCard.class);

        jakarta.persistence.criteria.Expression<BigDecimal> grade = root.get("averageGrade");
        if (!changes.isEmpty()) {
            var adjusted = cb.<UUID, BigDecimal>selectCase(root.<UUID>get("id"));
            changes.forEach((id, change) -> adjusted.when(id, change.grade()));
            grade = adjusted.otherwise(grade);
        }
        query.multiselect(
                root.get(USERNAME_FIELD).alias(USERNAME_FIELD),
                cb.avg(grade).alias("avgGrade")
        );

        if (spec != null) {
            Predicate predicate = spec.toPredicate(root, query, cb);
            if (predicate != null) {
                query.where(predicate);
            }
        }

        query.groupBy(root.get(USERNAME_FIELD));

        return entityManager.createQuery(query)
                .getResultList()
                .stream()
                .collect(Collectors.toMap(
                        tuple -> tuple.get(USERNAME_FIELD, String.class),
                        tuple -> {
                            Double avg = tuple.get("avgGrade", Double.class);
                            return avg != null ? avg : 0.0;
                        }
                ));
    }
}
