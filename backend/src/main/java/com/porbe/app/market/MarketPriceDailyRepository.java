package com.porbe.app.market;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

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

    List<MarketPriceDaily> findByInstrumentAndPriceDateLessThanEqualOrderByPriceDateAsc(
            MarketInstrument instrument,
            LocalDate to);

    Optional<MarketPriceDaily> findTopByInstrumentOrderByPriceDateDesc(MarketInstrument instrument);

    Optional<MarketPriceDaily> findTopByInstrumentAndPriceDateLessThanEqualOrderByPriceDateDesc(
            MarketInstrument instrument, LocalDate cutoff);

    long countByInstrument(MarketInstrument instrument);
}
