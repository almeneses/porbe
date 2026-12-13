package com.porbe.app.operation;

import com.porbe.app.auth.ApiException;
import com.porbe.app.importer.ImportBatch;
import com.porbe.app.importer.ImportBatchRepository;
import com.porbe.app.importer.ImportSourceType;
import com.porbe.app.operation.OperationAuditRepository.OperationAuditResponse;
import com.porbe.app.operation.OperationRules.FieldError;
import com.porbe.app.portfolio.Portfolio;
import com.porbe.app.portfolio.PortfolioService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

/** Administra el libro manual, los lotes importados y su trazabilidad. */
@Service
public class OperationManagementService {

    private static final int MAX_RESPONSE_ROWS = 1000;

    private final PortfolioService portfolioService;
    private final PortfolioOperationRepository operationRepository;
    private final ImportBatchRepository importBatchRepository;
    private final OperationAuditRepository auditRepository;
    private final OperationRules operationRules;
    private final ObjectMapper objectMapper;

    public OperationManagementService(
            PortfolioService portfolioService,
            PortfolioOperationRepository operationRepository,
            ImportBatchRepository importBatchRepository,
            OperationAuditRepository auditRepository,
            OperationRules operationRules,
            ObjectMapper objectMapper) {
        this.portfolioService = portfolioService;
        this.operationRepository = operationRepository;
        this.importBatchRepository = importBatchRepository;
        this.auditRepository = auditRepository;
        this.operationRules = operationRules;
        this.objectMapper = objectMapper;
    }

    /** Lista del movimiento más reciente al más antiguo; la consistencia se calcula sobre todo el libro. */
    @Transactional
    public OperationsResponse list(Long portfolioId, OperationFilter filter) {
        validateRange(filter);
        var allOperations = operationRepository.findAllByPortfolioOrderByDateAscIdAsc(
                portfolioService.getPortfolio(portfolioId));
        var consistency = consistencyByOperation(allOperations);
        var filtered = allOperations.stream().filter(operation -> matches(operation, filter)).toList().reversed();
        var responses = filtered.stream()
                .limit(MAX_RESPONSE_ROWS)
                .map(operation -> toResponse(operation, consistency.get(operation.getId())))
                .toList();
        return new OperationsResponse(filtered.size(), responses.size(), responses);
    }

    @Transactional
    public OperationResponse create(Long portfolioId, OperationRequest request, String username) {
        var data = validated(request);
        var portfolio = portfolioService.getPortfolio(portfolioId);
        var batch = importBatchRepository.save(new ImportBatch(
                portfolio, "Operación manual", "manual-" + UUID.randomUUID(), 1, username, ImportSourceType.MANUAL));
        var operation = operationRepository.saveAndFlush(PortfolioOperation.from(portfolio, batch, data));
        audit(operation, OperationAuditAction.CREATED, username, "Creó manualmente " + operationLabel(operation) + ".",
                null, json(OperationSnapshot.from(operation)));
        return toResponseWithConsistency(operation);
    }

    @Transactional
    public OperationResponse update(Long portfolioId, Long id, OperationRequest request, String username) {
        var operation = findOperation(id, portfolioService.getPortfolio(portfolioId));
        var previous = json(OperationSnapshot.from(operation));
        operation.update(validated(request), username);
        operationRepository.saveAndFlush(operation);
        audit(operation, OperationAuditAction.UPDATED, username, "Modificó " + operationLabel(operation) + ".",
                previous, json(OperationSnapshot.from(operation)));
        return toResponseWithConsistency(operation);
    }

    @Transactional
    public void delete(Long portfolioId, Long id, String username) {
        var operation = findOperation(id, portfolioService.getPortfolio(portfolioId));
        var batch = operation.getImportBatch();
        audit(operation, OperationAuditAction.DELETED, username, "Eliminó " + operationLabel(operation) + ".",
                json(OperationSnapshot.from(operation)), null);
        operationRepository.delete(operation);
        operationRepository.flush();
        if (batch.getSourceType() == ImportSourceType.MANUAL && operationRepository.countByImportBatch(batch) == 0) {
            importBatchRepository.delete(batch);
        }
    }

    @Transactional
    public List<OperationBatchResponse> importedBatches(Long portfolioId) {
        var portfolio = portfolioService.getPortfolio(portfolioId);
        return importBatchRepository.findAllByPortfolioAndSourceTypeOrderByImportedAtDesc(portfolio, ImportSourceType.IMPORT)
                .stream()
                .map(batch -> new OperationBatchResponse(
                        batch.getId(),
                        batch.getSourceFilename(),
                        batch.getRowCount(),
                        operationRepository.countByImportBatch(batch),
                        batch.getImportedBy(),
                        batch.getImportedAt()))
                .toList();
    }

    @Transactional
    public void revertBatch(Long portfolioId, Long id, String username) {
        var portfolio = portfolioService.getPortfolio(portfolioId);
        var batch = importBatchRepository.findById(id)
                .orElseThrow(() -> notFound("La importación ya no existe."));
        if (!batch.getPortfolio().getId().equals(portfolio.getId())) {
            throw notFound("La importación no pertenece al portafolio seleccionado.");
        }
        if (batch.getSourceType() != ImportSourceType.IMPORT) {
            throw new IllegalArgumentException("Solo se pueden revertir lotes importados desde Excel.");
        }
        var operations = operationRepository.findAllByImportBatchOrderByDateAscIdAsc(batch);
        auditRepository.save(new OperationAudit(
                portfolio,
                null,
                batch.getId(),
                OperationAuditAction.BATCH_REVERTED,
                username,
                "Revirtió " + batch.getSourceFilename() + " con " + operations.size() + " operaciones.",
                json(operations.stream().map(OperationSnapshot::from).toList()),
                null));
        operationRepository.deleteAllByImportBatch(batch);
        operationRepository.flush();
        importBatchRepository.delete(batch);
    }

    @Transactional(readOnly = true)
    public List<OperationAuditResponse> auditTrail(Long portfolioId) {
        return auditRepository.findTop100ByPortfolioOrderByCreatedAtDescIdDesc(portfolioService.getPortfolio(portfolioId));
    }

    @Transactional
    public List<PortfolioOperation> filteredOperations(Long portfolioId, OperationFilter filter) {
        validateRange(filter);
        var portfolio = portfolioService.getPortfolio(portfolioId);
        return operationRepository.findAllByPortfolioOrderByDateAscIdAsc(portfolio).stream()
                .filter(operation -> matches(operation, filter))
                .toList();
    }

    private OperationData validated(OperationRequest request) {
        var data = operationRules.normalize(request);
        var errors = operationRules.validate(data);
        if (!errors.isEmpty()) {
            var message = "Revisa los campos de la operación.";
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, message,
                    new OperationValidationResponse("OPERACION_INVALIDA", message, List.copyOf(errors)));
        }
        return data;
    }

    private void audit(
            PortfolioOperation operation,
            OperationAuditAction action,
            String username,
            String details,
            String previousData,
            String newData) {
        auditRepository.save(new OperationAudit(operation.getPortfolio(), operation.getId(),
                operation.getImportBatch().getId(), action, username, details, previousData, newData));
    }

    /** Recorre todo el libro para señalar exactamente el movimiento que deja saldo negativo. */
    private Map<Long, ConsistencyState> consistencyByOperation(List<PortfolioOperation> operations) {
        var quantities = new HashMap<String, BigDecimal>();
        var states = new HashMap<Long, ConsistencyState>();
        var currencies = new HashMap<String, String>();
        var usdBalance = BigDecimal.ZERO;
        for (var operation : operations) {
            var type = operation.getType();
            var usd = "USD".equals(operation.getCurrency());
            String balanceIssue = null;
            if (type.isExchange()) {
                usdBalance = usdBalance.add(operation.getQuantity().multiply(BigDecimal.valueOf(-type.cashSign())));
            } else if (usd) {
                usdBalance = usdBalance.add(operation.getTotalAmount().multiply(BigDecimal.valueOf(type.cashSign())));
            }
            if (usdBalance.signum() < 0 && (type.isExchange() || usd)) {
                balanceIssue = "Esta operación deja el saldo USD negativo. Registra o corrige la compra de dólares previa.";
                states.put(operation.getId(), new ConsistencyState(null, balanceIssue));
            }
            if (operation.getTicker() != null
                    && (type == OperationType.COMPRA || type == OperationType.VENTA || type == OperationType.DIVIDENDO)) {
                var previousCurrency = currencies.putIfAbsent(normalizeTicker(operation.getTicker()), operation.getCurrency());
                if (previousCurrency != null && !previousCurrency.equals(operation.getCurrency())) {
                    balanceIssue = "El mismo ticker tiene operaciones en monedas diferentes. Revisa la moneda.";
                    states.put(operation.getId(), new ConsistencyState(null, balanceIssue));
                }
            }
            if (operation.getTicker() == null || operation.getQuantity() == null
                    || (type != OperationType.COMPRA && type != OperationType.VENTA)) {
                continue;
            }
            var ticker = normalizeTicker(operation.getTicker());
            var current = quantities.getOrDefault(ticker, BigDecimal.ZERO);
            var after = type == OperationType.COMPRA
                    ? current.add(operation.getQuantity())
                    : current.subtract(operation.getQuantity());
            String issue = balanceIssue;
            if (after.signum() < 0) {
                issue = type == OperationType.VENTA
                        ? "Esta venta supera la cantidad disponible y deja la posición negativa."
                        : "La posición continúa negativa después de esta compra.";
            }
            quantities.put(ticker, after);
            states.put(operation.getId(), new ConsistencyState(after, issue));
        }
        return states;
    }

    private OperationResponse toResponseWithConsistency(PortfolioOperation selected) {
        var operations = operationRepository.findAllByPortfolioOrderByDateAscIdAsc(selected.getPortfolio());
        return toResponse(selected, consistencyByOperation(operations).get(selected.getId()));
    }

    private OperationResponse toResponse(PortfolioOperation operation, ConsistencyState state) {
        return OperationResponse.from(
                operation,
                state == null ? null : state.quantityAfter(),
                state == null ? null : state.issue());
    }

    private boolean matches(PortfolioOperation operation, OperationFilter filter) {
        if (filter == null) {
            return true;
        }
        if ((filter.from() != null && operation.getDate().isBefore(filter.from()))
                || (filter.to() != null && operation.getDate().isAfter(filter.to()))
                || (filter.type() != null && operation.getType() != filter.type())
                || (filter.sourceType() != null && operation.getImportBatch().getSourceType() != filter.sourceType())
                || (filter.importBatchId() != null && !filter.importBatchId().equals(operation.getImportBatch().getId()))) {
            return false;
        }
        if (filter.ticker() != null && !filter.ticker().isBlank()) {
            var expected = filter.ticker().trim().toUpperCase(Locale.ROOT);
            return operation.getTicker() != null && normalizeTicker(operation.getTicker()).contains(expected);
        }
        return true;
    }

    private void validateRange(OperationFilter filter) {
        if (filter != null && filter.from() != null && filter.to() != null && filter.from().isAfter(filter.to())) {
            throw new IllegalArgumentException("La fecha inicial no puede ser posterior a la fecha final.");
        }
    }

    private PortfolioOperation findOperation(Long id, Portfolio portfolio) {
        return operationRepository.findByIdAndPortfolio(id, portfolio)
                .orElseThrow(() -> notFound("La operación no existe en el portafolio seleccionado."));
    }

    private static ApiException notFound(String message) {
        return ApiException.notFound("RECURSO_NO_ENCONTRADO", message);
    }

    private String operationLabel(PortfolioOperation operation) {
        return "la operación " + operation.getType().label() + " de "
                + (operation.getTicker() == null ? "efectivo" : operation.getTicker());
    }

    private String normalizeTicker(String ticker) {
        return ticker.trim().toUpperCase(Locale.ROOT);
    }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JacksonException exception) {
            throw new IllegalStateException("No fue posible registrar la trazabilidad de la operación.", exception);
        }
    }

    /** Criterios opcionales para consultar o exportar el libro de operaciones. */
    public record OperationFilter(
            LocalDate from,
            LocalDate to,
            String ticker,
            OperationType type,
            ImportSourceType sourceType,
            Long importBatchId) {
    }

    /** Colección filtrada con conteo total y límite aplicado a la respuesta. */
    public record OperationsResponse(long total, int returned, List<OperationResponse> operations) {
    }

    /** Lote importado que puede revertirse de forma atómica desde la UI. */
    public record OperationBatchResponse(
            Long id,
            String sourceFilename,
            int importedRows,
            long currentOperations,
            String importedBy,
            OffsetDateTime importedAt) {
    }

    /** Respuesta estructurada para mostrar errores junto al formulario manual. */
    public record OperationValidationResponse(String code, String message, List<FieldError> errors) {
    }

    private record ConsistencyState(BigDecimal quantityAfter, String issue) {
    }

    /** Copia estable de los campos financieros guardada en la bitácora. */
    private record OperationSnapshot(
            Long id,
            LocalDate date,
            String type,
            String ticker,
            String name,
            BigDecimal quantity,
            BigDecimal unitPrice,
            BigDecimal commission,
            BigDecimal totalAmount,
            String notes,
            String currency,
            OffsetDateTime updatedAt,
            String updatedBy) {

        static OperationSnapshot from(PortfolioOperation operation) {
            return new OperationSnapshot(
                    operation.getId(),
                    operation.getDate(),
                    operation.getType().name(),
                    operation.getTicker(),
                    operation.getName(),
                    operation.getQuantity(),
                    operation.getUnitPrice(),
                    operation.getCommission(),
                    operation.getTotalAmount(),
                    operation.getNotes(),
                    operation.getCurrency(),
                    operation.getUpdatedAt(),
                    operation.getUpdatedBy());
        }
    }
}
