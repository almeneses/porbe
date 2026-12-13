package com.porbe.app.market;

import jakarta.persistence.QueryHint;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.hibernate.jpa.HibernateHints;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;

/** Acceso persistente a instrumentos identificados por su ticker. */
public interface MarketInstrumentRepository extends JpaRepository<MarketInstrument, Long> {

    /** Crea o bloquea el ticker para coordinar también su primera sincronización concurrente. */
    @Modifying
    @Query("""
            insert into MarketInstrument (ticker, createdAt, updatedAt)
            values (:ticker, :syncedAt, :syncedAt)
            on conflict (ticker) do update set ticker = excluded.ticker
            """)
    void ensureExists(String ticker, OffsetDateTime syncedAt);

    Optional<MarketInstrument> findByTicker(String ticker);

    /**
     * Instrumentos para valorar o listar, en solo lectura: así Hibernate no compara sus íconos
     * (bytes) en cada vaciado de la sesión. Se editan siempre a través de {@link #findByTicker}.
     */
    @QueryHints(@QueryHint(name = HibernateHints.HINT_READ_ONLY, value = "true"))
    List<MarketInstrument> findByTickerIn(Collection<String> tickers);
}
