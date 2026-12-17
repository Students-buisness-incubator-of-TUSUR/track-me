package net.trackme.backend.repos;

import net.trackme.backend.domain.TeamCard;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.Map;

public interface TeamCardsRepositoryCustom {

    Map<String, Double> getAverageGradesByUser(Specification<TeamCard> spec);

    record Adjustment(int excluded, BigDecimal grade) {}

    Map<UUID, Adjustment> reportAdjustments(Specification<TeamCard> spec);

    Map<String, Double> getAverageGradesByUser(Specification<TeamCard> spec,
                                               Map<UUID, Adjustment> changes);

    Page<TeamCard> findAllByStreamOrder(Specification<TeamCard> spec, Pageable pageable);
}
