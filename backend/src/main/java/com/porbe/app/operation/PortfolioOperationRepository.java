package com.porbe.app.operation;

import com.porbe.app.importer.ImportBatch;
import com.porbe.app.portfolio.Portfolio;
import jakarta.persistence.QueryHint;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.hibernate.jpa.HibernateHints;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;

/** Acceso al libro de operaciones y sus rangos de cobertura por ticker. */
public interface PortfolioOperationRepository extends JpaRepository<PortfolioOperation, Long> {

    /**
     * Libro completo en orden cronológico para valorar y listar. Se carga en solo lectura: las
     * ediciones usan {@link #findByIdAndPortfolio}, y una operación ya cargada conserva su estado.
     */
    @QueryHints(@QueryHint(name = HibernateHints.HINT_READ_ONLY, value = "true"))
    List<PortfolioOperation> findAllByPortfolioOrderByDateAscIdAsc(Portfolio portfolio);

    boolean existsByPortfolioId(Long portfolioId);

    Optional<PortfolioOperation> findByIdAndPortfolio(Long id, Portfolio portfolio);

    List<PortfolioOperation> findAllByPortfolioAndDateBetweenOrderByDateAscIdAsc(
            Portfolio portfolio,
            LocalDate from,
            LocalDate to);

    List<PortfolioOperation> findAllByImportBatchOrderByDateAscIdAsc(ImportBatch importBatch);

    long countByImportBatch(ImportBatch importBatch);

    void deleteAllByImportBatch(ImportBatch importBatch);

    /** Rangos de todos los portafolios: la actualización programada cubre cualquier ticker registrado. */
    @Query("""
            SELECT new com.porbe.app.operation.PortfolioTickerRange(UPPER(operation.ticker), MIN(operation.date))
            FROM PortfolioOperation operation
            WHERE operation.ticker IS NOT NULL
            GROUP BY UPPER(operation.ticker)
            ORDER BY UPPER(operation.ticker)
            """)
    List<PortfolioTickerRange> findPortfolioTickerRanges();

    @Query("""
            SELECT new com.porbe.app.operation.PortfolioTickerRange(UPPER(operation.ticker), MIN(operation.date))
            FROM PortfolioOperation operation
            WHERE operation.portfolio = :portfolio AND operation.ticker IS NOT NULL
            GROUP BY UPPER(operation.ticker)
            ORDER BY UPPER(operation.ticker)
            """)
    List<PortfolioTickerRange> findPortfolioTickerRanges(Portfolio portfolio);

    @Query("SELECT MIN(o.date) FROM PortfolioOperation o WHERE o.currency = 'USD' OR o.type IN (com.porbe.app.operation.OperationType.COMPRA_USD, com.porbe.app.operation.OperationType.VENTA_USD)")
    Optional<LocalDate> firstUsdOperationDate();

    @Query("SELECT MIN(o.date) FROM PortfolioOperation o WHERE o.portfolio = :portfolio AND (o.currency = 'USD' OR o.type IN (com.porbe.app.operation.OperationType.COMPRA_USD, com.porbe.app.operation.OperationType.VENTA_USD))")
    Optional<LocalDate> firstUsdOperationDate(Portfolio portfolio);
}
