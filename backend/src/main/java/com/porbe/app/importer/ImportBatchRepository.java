package com.porbe.app.importer;

import com.porbe.app.portfolio.Portfolio;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/** Acceso a los lotes de importación y detección de archivos repetidos. */
public interface ImportBatchRepository extends JpaRepository<ImportBatch, Long> {

    boolean existsByPortfolioAndFileHash(Portfolio portfolio, String fileHash);

    List<ImportBatch> findAllByPortfolioAndSourceTypeOrderByImportedAtDesc(Portfolio portfolio, ImportSourceType sourceType);
}
