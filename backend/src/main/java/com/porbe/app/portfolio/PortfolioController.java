package com.porbe.app.portfolio;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.format.annotation.DateTimeFormat.ISO;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Expone los portafolios (creación, consulta, nombre) y su valoración actual e histórica. */
@RestController
public class PortfolioController {

    private final PortfolioService portfolioService;
    private final PortfolioHistoryService historyService;

    public PortfolioController(PortfolioService portfolioService, PortfolioHistoryService historyService) {
        this.portfolioService = portfolioService;
        this.historyService = historyService;
    }

    @GetMapping("/api/portfolios")
    List<PortfolioResponse> list() {
        return portfolioService.list();
    }

    @PostMapping("/api/portfolios")
    @ResponseStatus(HttpStatus.CREATED)
    PortfolioResponse create(@Valid @RequestBody PortfolioRequest request) {
        return portfolioService.create(request.name());
    }

    @PutMapping("/api/portfolios/{id}")
    PortfolioResponse rename(@PathVariable Long id, @Valid @RequestBody PortfolioRequest request) {
        return portfolioService.rename(id, request.name());
    }

    @PutMapping("/api/portfolios/{id}/scheduled-report")
    PortfolioResponse updateScheduledReport(@PathVariable Long id, @RequestParam boolean enabled) {
        return portfolioService.updateScheduledReport(id, enabled);
    }

    @GetMapping("/api/portfolio/summary")
    PortfolioSummaryResponse summary(@RequestParam(required = false) Long portfolioId) {
        return historyService.currentSummary(portfolioId);
    }

    @GetMapping("/api/portfolio/history/weekly")
    PortfolioHistoryResponse weeklyHistory(
            @RequestParam(required = false) Long portfolioId,
            @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate to) {
        return historyService.weeklyHistory(portfolioId, from, to);
    }

    /** Nombre editable enviado al crear o renombrar un portafolio. */
    record PortfolioRequest(
            @NotBlank(message = "Escribe un nombre para el portafolio.")
            @Size(max = 120, message = "El nombre del portafolio no puede superar 120 caracteres.")
            String name) {
    }
}
