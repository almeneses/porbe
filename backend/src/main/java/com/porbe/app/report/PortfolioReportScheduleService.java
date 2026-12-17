package com.porbe.app.report;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PortfolioReportScheduleService {

    private static final ZoneId DEFAULT_ZONE = ZoneId.of("America/Bogota");
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm");

    private final PortfolioReportScheduleRepository repository;
    private final PortfolioReportDeliveryProvider deliveryProvider;
    private final WhatsAppRecipientService recipientService;
    private final Clock clock;

    public PortfolioReportScheduleService(
            PortfolioReportScheduleRepository repository,
            PortfolioReportDeliveryProvider deliveryProvider,
            WhatsAppRecipientService recipientService,
            Clock clock) {
        this.repository = repository;
        this.deliveryProvider = deliveryProvider;
        this.recipientService = recipientService;
        this.clock = clock;
    }

    @Transactional
    public Response current() {
        return toResponse(schedule());
    }

    @Transactional
    public Response update(Request request, String username) {
        ZoneId timezone;
        try {
            timezone = ZoneId.of(request.timezone().trim());
        } catch (DateTimeException exception) {
            throw new IllegalArgumentException("Selecciona una zona horaria válida.");
        }
        var schedule = schedule();
        schedule.update(request.enabled(), request.dayOfWeek(), request.runTime(), timezone.getId(), username);
        return toResponse(repository.save(schedule));
    }

    @Transactional
    public PortfolioReportAiSettings aiSettings() {
        return schedule().aiSettings();
    }

    @Transactional
    public PortfolioReportAiSettings updateAi(PortfolioReportAiSettings request, String username) {
        var schedule = schedule();
        schedule.updateAi(request.enabled(), request.model().trim(), request.effort(), username);
        return repository.save(schedule).aiSettings();
    }

    /** Marca la ejecución antes de generar artefactos para impedir reclamos duplicados. */
    @Transactional
    public Optional<ZoneId> claimIfDue() {
        // Bloquea la fila para que dos instancias no reclamen la misma ejecución.
        var schedule = repository.findByIdForUpdate(PortfolioReportSchedule.WEEKLY_REPORT).orElseGet(this::newSchedule);
        var now = clock.instant();
        if (!schedule.isDue(now)) {
            return Optional.empty();
        }
        var zone = ZoneId.of(schedule.getTimezone());
        schedule.markRunning(OffsetDateTime.ofInstant(now, zone));
        repository.save(schedule);
        return Optional.of(zone);
    }

    @Transactional
    public void finish(String status, String message) {
        repository.findById(PortfolioReportSchedule.WEEKLY_REPORT)
                .ifPresent(schedule -> schedule.markFinished(status, message));
    }

    private PortfolioReportSchedule schedule() {
        return repository.findById(PortfolioReportSchedule.WEEKLY_REPORT).orElseGet(this::newSchedule);
    }

    private PortfolioReportSchedule newSchedule() {
        return repository.save(new PortfolioReportSchedule(DayOfWeek.FRIDAY, LocalTime.of(17, 30), DEFAULT_ZONE.getId(), "system"));
    }

    private Response toResponse(PortfolioReportSchedule schedule) {
        return new Response(
                schedule.isEnabled(),
                schedule.getDayOfWeek(),
                schedule.getRunTime().format(TIME_FORMAT),
                schedule.getTimezone(),
                schedule.nextRun(clock.instant()),
                schedule.getLastRunAt(),
                schedule.getLastRunStatus(),
                schedule.getLastRunMessage(),
                schedule.getUpdatedBy(),
                schedule.getUpdatedAt(),
                deliveryProvider.configured() && recipientService.hasActive(),
                deliveryProvider.channel());
    }

    /** Día, hora y zona horaria elegidos para el informe automático. */
    public record Request(
            boolean enabled,
            @NotNull(message = "Selecciona un día de la semana.") DayOfWeek dayOfWeek,
            @NotNull(message = "Selecciona una hora.") LocalTime runTime,
            @NotBlank(message = "Indica una zona horaria.")
            @Size(max = 80, message = "La zona horaria es demasiado larga.") String timezone) {
    }

    /** Programación visible del informe semanal y estado del canal de entrega. */
    public record Response(
            boolean enabled,
            DayOfWeek dayOfWeek,
            String runTime,
            String timezone,
            OffsetDateTime nextRunAt,
            OffsetDateTime lastRunAt,
            String lastRunStatus,
            String lastRunMessage,
            String updatedBy,
            OffsetDateTime updatedAt,
            boolean deliveryConfigured,
            String deliveryChannel) {
    }
}
