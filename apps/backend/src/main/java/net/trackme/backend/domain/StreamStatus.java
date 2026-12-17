package net.trackme.backend.domain;

import java.time.LocalDate;

public enum StreamStatus {
    PLANNED, ACTIVE, COMPLETED;

    public static StreamStatus on(LocalDate start, LocalDate end, LocalDate today) {
        if (end != null && today.isAfter(end)) {
            return COMPLETED;
        }
        if (start != null && today.isBefore(start)) {
            return PLANNED;
        }
        return ACTIVE;
    }
}
