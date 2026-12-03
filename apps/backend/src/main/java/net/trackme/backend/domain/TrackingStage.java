package net.trackme.backend.domain;

import java.time.LocalDate;

public record TrackingStage(LocalDate startDate, LocalDate endDate) {
}
