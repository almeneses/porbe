package com.porbe.app.operation;

import com.porbe.app.portfolio.Portfolio;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/** Consulta cronológicamente la bitácora de operaciones. */
public interface OperationAuditRepository extends JpaRepository<OperationAudit, Long> {

    /** Proyecta directamente la vista de la bitácora: no hidrata entidades para una consulta de lectura. */
    List<OperationAuditResponse> findTop100ByPortfolioOrderByCreatedAtDescIdDesc(Portfolio portfolio);

    /** Entrada resumida de la bitácora visible en la interfaz. */
    record OperationAuditResponse(
            Long id,
            Long operationId,
            Long importBatchId,
            OperationAuditAction action,
            String username,
            String details,
            OffsetDateTime createdAt) {
    }
}
