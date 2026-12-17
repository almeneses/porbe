package com.porbe.app.market;

import jakarta.validation.constraints.NotNull;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Programación semanal de la actualización de precios: consulta, edición y reclamo de cada ejecución. */
@Service
public class MarketDataScheduleService {

    private static final ZoneId DEFAULT_ZONE = ZoneId.of("America/Bogota");

    private final MarketDataScheduleRepository repository;
    private final Clock clock;

    public MarketDataScheduleService(MarketDataScheduleRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Transactional
    public MarketDataScheduleResponse current() {
        return toResponse(repository.findByScheduleKey(MarketDataSchedule.PORTFOLIO_CLOSES).orElseGet(this::newSchedule));
    }

    @Transactional
    public MarketDataScheduleResponse update(MarketDataScheduleRequest request, String username) {
        var schedule = repository.findByScheduleKey(MarketDataSchedule.PORTFOLIO_CLOSES).orElseGet(this::newSchedule);
        schedule.update(request.enabled(), request.dayOfWeek(), request.runTime(), username);
        return toResponse(repository.save(schedule));
    }

    /**
     * Marca la ejecución antes de consultar precios para impedir reclamos duplicados; la fila
     * se bloquea para que dos instancias no reclamen la misma ejecución.
     */
    @Transactional
    public Optional<Long> claimIfDue() {
        var schedule = repository.findByScheduleKeyForUpdate(MarketDataSchedule.PORTFOLIO_CLOSES)
                .orElseGet(this::newSchedule);
        var now = clock.instant();
        if (!schedule.isDue(now)) {
            return Optional.empty();
        }
        schedule.markRunning(OffsetDateTime.ofInstant(now, ZoneId.of(schedule.getTimezone())));
        return Optional.of(repository.save(schedule).getId());
    }

    @Transactional
    public void finish(Long scheduleId, String status, String message) {
        repository.findById(scheduleId).ifPresent(schedule -> schedule.markFinished(status, message));
    }

    private MarketDataSchedule newSchedule() {
        return repository.save(new MarketDataSchedule(DayOfWeek.SATURDAY, LocalTime.of(8, 0), DEFAULT_ZONE.getId(), "system"));
    }

    private MarketDataScheduleResponse toResponse(MarketDataSchedule schedule) {
        return new MarketDataScheduleResponse(
                schedule.isEnabled(),
                schedule.getDayOfWeek(),
                schedule.getRunTime(),
                schedule.getTimezone(),
                schedule.nextRun(clock.instant()),
                schedule.getLastRunAt(),
                schedule.getLastRunStatus(),
                schedule.getLastRunMessage(),
                schedule.getUpdatedBy(),
                schedule.getUpdatedAt());
    }

    /** Día y hora elegidos para la actualización automática semanal. */
    public record MarketDataScheduleRequest(
            boolean enabled,
            @NotNull(message = "Selecciona un día de la semana.") DayOfWeek dayOfWeek,
            @NotNull(message = "Selecciona una hora.") LocalTime runTime) {
    }

    /** Estado visible y próxima ejecución de la actualización programada. */
    public record MarketDataScheduleResponse(
            boolean enabled,
            DayOfWeek dayOfWeek,
            LocalTime runTime,
            String timezone,
            OffsetDateTime nextRunAt,
            OffsetDateTime lastRunAt,
            String lastRunStatus,
            String lastRunMessage,
            String updatedBy,
            OffsetDateTime updatedAt) {
    }
}
