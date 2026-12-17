package com.porbe.app.market;

import jakarta.persistence.QueryHint;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.hibernate.jpa.HibernateHints;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;

/** Consultas de cobertura y precios diarios ordenados por fecha. */
public interface MarketPriceDailyRepository extends JpaRepository<MarketPriceDaily, Long> {

    /**
     * Inserta la vela o reemplaza la existente. Un cierre definitivo nunca se
     * degrada a provisional: si la fila guardada ya está cerrada y llega una
     * cotización intradía (por ejemplo de una sincronización concurrente o con
     * retraso), el UPDATE no aplica y la fila conserva su cierre.
     */
    default void upsert(MarketInstrument instrument, DailyMarketBar bar, String source, OffsetDateTime fetchedAt) {
        if (updateExisting(instrument, bar, source, fetchedAt) > 0) {
            return;
        }
        insertIgnoringConflict(instrument, bar, source, fetchedAt);
        // Aplica los valores a la fila recién insertada o a la que insertó otra
        // transacción entre el UPDATE y el INSERT.
        updateExisting(instrument, bar, source, fetchedAt);
    }

    @Modifying(flushAutomatically = true)
    @Query("""
            update MarketPriceDaily price set
                price.open = :#{#bar.open()}, price.high = :#{#bar.high()}, price.low = :#{#bar.low()},
                price.close = :#{#bar.close()}, price.adjustedClose = :#{#bar.adjustedClose()},
                price.volume = :#{#bar.volume()}, price.finalClose = :#{#bar.finalClose()},
                price.source = :source, price.fetchedAt = :fetchedAt
            where price.instrument = :instrument and price.priceDate = :#{#bar.date()}
                and not (price.finalClose = true and :#{#bar.finalClose()} = false)
            """)
    int updateExisting(MarketInstrument instrument, DailyMarketBar bar, String source, OffsetDateTime fetchedAt);

    @Modifying(flushAutomatically = true)
    @Query("""
            insert into MarketPriceDaily
                (instrument, priceDate, open, high, low, close, adjustedClose, volume, finalClose, source, fetchedAt)
            values (:instrument, :#{#bar.date()}, :#{#bar.open()}, :#{#bar.high()}, :#{#bar.low()},
                :#{#bar.close()}, :#{#bar.adjustedClose()}, :#{#bar.volume()}, :#{#bar.finalClose()}, :source, :fetchedAt)
            on conflict (instrument, priceDate) do update set priceDate = excluded.priceDate
            """)
    int insertIgnoringConflict(MarketInstrument instrument, DailyMarketBar bar, String source, OffsetDateTime fetchedAt);

    List<MarketPriceDaily> findByInstrumentAndPriceDateBetweenOrderByPriceDateAsc(
            MarketInstrument instrument,
            LocalDate from,
            LocalDate to);

    /**
     * Serie completa para valorar el histórico. Las filas se cargan en solo lectura y sin
     * vaciado automático previo: son miles por ticker y ninguna se modifica como entidad,
     * así Hibernate no las revisa una a una antes de cada consulta ni al confirmar.
     */
    @QueryHints({
            @QueryHint(name = HibernateHints.HINT_READ_ONLY, value = "true"),
            @QueryHint(name = HibernateHints.HINT_FLUSH_MODE, value = "COMMIT")})
    List<MarketPriceDaily> findByInstrumentAndPriceDateLessThanEqualOrderByPriceDateAsc(
            MarketInstrument instrument,
            LocalDate to);

    Optional<MarketPriceDaily> findTopByInstrumentOrderByPriceDateDesc(MarketInstrument instrument);

    /** Último cierre a la fecha; el resumen lo consulta por ticker, así que tampoco vacía la sesión antes. */
    @QueryHints({
            @QueryHint(name = HibernateHints.HINT_READ_ONLY, value = "true"),
            @QueryHint(name = HibernateHints.HINT_FLUSH_MODE, value = "COMMIT")})
    Optional<MarketPriceDaily> findTopByInstrumentAndPriceDateLessThanEqualOrderByPriceDateDesc(
            MarketInstrument instrument, LocalDate cutoff);

    long countByInstrument(MarketInstrument instrument);

    /** Cierres de varios instrumentos en una sola consulta, sin hidratar entidades. */
    @Query("""
            select new com.porbe.app.market.MarketPriceDailyRepository$PricePoint(
                price.instrument.ticker, price.priceDate, price.close, price.finalClose, price.source)
            from MarketPriceDaily price
            where price.instrument in :instruments and price.priceDate <= :to
            """)
    List<PricePoint> findPricePoints(Collection<MarketInstrument> instruments, LocalDate to);

    /** Cierres de los instrumentos en las fechas dadas; sirve para traer el último de cada uno. */
    @Query("""
            select new com.porbe.app.market.MarketPriceDailyRepository$PricePoint(
                price.instrument.ticker, price.priceDate, price.close, price.finalClose, price.source)
            from MarketPriceDaily price
            where price.instrument in :instruments and price.priceDate in :dates
            """)
    List<PricePoint> findPricePointsOn(Collection<MarketInstrument> instruments, Collection<LocalDate> dates);

    /** Último día y días guardados de cada instrumento, agregados en una sola consulta. */
    @Query("""
            select new com.porbe.app.market.MarketPriceDailyRepository$PriceCoverage(
                price.instrument.ticker, max(price.priceDate), count(price))
            from MarketPriceDaily price
            where price.instrument in :instruments
            group by price.instrument.ticker
            """)
    List<PriceCoverage> findCoverage(Collection<MarketInstrument> instruments);

    record PricePoint(String ticker, LocalDate priceDate, BigDecimal close, Boolean finalClose, String source) {
    }

    record PriceCoverage(String ticker, LocalDate lastPriceDate, Long storedDays) {
    }
}
