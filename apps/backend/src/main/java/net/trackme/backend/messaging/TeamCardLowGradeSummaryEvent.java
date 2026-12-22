package net.trackme.backend.messaging;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.util.UUID;
import lombok.Builder;

import java.math.BigDecimal;

@Builder
public record TeamCardLowGradeSummaryEvent(
        String teamCardName,
        String streamName,
        BigDecimal averageGrade,
        String trackerFullName,
        String organizationId,
        String organizationName,
        @JsonIgnore UUID teamCardId
) {}
