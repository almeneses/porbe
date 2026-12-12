package com.porbe.app.market;

import static org.assertj.core.api.Assertions.assertThat;

import com.porbe.app.PorbeApplication;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/** Un cierre definitivo no debe volver a provisional cuando se repite la sincronización. */
@SpringBootTest(classes = PorbeApplication.class)
class MarketPriceFinalizationTest {

    private static final LocalDate DATE = LocalDate.of(2026, 12, 11);

    @Autowired
    private MarketDataPersistenceService persistenceService;

    @Autowired
    private MarketPriceDailyRepository priceRepository;

    @Autowired
    private MarketInstrumentRepository instrumentRepository;

    @BeforeEach
    void cleanDatabase() {
        priceRepository.deleteAll();
        instrumentRepository.deleteAll();
    }

    @Test
    void keepsTheDefinitiveCloseWhenALaterProvisionalBarArrives() {
        persistenceService.save(series("100", true), "YAHOO_FINANCE");
        persistenceService.save(series("90", false), "YAHOO_FINANCE");

        var stored = priceRepository.findTopByInstrumentOrderByPriceDateDesc(
                instrumentRepository.findByTicker("ECOPETROL.CL").orElseThrow()).orElseThrow();
        assertThat(stored.getClose()).isEqualByComparingTo("100");
        assertThat(stored.isFinalClose()).isTrue();
    }

    @Test
    void replacesAProvisionalCloseWithTheDefinitiveOne() {
        persistenceService.save(series("90", false), "YAHOO_FINANCE");
        persistenceService.save(series("100", true), "YAHOO_FINANCE");

        var stored = priceRepository.findTopByInstrumentOrderByPriceDateDesc(
                instrumentRepository.findByTicker("ECOPETROL.CL").orElseThrow()).orElseThrow();
        assertThat(stored.getClose()).isEqualByComparingTo("100");
        assertThat(stored.isFinalClose()).isTrue();
    }

    private MarketDataSeries series(String close, boolean finalClose) {
        var price = new BigDecimal(close);
        return new MarketDataSeries("ECOPETROL.CL", "Ecopetrol", "COP", "BVC", "EQUITY", "America/Bogota",
                price, List.of(new DailyMarketBar(DATE, price, price, price, price, price, 1000L, finalClose)));
    }
}
