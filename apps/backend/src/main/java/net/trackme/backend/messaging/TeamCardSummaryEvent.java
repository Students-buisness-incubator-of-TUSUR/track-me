package net.trackme.backend.messaging;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.util.UUID;
import lombok.Builder;

@Builder
public record TeamCardSummaryEvent(
        String teamCardName,
        String streamName,
        String meetingNumber,
        String meetingLink,
        String trackerFullName,
        String organizationId,
        String organizationName,
        @JsonIgnore UUID teamCardId
) {}
