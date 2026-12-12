package com.porbe.app.market;

import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Acceso a la única programación de cierres del portafolio. */
public interface MarketDataScheduleRepository extends JpaRepository<MarketDataSchedule, Long> {

    Optional<MarketDataSchedule> findByScheduleKey(String scheduleKey);

    /** Serializa el reclamo de ejecución entre instancias que comparten la base de datos. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select schedule from MarketDataSchedule schedule where schedule.scheduleKey = :scheduleKey")
    Optional<MarketDataSchedule> findByScheduleKeyForUpdate(@Param("scheduleKey") String scheduleKey);
}
