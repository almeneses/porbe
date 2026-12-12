package com.porbe.app.report;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Persiste la programación semanal del informe. */
public interface PortfolioReportScheduleRepository extends JpaRepository<PortfolioReportSchedule, String> {

    /** Serializa el reclamo de ejecución entre instancias que comparten la base de datos. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select schedule from PortfolioReportSchedule schedule where schedule.scheduleKey = :scheduleKey")
    Optional<PortfolioReportSchedule> findByIdForUpdate(@Param("scheduleKey") String scheduleKey);
}
