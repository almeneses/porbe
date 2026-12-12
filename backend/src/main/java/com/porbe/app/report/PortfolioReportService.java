package com.porbe.app.report;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Locale;
import com.porbe.app.operation.OperationType;
import com.porbe.app.operation.PortfolioOperation;
import com.porbe.app.operation.PortfolioOperationRepository;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/** Coordina cálculo, renderizado, persistencia, descarga y entrega de informes. */
@Service
public class PortfolioReportService {

    private static final org.slf4j.Logger LOGGER = LoggerFactory.getLogger(PortfolioReportService.class);
    private static final Duration DELIVERY_LEASE = Duration.ofMinutes(5);

    private final PortfolioReportCalculator calculator;
    private final PortfolioReportAiNoteService aiNoteService;
    private final PortfolioReportScheduleService scheduleService;
    private final PortfolioReportArtifactRenderer renderer;
    private final PortfolioReportRepository repository;
    private final PortfolioReportDeliveryProvider deliveryProvider;
    private final WhatsAppRecipientService recipientService;
    private final com.porbe.app.portfolio.PortfolioService portfolioService;
    private final PortfolioOperationRepository operationRepository;
    private final PortfolioReportAiGuidanceService guidanceService;
    private final com.porbe.app.portfolio.PortfolioHistoryService historyService;
    private final PortfolioReportDeliveryRepository deliveryRepository;
    private final Clock clock;

    public PortfolioReportService(
            PortfolioReportCalculator calculator,
            PortfolioReportAiNoteService aiNoteService,
            PortfolioReportScheduleService scheduleService,
            PortfolioReportArtifactRenderer renderer,
            PortfolioReportRepository repository,
            PortfolioReportDeliveryProvider deliveryProvider,
            WhatsAppRecipientService recipientService,
            com.porbe.app.portfolio.PortfolioService portfolioService,
            PortfolioOperationRepository operationRepository,
            PortfolioReportAiGuidanceService guidanceService,
            com.porbe.app.portfolio.PortfolioHistoryService historyService,
            PortfolioReportDeliveryRepository deliveryRepository,
            Clock clock) {
        this.calculator = calculator;
        this.aiNoteService = aiNoteService;
        this.scheduleService = scheduleService;
        this.renderer = renderer;
        this.repository = repository;
        this.deliveryProvider = deliveryProvider;
        this.recipientService = recipientService;
        this.portfolioService = portfolioService;
        this.operationRepository = operationRepository;
        this.guidanceService = guidanceService;
        this.historyService = historyService;
        this.deliveryRepository = deliveryRepository;
        this.clock = clock;
    }

    public PortfolioReportListItem generate(
            Long portfolioId,
            LocalDate from,
            LocalDate to,
            String triggerType,
            String generatedBy) {
        var portfolio = portfolioService.getPortfolio(portfolioId);
        var data = calculator.calculate(portfolio.getId(), from, to);
        var report = repository.save(new PortfolioReport(portfolio, data, triggerType, generatedBy));
        PortfolioReportAiGuidanceService.Claim claim = null;
        try {
            var settings = scheduleService.aiSettings();
            if (settings.enabled()) claim = guidanceService.claim(portfolio.getId(), report.getId());
            var note = claim == null ? aiNoteService.create(data, settings)
                    : aiNoteService.create(data, settings, claim.text(), historyService
                            .weeklyHistory(portfolio.getId(), data.valuationDate(), data.valuationDate())
                            .weeks().stream().findFirst().map(com.porbe.app.portfolio.PortfolioWeeklySnapshot::positions)
                            .orElse(List.of()), lastPurchases(portfolio, data.valuationDate()));
            var artifacts = renderer.render(data, note);
            return toListItem(guidanceService.ready(report, artifacts, claim, note != null));
        } catch (RuntimeException exception) {
            if (report.isGenerating()) {
                report.markFailed(exception.getMessage());
                repository.save(report);
            }
            throw exception;
        } finally {
            guidanceService.release(portfolio.getId(), claim);
        }
    }

    private List<PortfolioOperation> lastPurchases(com.porbe.app.portfolio.Portfolio portfolio, LocalDate cutoff) {
        var purchases = new LinkedHashMap<String, PortfolioOperation>();
        for (var operation : operationRepository.findAllByPortfolioOrderByDateAscIdAsc(portfolio)) {
            if (operation.getType() == OperationType.COMPRA && !operation.getDate().isAfter(cutoff)) {
                purchases.put(operation.getTicker().toUpperCase(Locale.ROOT), operation);
            }
        }
        return List.copyOf(purchases.values());
    }

    public PortfolioReportListItem generateScheduledIfMissing(Long portfolioId, LocalDate from, LocalDate to) {
        var portfolio = portfolioService.getPortfolio(portfolioId);
        return repository.findFirstByPortfolioAndFromAndToAndTriggerTypeAndStatusOrderByCreatedAtDesc(
                        portfolio, from, to, "SCHEDULED", "READY")
                .map(this::toListItem)
                .orElseGet(() -> generate(portfolio.getId(), from, to, "SCHEDULED", "system"));
    }

    public PortfolioReportListItem deliver(Long reportId, Long recipientId) {
        return deliverTo(reportId, recipientService.active(recipientId));
    }

    /** Registra el intento antes de llamar al servicio externo y conserva el resultado por destinatario. */
    private PortfolioReportListItem deliverTo(Long reportId, WhatsAppRecipient recipient) {
        var report = readyReport(reportId);
        var now = now();
        var delivery = claim(report, recipient, now);
        if (delivery == null) {
            return toListItem(report);
        }
        report.markDelivery(
                PortfolioReport.DELIVERY_PENDING,
                "Enviando el informe por WhatsApp Web…");
        repository.save(report);
        try {
            var result = deliveryProvider.deliver(report, recipient.getPhoneNumber());
            if (PortfolioReport.DELIVERY_SENT.equals(result.status())) {
                delivery.markSent(result.message(), now);
            } else {
                delivery.markFailed(result.message(), now);
            }
            deliveryRepository.save(delivery);
        } catch (RuntimeException exception) {
            delivery.markFailed(exception.getMessage(), now);
            deliveryRepository.save(delivery);
            report.markDelivery(PortfolioReport.DELIVERY_FAILED, exception.getMessage());
            repository.save(report);
            throw exception;
        }
        report.markDelivery(
                delivery.isSent() ? PortfolioReport.DELIVERY_SENT : PortfolioReport.DELIVERY_FAILED,
                delivery.getMessage());
        return toListItem(repository.save(report));
    }

    /** Entrega solo a quien falta y conserva el resumen del informe para la interfaz. */
    public PortfolioReportListItem deliverToActiveRecipients(Long reportId) {
        var report = readyReport(reportId);
        var recipients = recipientService.active();
        if (recipients.isEmpty() || !deliveryProvider.configured()) {
            var message = recipients.isEmpty()
                    ? "No hay destinatarios de WhatsApp activos."
                    : "El servicio de WhatsApp Web está desactivado.";
            report.markDelivery(PortfolioReport.DELIVERY_NOT_CONFIGURED, message);
            return toListItem(repository.save(report));
        }

        var now = now();
        report.markDelivery(
                PortfolioReport.DELIVERY_PENDING,
                "Enviando el informe por WhatsApp Web…");
        repository.save(report);
        for (var recipient : recipients) {
            var delivery = claim(report, recipient, now);
            if (delivery == null) {
                continue;
            }
            try {
                var result = deliveryProvider.deliver(report, recipient.getPhoneNumber());
                if (PortfolioReport.DELIVERY_SENT.equals(result.status())) {
                    delivery.markSent(result.message(), now);
                } else {
                    delivery.markFailed(result.message(), now);
                }
            } catch (RuntimeException exception) {
                delivery.markFailed(exception.getMessage(), now);
                LOGGER.warn("No fue posible entregar el informe {} al destinatario {}.",
                        reportId, recipient.getId(), exception);
            }
            deliveryRepository.save(delivery);
        }

        var deliveries = deliveryRepository.findByReportId(reportId).stream()
                .collect(java.util.stream.Collectors.toMap(
                        PortfolioReportDelivery::getPhoneNumber, delivery -> delivery, (first, second) -> second));
        var sent = recipients.stream()
                .map(recipient -> deliveries.get(recipient.getPhoneNumber()))
                .filter(delivery -> delivery != null && delivery.isSent())
                .count();
        var stillPending = recipients.stream()
                .map(recipient -> deliveries.get(recipient.getPhoneNumber()))
                .anyMatch(delivery -> delivery != null && delivery.isPending()
                        && !delivery.isStale(now, DELIVERY_LEASE));

        if (sent == recipients.size()) {
            report.markDelivery(
                    PortfolioReport.DELIVERY_SENT,
                    "Informe enviado a " + sent + " de " + recipients.size() + " destinatario(s).");
        } else if (stillPending) {
            report.markDelivery(
                    PortfolioReport.DELIVERY_PENDING,
                    "Envío en curso: " + sent + " de " + recipients.size() + " destinatario(s) confirmados.");
        } else {
            report.markDelivery(
                    PortfolioReport.DELIVERY_FAILED,
                    "Informe enviado a " + sent + " de " + recipients.size() + " destinatario(s).");
        }
        return toListItem(repository.save(report));
    }

    /**
     * Reclama el destinatario antes de enviar. Un SENT no se repite y un PENDING
     * vigente pertenece a otra petición; uno vencido se puede reintentar.
     */
    private PortfolioReportDelivery claim(PortfolioReport report, WhatsAppRecipient recipient, OffsetDateTime now) {
        var phone = recipient.getPhoneNumber();
        var existing = deliveryRepository.findByReportIdAndPhoneNumber(report.getId(), phone).orElse(null);
        if (existing != null && (existing.isSent()
                || (existing.isPending() && !existing.isStale(now, DELIVERY_LEASE)))) {
            return null;
        }
        if (existing == null) {
            try {
                return deliveryRepository.saveAndFlush(new PortfolioReportDelivery(report, recipient, now));
            } catch (DataIntegrityViolationException exception) {
                existing = deliveryRepository.findByReportIdAndPhoneNumber(report.getId(), phone).orElse(null);
                if (existing == null) {
                    throw exception;
                }
                if (existing.isSent() || (existing.isPending() && !existing.isStale(now, DELIVERY_LEASE))) {
                    return null;
                }
            }
        }
        existing.markPending(now);
        return deliveryRepository.saveAndFlush(existing);
    }

    private OffsetDateTime now() {
        return OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    public PortfolioReportListItem testDelivery(Long recipientId) {
        var report = repository.findFirstByStatusOrderByCreatedAtDesc("READY")
                .orElseThrow(() -> new IllegalArgumentException("Genera al menos un informe antes de probar el envío."));
        return deliver(report.getId(), recipientId);
    }

    public List<PortfolioReportListItem> list(Long portfolioId) {
        return repository.listRecent(portfolioService.getPortfolio(portfolioId));
    }

    public PortfolioReportFile image(Long id) {
        var report = report(id);
        if (report.getImageData() == null) {
            throw new PortfolioReportNotFoundException("El informe todavía no tiene una imagen disponible.");
        }
        return new PortfolioReportFile(
                report.getImageData(),
                "image/png",
                filename(report, "png"));
    }

    public PortfolioReportFile pdf(Long id) {
        var report = report(id);
        if (report.getPdfData() == null) {
            throw new PortfolioReportNotFoundException("El informe todavía no tiene un PDF disponible.");
        }
        return new PortfolioReportFile(
                report.getPdfData(),
                "application/pdf",
                filename(report, "pdf"));
    }

    public WhatsAppConnectionStatus whatsAppStatus() {
        return deliveryProvider.connectionStatus();
    }

    public WhatsAppConnectionStatus resetWhatsAppSession() {
        return deliveryProvider.resetSession();
    }

    private PortfolioReport report(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new PortfolioReportNotFoundException("El informe solicitado no existe."));
    }

    private PortfolioReport readyReport(Long id) {
        var report = report(id);
        if (!"READY".equals(report.getStatus())) {
            throw new IllegalArgumentException("El informe debe estar listo antes de enviarlo.");
        }
        return report;
    }

    private String filename(PortfolioReport report, String extension) {
        return "informe_portafolio_" + report.getFrom() + "_" + report.getTo() + "." + extension;
    }

    private PortfolioReportListItem toListItem(PortfolioReport report) {
        return new PortfolioReportListItem(
                report.getId(),
                report.getPortfolio().getId(),
                report.getPortfolioName(),
                report.getFrom(),
                report.getTo(),
                report.getValuationDate(),
                report.getBaseCurrency(),
                report.getTriggerType(),
                report.getStatus(),
                report.getGeneratedBy(),
                report.isValuationComplete(),
                report.getProvisionalPrices(),
                report.getImageSize(),
                report.getPdfSize(),
                report.getDeliveryStatus(),
                report.getDeliveryMessage(),
                report.getErrorMessage(),
                report.getGeneratedAt(),
                report.getCreatedAt());
    }
}
