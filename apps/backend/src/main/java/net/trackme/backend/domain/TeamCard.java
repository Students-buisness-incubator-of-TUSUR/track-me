package net.trackme.backend.domain;

import jakarta.persistence.*;
import lombok.*;
import net.trackme.backend.models.TeamCardStatus;
import org.hibernate.annotations.UuidGenerator;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Getter
@Setter
@Entity
@Builder
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "team_card")
public class TeamCard {

    @Id
    @Column(
            nullable = false,
            updatable = false)
    @GeneratedValue
    @UuidGenerator
    private UUID id;

    @Column(nullable = false)
    private String name;

    @Column(name = "tracker_full_name")
    private String trackerFullName;

    @Column(columnDefinition = "text")
    private String description;

    @Column(nullable = false)
    @Builder.Default
    private Boolean enabled = true;

    /**
     * Пассивный статус команды.
     * Если true - команда не доступна для редактирования трекером,
     * её рейтинг фиксируется, а план встреч отображается как есть.
     */
    @Column(nullable = false)
    @Builder.Default
    private Boolean passive = false;

    @Column(length = 32)
    @Enumerated(EnumType.STRING)
    private TeamCardStatus status;

    @Column(nullable = false)
    private String username;

    @Column(nullable = false)
    private String meetingRoomLink;

    /** Идентификатор организации, которой принадлежит карточка команды. */
    @Column(name = "organization_id")
    private UUID organizationId;

    /** Название организации (денормализовано для фильтрации и отчётов). */
    @Column(name = "organization_name")
    private String organizationName;

    @ManyToMany(
            fetch = FetchType.EAGER,
            cascade = CascadeType.DETACH)
    @JoinTable(
            name = "team_card_nti_market",
            joinColumns = @JoinColumn(name = "team_card_id"),
            inverseJoinColumns = @JoinColumn(name = "nti_market_id"))
    @Builder.Default
    private List<NTIMarket> ntiMarkets = new ArrayList<>();

    @Column(nullable = false, name = "readiness_level")
    @Enumerated(EnumType.STRING)
    private ReadinessLevel readinessLevel;

    @ManyToMany(fetch = FetchType.EAGER, cascade = CascadeType.DETACH)
    @JoinTable(
            name = "stream_team_card",
            joinColumns = @JoinColumn(name = "team_id"),
            inverseJoinColumns = @JoinColumn(name = "stream_id")
    )
    @OrderBy("startDate DESC")
    @Builder.Default
    private Set<Stream> streams = new HashSet<>();

    @Column(name = "average_grade", precision = 3, scale = 2)
    @Builder.Default
    private BigDecimal averageGrade = BigDecimal.ZERO;

    @Builder.Default
    private Integer meetingsCount = 0;

    @Builder.Default
    private Integer meetingsCompletedCount = 0;

    @Builder.Default
    private Integer meetingsNotHappenedCount = 0;

    @Builder.Default
    private Integer meetingsCompletedAsNotHappenedCount = 0;

    @Builder.Default
    @OneToMany(
            mappedBy = "teamCard",
            cascade = CascadeType.ALL,
            orphanRemoval = true,
            fetch = FetchType.EAGER)
    private Set<MeetingGrade> meetingGrades = new HashSet<>();

    public Integer getMeetingsCountPlan() {
        // Пассивная команда (отчисленная) — показываем полное количество встреч потока
        if (Boolean.TRUE.equals(passive)) {
            return streams.stream()
                    .findFirst()
                    .map(Stream::getMeetingsCount)
                    .orElse(0);
        }

        // Активная команда — динамический расчёт от trackStartDate
        return streams.stream()
                .findFirst()
                .map(stream -> calculateMeetingsPlan(stream, LocalDate.now()))
                .orElse(0);
    }

    static int calculateMeetingsPlan(Stream stream, LocalDate now) {
        var stages = stream.getTrackingStages();
        if (stages != null) {
            var schedule = stages.isEmpty()
                    ? List.of(new TrackingStage(stream.getStartDate(), stream.getEndDate()))
                    : stages;
            return calculateStagePlan(schedule, Objects.requireNonNullElse(stream.getMeetingsCount(), 0), now);
        }
        var start = stream.getTrackStartDate();

        if (start == null || now.isBefore(start)) {
            return 0;
        }

        var calculationEnd = stream.getEndDate() != null
                && stream.getEndDate().isBefore(now)
                ? stream.getEndDate()
                : now;

        // Считаем номер календарной недели от даты старта
        var firstMonday = start.with(DayOfWeek.MONDAY);
        var currentMonday = calculationEnd.with(DayOfWeek.MONDAY);
        var weeksBetween = ChronoUnit.WEEKS.between(firstMonday, currentMonday);
        var weekNumber = (int) weeksBetween + 1;

        var maxMeetings = Objects.requireNonNullElse(stream.getMeetingsCount(), Integer.MAX_VALUE);
        return Math.min(weekNumber, maxMeetings);
    }

    private static int calculateStagePlan(List<TrackingStage> stages, int meetings, LocalDate now) {
        int baseQuota = meetings / stages.size();
        int remainder = meetings % stages.size();
        int planned = 0;
        for (int index = 0; index < stages.size(); index++) {
            var stage = stages.get(index);
            if (now.isBefore(stage.startDate())) {
                break;
            }
            int quota = baseQuota + (index < remainder ? 1 : 0);
            long duration = ChronoUnit.DAYS.between(stage.startDate(), stage.endDate()) + 1;
            var through = now.isBefore(stage.endDate()) ? now : stage.endDate();
            long elapsed = ChronoUnit.DAYS.between(stage.startDate(), through) + 1;
            planned += (int) Math.ceilDiv(elapsed * quota, duration);
        }
        return planned;
    }

    public void addStream(Stream stream) {
        streams.clear();
        streams.add(stream);
    }

    public boolean isActive() {
        return streams.stream()
                .allMatch(Stream::isActive);
    }

    public void increaseMeetingCount() {
        if (meetingsCount == null) {
            meetingsCount = 0;
        }
        meetingsCount++;
    }

    public void increaseMeetingCompletedCount() {
        if (meetingsCompletedCount == null) {
            meetingsCompletedCount = 0;
        }
        meetingsCompletedCount++;
    }

    public void addMeetingGrade(MeetingGrade meetingGrade) {
        this.meetingGrades.add(meetingGrade);
        meetingGrade.setTeamCard(this);
    }

    public void addMeetingGrade(UUID meetingId) {
        var meetingGrade = new MeetingGrade();
        meetingGrade.setMeetingId(meetingId);
        meetingGrade.setGrade(null);
        this.addMeetingGrade(meetingGrade);
    }
}
