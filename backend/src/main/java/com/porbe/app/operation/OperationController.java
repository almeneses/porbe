package com.porbe.app.operation;

import com.porbe.app.importer.ImportSourceType;
import com.porbe.app.operation.OperationAuditRepository.OperationAuditResponse;
import com.porbe.app.operation.OperationManagementService.OperationBatchResponse;
import com.porbe.app.operation.OperationManagementService.OperationFilter;
import com.porbe.app.operation.OperationManagementService.OperationsResponse;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.format.annotation.DateTimeFormat.ISO;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Expone el libro de operaciones: consulta, exportación, mantenimiento manual, lotes importados y bitácora. */
@RestController
public class OperationController {

    private static final MediaType XLSX_MEDIA_TYPE = MediaType.parseMediaType(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final OperationManagementService managementService;
    private final OperationExportService exportService;

    public OperationController(OperationManagementService managementService, OperationExportService exportService) {
        this.managementService = managementService;
        this.exportService = exportService;
    }

    @GetMapping("/api/operations")
    OperationsResponse list(
            @RequestParam(required = false) Long portfolioId,
            @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate to,
            @RequestParam(required = false) String ticker,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String sourceType,
            @RequestParam(required = false) Long importBatchId) {
        return managementService.list(portfolioId, filter(from, to, ticker, type, sourceType, importBatchId));
    }

    @PostMapping("/api/operations")
    @ResponseStatus(HttpStatus.CREATED)
    OperationResponse create(
            @RequestParam(required = false) Long portfolioId,
            @RequestBody OperationRequest request,
            Authentication authentication) {
        return managementService.create(portfolioId, request, authentication.getName());
    }

    @PutMapping("/api/operations/{id}")
    OperationResponse update(
            @PathVariable Long id,
            @RequestParam(required = false) Long portfolioId,
            @RequestBody OperationRequest request,
            Authentication authentication) {
        return managementService.update(portfolioId, id, request, authentication.getName());
    }

    @DeleteMapping("/api/operations/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(
            @PathVariable Long id,
            @RequestParam(required = false) Long portfolioId,
            Authentication authentication) {
        managementService.delete(portfolioId, id, authentication.getName());
    }

    @GetMapping("/api/operations/export")
    ResponseEntity<byte[]> export(
            @RequestParam(required = false) Long portfolioId,
            @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate to,
            @RequestParam(required = false) String ticker,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String sourceType,
            @RequestParam(required = false) Long importBatchId) {
        var content = exportService.export(managementService.filteredOperations(portfolioId,
                filter(from, to, ticker, type, sourceType, importBatchId)));
        return ResponseEntity.ok()
                .contentType(XLSX_MEDIA_TYPE)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=operaciones_portafolio.xlsx")
                .body(content);
    }

    /** Importaciones completas que pueden consultarse y revertirse. */
    @GetMapping("/api/operation-batches")
    List<OperationBatchResponse> batches(@RequestParam(required = false) Long portfolioId) {
        return managementService.importedBatches(portfolioId);
    }

    @DeleteMapping("/api/operation-batches/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void revertBatch(
            @PathVariable Long id,
            @RequestParam(required = false) Long portfolioId,
            Authentication authentication) {
        managementService.revertBatch(portfolioId, id, authentication.getName());
    }

    /** Actividad reciente de administración de operaciones. */
    @GetMapping("/api/operation-audit")
    List<OperationAuditResponse> audit(@RequestParam(required = false) Long portfolioId) {
        return managementService.auditTrail(portfolioId);
    }

    private OperationFilter filter(
            LocalDate from,
            LocalDate to,
            String ticker,
            String type,
            String sourceType,
            Long importBatchId) {
        var parsedType = type == null || type.isBlank()
                ? null
                : OperationType.fromSpreadsheet(type)
                        .orElseThrow(() -> new IllegalArgumentException("El tipo de operación no es válido."));
        ImportSourceType parsedSource = null;
        if (sourceType != null && !sourceType.isBlank()) {
            try {
                parsedSource = ImportSourceType.valueOf(sourceType.toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException exception) {
                throw new IllegalArgumentException("El origen de la operación no es válido.");
            }
        }
        return new OperationFilter(from, to, ticker, parsedType, parsedSource, importBatchId);
    }
}
