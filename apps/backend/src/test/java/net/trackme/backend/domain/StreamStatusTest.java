package net.trackme.backend.domain;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class StreamStatusTest {
    @Test
    void includesFirstAndLastDay() {
        var start = LocalDate.of(2027, 1, 4);
        var end = start.plusDays(20);
        assertEquals(StreamStatus.PLANNED, StreamStatus.on(start, end, start.minusDays(1)));
        assertEquals(StreamStatus.ACTIVE, StreamStatus.on(start, end, start));
        assertEquals(StreamStatus.ACTIVE, StreamStatus.on(start, end, end));
        assertEquals(StreamStatus.COMPLETED, StreamStatus.on(start, end, end.plusDays(1)));
        assertEquals(StreamStatus.ACTIVE, StreamStatus.on(null, null, start));
    }
}
