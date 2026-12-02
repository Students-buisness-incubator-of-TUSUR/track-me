package net.trackme.backend.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class TeamCardTrackingStagesTest {

    @Test
    void countsOnlyTheFirstStageDuringTheBreak() {
        var stream = Stream.builder()
                .meetingsCount(8)
                .trackingStages(List.of(
                        new TrackingStage(LocalDate.of(2027, 10, 1), LocalDate.of(2027, 10, 28)),
                        new TrackingStage(LocalDate.of(2027, 12, 1), LocalDate.of(2028, 12, 28))))
                .build();

        assertThat(TeamCard.calculateMeetingsPlan(stream, LocalDate.of(2027, 9, 30))).isZero();
        assertThat(TeamCard.calculateMeetingsPlan(stream, LocalDate.of(2027, 10, 8))).isEqualTo(2);
        assertThat(TeamCard.calculateMeetingsPlan(stream, LocalDate.of(2027, 11, 15))).isEqualTo(4);
        assertThat(TeamCard.calculateMeetingsPlan(stream, LocalDate.of(2027, 12, 1))).isEqualTo(5);
        assertThat(TeamCard.calculateMeetingsPlan(stream, LocalDate.of(2028, 12, 28))).isEqualTo(8);
    }

    @Test
    void usesTheStreamPeriodWhenNoStagesAreSet() {
        var stream = Stream.builder()
                .startDate(LocalDate.of(2027, 10, 1))
                .endDate(LocalDate.of(2027, 10, 28))
                .meetingsCount(4)
                .trackingStages(List.of())
                .build();

        assertThat(TeamCard.calculateMeetingsPlan(stream, LocalDate.of(2027, 10, 15))).isEqualTo(3);
    }
}
