package com.porbe.app.report;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.security.Principal;
import java.time.LocalDate;
import java.util.List;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Expone generación, historial, programación y descarga de informes. */
@RestController
@RequestMapping("/api/reports")
public class PortfolioReportController {

    private final PortfolioReportService reportService;
    private final PortfolioReportScheduleService scheduleService;
    private final PortfolioReportAiNoteService aiNoteService;
    private final WhatsAppRecipientService recipientService;
    private final PortfolioReportAiGuidanceService guidanceService;
    private final PortfolioReportDeliveryProvider deliveryProvider;

    public PortfolioReportController(
            PortfolioReportService reportService,
            PortfolioReportScheduleService scheduleService,
            PortfolioReportAiNoteService aiNoteService,
            WhatsAppRecipientService recipientService,
            PortfolioReportAiGuidanceService guidanceService,
            PortfolioReportDeliveryProvider deliveryProvider) {
        this.reportService = reportService;
        this.scheduleService = scheduleService;
        this.aiNoteService = aiNoteService;
        this.recipientService = recipientService;
        this.guidanceService = guidanceService;
        this.deliveryProvider = deliveryProvider;
    }

    @GetMapping
    List<PortfolioReportListItem> list(@RequestParam(required = false) Long portfolioId) {
        return reportService.list(portfolioId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    PortfolioReportListItem generate(@Valid @RequestBody GenerateRequest request, Principal principal) {
        return reportService.generate(request.portfolioId(), request.from(), request.to(), "MANUAL", principal.getName());
    }

    @GetMapping("/schedule")
    PortfolioReportScheduleService.Response schedule() {
        return scheduleService.current();
    }

    @PutMapping("/schedule")
    PortfolioReportScheduleService.Response updateSchedule(
            @Valid @RequestBody PortfolioReportScheduleService.Request request, Principal principal) {
        return scheduleService.update(request, principal.getName());
    }

    @GetMapping("/whatsapp/status")
    WhatsAppConnectionStatus whatsAppStatus() {
        return deliveryProvider.connectionStatus();
    }

    @GetMapping("/whatsapp/recipients")
    List<WhatsAppRecipientService.Response> whatsAppRecipients() {
        return recipientService.list();
    }

    @DeleteMapping("/whatsapp/session")
    WhatsAppConnectionStatus resetWhatsAppSession() {
        return deliveryProvider.resetSession();
    }

    @PostMapping("/whatsapp/recipients")
    @ResponseStatus(HttpStatus.CREATED)
    WhatsAppRecipientService.Response createWhatsAppRecipient(
            @Valid @RequestBody WhatsAppRecipientService.Request request, Principal principal) {
        return recipientService.create(request, principal.getName());
    }

    @PutMapping("/whatsapp/recipients/{id}")
    WhatsAppRecipientService.Response updateWhatsAppRecipient(
            @PathVariable Long id, @Valid @RequestBody WhatsAppRecipientService.Request request, Principal principal) {
        return recipientService.update(id, request, principal.getName());
    }

    @DeleteMapping("/whatsapp/recipients/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteWhatsAppRecipient(@PathVariable Long id) {
        recipientService.delete(id);
    }

    @PostMapping("/whatsapp/recipients/{id}/test")
    PortfolioReportListItem testWhatsAppRecipient(@PathVariable Long id) {
        return reportService.testDelivery(id);
    }

    @PostMapping("/{id}/whatsapp")
    PortfolioReportListItem sendByWhatsApp(@PathVariable Long id, @Valid @RequestBody WhatsAppDeliveryRequest request) {
        return reportService.deliver(id, request.recipientId());
    }

    @GetMapping("/{id}/image")
    ResponseEntity<byte[]> image(@PathVariable Long id, @RequestParam(defaultValue = "false") boolean download) {
        return file(reportService.image(id), download);
    }

    @GetMapping("/{id}/pdf")
    ResponseEntity<byte[]> pdf(@PathVariable Long id) {
        return file(reportService.pdf(id), true);
    }

    @GetMapping("/ai-info")
    PortfolioReportAiSettingsResponse aiInfo(@RequestParam(defaultValue = "false") boolean refresh) {
        return aiNoteService.info(scheduleService.aiSettings(), refresh);
    }

    @PutMapping("/ai-info")
    PortfolioReportAiSettingsResponse updateAi(@Valid @RequestBody PortfolioReportAiSettings request, Principal principal) {
        return aiNoteService.info(scheduleService.updateAi(request, principal.getName()));
    }

    @GetMapping("/ai-guidance")
    PortfolioReportAiGuidanceService.Response aiGuidance(@RequestParam Long portfolioId) {
        return guidanceService.current(portfolioId);
    }

    @PutMapping("/ai-guidance")
    PortfolioReportAiGuidanceService.Response saveAiGuidance(
            @RequestParam Long portfolioId, @Valid @RequestBody PortfolioReportAiGuidanceService.Request request) {
        return guidanceService.save(portfolioId, request.text());
    }

    @DeleteMapping("/ai-guidance")
    PortfolioReportAiGuidanceService.Response cancelAiGuidance(@RequestParam Long portfolioId) {
        return guidanceService.cancel(portfolioId);
    }

    private ResponseEntity<byte[]> file(PortfolioReportService.File file, boolean download) {
        var disposition = ContentDisposition.builder(download ? "attachment" : "inline").filename(file.filename()).build();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .contentLength(file.content().length)
                .body(file.content());
    }

    /** Periodo solicitado por el usuario para un nuevo informe. */
    record GenerateRequest(
            Long portfolioId,
            @NotNull(message = "Selecciona una fecha inicial.") LocalDate from,
            @NotNull(message = "Selecciona una fecha final.") LocalDate to) {
    }

    /** Destinatario guardado elegido para el envío manual. */
    record WhatsAppDeliveryRequest(@NotNull(message = "Selecciona un destinatario de WhatsApp.") Long recipientId) {
    }
}
