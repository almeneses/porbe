package com.porbe.app.report;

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
    public PortfolioReportScheduleResponse current() {
        return toResponse(schedule());
    }

    @Transactional
    public PortfolioReportScheduleResponse update(PortfolioReportScheduleRequest request, String username) {
        var timezone = validTimezone(request.timezone());
        var schedule = schedule();
        schedule.update(request.enabled(), request.dayOfWeek(), request.runTime(), timezone.getId(), username);
        return toResponse(repository.save(schedule));
    }

    @Transactional
    public PortfolioReportAiSettings aiSettings() {
        return toAiSettings(schedule());
    }

    @Transactional
    public PortfolioReportAiSettings updateAi(PortfolioReportAiSettingsRequest request, String username) {
        var schedule = schedule();
        schedule.updateAi(request.enabled(), request.model().trim(), request.effort(), username);
        return toAiSettings(repository.save(schedule));
    }

    /** Marca la ejecución antes de generar artefactos para impedir reclamos duplicados. */
    @Transactional
    public Optional<ZoneId> claimIfDue() {
        var schedule = scheduleForUpdate();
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
        return repository.findById(PortfolioReportSchedule.WEEKLY_REPORT)
                .orElseGet(this::newSchedule);
    }

    /** Bloquea la fila para que dos instancias no reclamen la misma ejecución. */
    private PortfolioReportSchedule scheduleForUpdate() {
        return repository.findByIdForUpdate(PortfolioReportSchedule.WEEKLY_REPORT)
                .orElseGet(this::newSchedule);
    }

    private PortfolioReportSchedule newSchedule() {
        return repository.save(new PortfolioReportSchedule(
                DayOfWeek.FRIDAY,
                LocalTime.of(17, 30),
                DEFAULT_ZONE.getId(),
                "system"));
    }

    private PortfolioReportScheduleResponse toResponse(PortfolioReportSchedule schedule) {
        return new PortfolioReportScheduleResponse(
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

    private PortfolioReportAiSettings toAiSettings(PortfolioReportSchedule schedule) {
        return new PortfolioReportAiSettings(
                schedule.isAiEnabled(),
                schedule.getAiModel(),
                schedule.getAiEffort());
    }

    private ZoneId validTimezone(String value) {
        try {
            return ZoneId.of(value.trim());
        } catch (DateTimeException exception) {
            throw new IllegalArgumentException("Selecciona una zona horaria válida.");
        }
    }
}
