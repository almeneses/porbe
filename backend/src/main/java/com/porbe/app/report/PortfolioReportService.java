package com.porbe.app.report;

import static com.porbe.app.report.PortfolioReport.DELIVERY_FAILED;
import static com.porbe.app.report.PortfolioReport.DELIVERY_NOT_CONFIGURED;
import static com.porbe.app.report.PortfolioReport.DELIVERY_PENDING;
import static com.porbe.app.report.PortfolioReport.DELIVERY_SENT;

import com.porbe.app.operation.OperationType;
import com.porbe.app.operation.PortfolioOperation;
import com.porbe.app.operation.PortfolioOperationRepository;
import com.porbe.app.portfolio.Portfolio;
import com.porbe.app.portfolio.PortfolioHistoryService;
import com.porbe.app.portfolio.PortfolioService;
import com.porbe.app.portfolio.PortfolioWeeklySnapshot;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/** Coordina cálculo, renderizado, persistencia, descarga y entrega de informes. */
@Service
public class PortfolioReportService {

    private static final Logger LOGGER = LoggerFactory.getLogger(PortfolioReportService.class);
    private static final String SENDING = "Enviando el informe por WhatsApp Web…";

    private final PortfolioReportCalculator calculator;
    private final PortfolioReportAiNoteService aiNoteService;
    private final PortfolioReportScheduleService scheduleService;
    private final PortfolioReportArtifactRenderer renderer;
    private final PortfolioReportRepository repository;
    private final PortfolioReportDeliveryProvider deliveryProvider;
    private final WhatsAppRecipientService recipientService;
    private final PortfolioService portfolioService;
    private final PortfolioOperationRepository operationRepository;
    private final PortfolioReportAiGuidanceService guidanceService;
    private final PortfolioHistoryService historyService;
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
            PortfolioService portfolioService,
            PortfolioOperationRepository operationRepository,
            PortfolioReportAiGuidanceService guidanceService,
            PortfolioHistoryService historyService,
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
                            .weeks().stream().findFirst().map(PortfolioWeeklySnapshot::positions)
                            .orElse(List.of()), lastPurchases(portfolio, data.valuationDate()));
            var artifacts = renderer.render(data, note);
            return guidanceService.ready(report, artifacts, claim, note != null).toListItem();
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

    private List<PortfolioOperation> lastPurchases(Portfolio portfolio, LocalDate cutoff) {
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
                        portfolio, from, to, "SCHEDULED", PortfolioReport.READY)
                .map(PortfolioReport::toListItem)
                .orElseGet(() -> generate(portfolio.getId(), from, to, "SCHEDULED", "system"));
    }

    /** Registra el intento antes de llamar al servicio externo y conserva el resultado por destinatario. */
    public PortfolioReportListItem deliver(Long reportId, Long recipientId) {
        var recipient = recipientService.active(recipientId);
        var report = readyReport(reportId);
        var now = now();
        var delivery = claim(report, recipient, now);
        if (delivery == null) {
            return report.toListItem();
        }
        report.markDelivery(DELIVERY_PENDING, SENDING);
        repository.save(report);
        var failure = send(report, recipient, delivery, now);
        if (failure != null) {
            report.markDelivery(DELIVERY_FAILED, failure.getMessage());
            repository.save(report);
            throw failure;
        }
        report.markDelivery(delivery.isSent() ? DELIVERY_SENT : DELIVERY_FAILED, delivery.getMessage());
        return repository.save(report).toListItem();
    }

    /** Entrega solo a quien falta y conserva el resumen del informe para la interfaz. */
    public PortfolioReportListItem deliverToActiveRecipients(Long reportId) {
        var report = readyReport(reportId);
        var recipients = recipientService.active();
        if (recipients.isEmpty() || !deliveryProvider.configured()) {
            report.markDelivery(DELIVERY_NOT_CONFIGURED, recipients.isEmpty()
                    ? "No hay destinatarios de WhatsApp activos."
                    : "El servicio de WhatsApp Web está desactivado.");
            return repository.save(report).toListItem();
        }

        var now = now();
        report.markDelivery(DELIVERY_PENDING, SENDING);
        repository.save(report);
        for (var recipient : recipients) {
            var delivery = claim(report, recipient, now);
            var failure = delivery == null ? null : send(report, recipient, delivery, now);
            if (failure != null) {
                LOGGER.warn("No fue posible entregar el informe {} al destinatario {}.", reportId, recipient.getId(), failure);
            }
        }

        var deliveries = deliveryRepository.findByReportId(reportId).stream().collect(Collectors.toMap(
                PortfolioReportDelivery::getPhoneNumber, Function.identity(), (first, second) -> second));
        var current = recipients.stream().map(recipient -> deliveries.get(recipient.getPhoneNumber())).toList();
        var sent = current.stream().filter(delivery -> delivery != null && delivery.isSent()).count();
        var summary = sent + " de " + recipients.size() + " destinatario(s)";
        if (sent == recipients.size()) {
            report.markDelivery(DELIVERY_SENT, "Informe enviado a " + summary + ".");
        } else if (current.stream().anyMatch(delivery -> delivery != null && delivery.isInFlight(now))) {
            report.markDelivery(DELIVERY_PENDING, "Envío en curso: " + summary + " confirmados.");
        } else {
            report.markDelivery(DELIVERY_FAILED, "Informe enviado a " + summary + ".");
        }
        return repository.save(report).toListItem();
    }

    /** Envía y guarda el resultado en la entrega; devuelve el error del proveedor en vez de lanzarlo. */
    private RuntimeException send(PortfolioReport report, WhatsAppRecipient recipient,
            PortfolioReportDelivery delivery, OffsetDateTime now) {
        RuntimeException failure = null;
        try {
            var result = deliveryProvider.deliver(report, recipient.getPhoneNumber());
            if (DELIVERY_SENT.equals(result.status())) {
                delivery.markSent(result.message(), now);
            } else {
                delivery.markFailed(result.message(), now);
            }
        } catch (RuntimeException exception) {
            delivery.markFailed(exception.getMessage(), now);
            failure = exception;
        }
        deliveryRepository.save(delivery);
        return failure;
    }

    /**
     * Reclama el destinatario antes de enviar. Un SENT no se repite y un PENDING
     * vigente pertenece a otra petición; uno vencido se puede reintentar.
     */
    private PortfolioReportDelivery claim(PortfolioReport report, WhatsAppRecipient recipient, OffsetDateTime now) {
        var phone = recipient.getPhoneNumber();
        var existing = deliveryRepository.findByReportIdAndPhoneNumber(report.getId(), phone).orElse(null);
        if (existing == null) {
            try {
                return deliveryRepository.saveAndFlush(new PortfolioReportDelivery(report, recipient, now));
            } catch (DataIntegrityViolationException exception) {
                // Otra petición creó la fila al mismo tiempo: decide la fila ganadora.
                existing = deliveryRepository.findByReportIdAndPhoneNumber(report.getId(), phone)
                        .orElseThrow(() -> exception);
            }
        }
        if (existing.isSent() || existing.isInFlight(now)) {
            return null;
        }
        existing.markPending(now);
        return deliveryRepository.saveAndFlush(existing);
    }

    private OffsetDateTime now() {
        return OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    public PortfolioReportListItem testDelivery(Long recipientId) {
        var report = repository.findFirstByStatusOrderByCreatedAtDesc(PortfolioReport.READY)
                .orElseThrow(() -> new IllegalArgumentException("Genera al menos un informe antes de probar el envío."));
        return deliver(report.getId(), recipientId);
    }

    public List<PortfolioReportListItem> list(Long portfolioId) {
        return repository.listRecent(portfolioService.getPortfolio(portfolioId));
    }

    public File image(Long id) {
        var report = report(id);
        return file(report, report.getImageData(), "image/png", "png", "El informe todavía no tiene una imagen disponible.");
    }

    public File pdf(Long id) {
        var report = report(id);
        return file(report, report.getPdfData(), "application/pdf", "pdf", "El informe todavía no tiene un PDF disponible.");
    }

    private File file(PortfolioReport report, byte[] content, String contentType, String extension, String missing) {
        if (content == null) {
            throw new PortfolioReportNotFoundException(missing);
        }
        return new File(content, contentType, report.filename(extension));
    }

    private PortfolioReport report(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new PortfolioReportNotFoundException("El informe solicitado no existe."));
    }

    private PortfolioReport readyReport(Long id) {
        var report = report(id);
        if (!PortfolioReport.READY.equals(report.getStatus())) {
            throw new IllegalArgumentException("El informe debe estar listo antes de enviarlo.");
        }
        return report;
    }

    /** Contenido descargable junto con su tipo y nombre sugerido. */
    public record File(byte[] content, String contentType, String filename) {
    }
}
