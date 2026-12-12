package com.porbe.app.pocket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.porbe.app.market.DailyMarketBar;
import com.porbe.app.market.MarketInstrument;
import com.porbe.app.market.MarketPriceDaily;
import com.porbe.app.portfolio.Portfolio;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Matemática y estados de un bolsillo, sin base de datos. */
class PortfolioPocketTest {

    private static final LocalDate START = LocalDate.of(2026, 1, 1);

    @Test
    void compoundsTheEffectiveAnnualRateAndStopsAtTheTerm() {
        var pocket = pocket("COP", "1000000", "10", 365);
        assertThat(pocket.balanceAt(LocalDate.of(2027, 1, 1))).isEqualByComparingTo("1100000");
        assertThat(pocket.yieldAt(LocalDate.of(2027, 1, 1))).isEqualByComparingTo("100000");
        assertThat(pocket.daysAccruedAt(LocalDate.of(2028, 1, 1))).isEqualTo(365);
        assertThat(pocket.statusAt(LocalDate.of(2026, 12, 31))).isEqualTo(PocketStatus.ACTIVE);
        assertThat(pocket.statusAt(LocalDate.of(2027, 1, 1))).isEqualTo(PocketStatus.MATURED);
        assertThat(pocket.dailyYieldAt(LocalDate.of(2026, 6, 1))).isPositive();
        assertThat(pocket.dailyYieldAt(LocalDate.of(2027, 1, 2))).isZero();
    }

    @Test
    void beforeTheStartDateThereIsNoYield() {
        var pocket = pocket("COP", "1000000", "12", 90);
        assertThat(pocket.daysAccruedAt(START.minusDays(1))).isZero();
        assertThat(pocket.yieldAt(START.minusDays(1))).isZero();
        assertThat(pocket.balanceAt(START.minusDays(1))).isEqualByComparingTo("1000000");
    }

    @Test
    void closingFreezesTheYieldAndCannotHappenTwice() {
        var pocket = pocket("COP", "1000000", "10", 365);
        pocket.close(OffsetDateTime.of(2026, 7, 2, 12, 0, 0, 0, ZoneOffset.UTC));
        var frozen = pocket.yieldAt(LocalDate.of(2026, 7, 2));
        assertThat(pocket.statusAt(LocalDate.of(2027, 6, 1))).isEqualTo(PocketStatus.CLOSED);
        assertThat(pocket.yieldAt(LocalDate.of(2027, 6, 1))).isEqualByComparingTo(frozen);
        assertThatThrownBy(() -> pocket.close(OffsetDateTime.now(ZoneOffset.UTC)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void convertsUsdYieldsAtTheGivenRate() {
        var pocket = pocket("USD", "1000", "10", 365);
        var fx = new MarketPriceDaily(new MarketInstrument("COP=X"),
                new DailyMarketBar(LocalDate.of(2027, 1, 1), null, null, null,
                        new BigDecimal("4000"), null, null, true),
                "TEST", OffsetDateTime.now(ZoneOffset.UTC));

        var accrual = PortfolioPocketAccrual.accrue(
                List.of(pocket), LocalDate.of(2027, 1, 1), date -> fx, "COP");

        assertThat(accrual.assetValue()).isEqualByComparingTo("400000");
        assertThat(accrual.totalYield()).isEqualByComparingTo("400000");
        assertThat(accrual.complete()).isTrue();
    }

    @Test
    void aMissingRateLeavesTheValuationIncomplete() {
        var pocket = pocket("USD", "1000", "10", 365);
        var accrual = PortfolioPocketAccrual.accrue(
                List.of(pocket), LocalDate.of(2027, 1, 1), date -> null, "COP");
        assertThat(accrual.complete()).isFalse();
        assertThat(accrual.totalYield()).isZero();
    }

    @Test
    void aClosedUsdPocketRemainsInUsdCash() {
        var pocket = pocket("USD", "1000", "10", 365);
        pocket.close(OffsetDateTime.of(2026, 7, 2, 12, 0, 0, 0, ZoneOffset.UTC));
        var fx = new MarketPriceDaily(new MarketInstrument("COP=X"),
                new DailyMarketBar(LocalDate.of(2027, 1, 1), null, null, null,
                        new BigDecimal("4000"), null, null, true),
                "TEST", OffsetDateTime.now(ZoneOffset.UTC));

        var accrual = PortfolioPocketAccrual.accrue(
                List.of(pocket), LocalDate.of(2027, 1, 1), date -> fx, "COP");

        var expectedUsd = pocket.yieldAt(LocalDate.of(2026, 7, 2));
        assertThat(accrual.assetValue()).isZero();
        assertThat(accrual.usdCash()).isEqualByComparingTo(expectedUsd);
        assertThat(accrual.cashValue()).isEqualByComparingTo(
                expectedUsd.multiply(new BigDecimal("4000")).setScale(2, java.math.RoundingMode.HALF_UP));
        assertThat(accrual.totalYield()).isEqualByComparingTo(accrual.cashValue());
    }

    @Test
    void aClosedPocketMovesItsYieldToCash() {
        var pocket = pocket("COP", "1000000", "10", 365);
        pocket.close(OffsetDateTime.of(2026, 7, 2, 12, 0, 0, 0, ZoneOffset.UTC));
        var accrual = PortfolioPocketAccrual.accrue(
                List.of(pocket), LocalDate.of(2027, 1, 1), date -> null, "COP");
        assertThat(accrual.assetValue()).isZero();
        assertThat(accrual.cashValue()).isEqualByComparingTo(
                pocket.yieldAt(LocalDate.of(2026, 7, 2)).setScale(2, java.math.RoundingMode.HALF_UP));
        assertThat(accrual.totalYield()).isEqualByComparingTo(accrual.cashValue());
    }

    private PortfolioPocket pocket(String currency, String principal, String rate, int termDays) {
        return new PortfolioPocket(new Portfolio("Prueba", "COP"), "Bolsillo de prueba",
                PocketType.BOLSILLO, currency, new BigDecimal(principal), new BigDecimal(rate), START, termDays);
    }
}
