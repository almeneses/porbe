package com.porbe.app.pocket;

import static org.assertj.core.api.Assertions.assertThat;

import com.porbe.app.market.DailyMarketBar;
import com.porbe.app.market.MarketInstrument;
import com.porbe.app.market.MarketPriceDaily;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

class PortfolioPocketPerformanceTest {

    private static final LocalDate START = LocalDate.of(2026, 1, 2);
    private static final LocalDate MATURITY = LocalDate.of(2027, 1, 1);

    @Test
    void aUsdPocketAddsTheCurrencyEffectToItsOwnReturn() {
        var pocket = pocket("USD", "1000", "5", MATURITY);
        var rows = PortfolioPocketPerformance.rows(
                List.of(pocket), MATURITY, date -> fx("4000"), "COP");

        assertThat(rows).singleElement().satisfies(row -> {
            // 5 % EA capitalizado por 364 días; el tipo de cambio constante no altera la tasa.
            assertThat(row.localReturn()).isEqualByComparingTo("0.04985965");
            assertThat(row.baseReturn()).isEqualByComparingTo(row.localReturn());
            assertThat(row.currencyEffect()).isEqualByComparingTo("0.00000000");
            assertThat(row.invested()).isEqualByComparingTo("4000000.00");
            assertThat(row.value()).isEqualByComparingTo(pocket.balanceAt(MATURITY)
                    .multiply(new BigDecimal("4000")).setScale(2, java.math.RoundingMode.HALF_UP));
        });
    }

    @Test
    void aWeakerPesoRaisesTheRealReturnAndAStrongerOneLowersIt() {
        var pocket = pocket("USD", "1000", "5", MATURITY);
        var weakPeso = PortfolioPocketPerformance.rows(
                List.of(pocket), MATURITY, date -> fx(date.equals(START) ? "4000" : "4400"), "COP");
        var strongPeso = PortfolioPocketPerformance.rows(
                List.of(pocket), MATURITY, date -> fx(date.equals(START) ? "4000" : "3600"), "COP");

        // El dólar subió 10 %: la rentabilidad real supera la del bolsillo.
        assertThat(weakPeso.getFirst().baseReturn()).isGreaterThan(new BigDecimal("0.05"));
        assertThat(weakPeso.getFirst().currencyEffect()).isGreaterThan(BigDecimal.ZERO);
        // El dólar bajó 10 %: la rentabilidad real queda por debajo de la del bolsillo.
        assertThat(strongPeso.getFirst().baseReturn()).isLessThan(new BigDecimal("0.05"));
        assertThat(strongPeso.getFirst().currencyEffect()).isLessThan(BigDecimal.ZERO);
        // La tasa del bolsillo no cambia con el tipo de cambio.
        assertThat(strongPeso.getFirst().localReturn()).isEqualByComparingTo(weakPeso.getFirst().localReturn());
    }

    @Test
    void groupsRenewalsOfTheSameCurrencyAsOneAsset() {
        var first = pocket("USD", "1000", "8", LocalDate.of(2026, 9, 3), 95);
        var second = pocket("USD", "890", "10", LocalDate.of(2026, 12, 10), 31);
        var rows = PortfolioPocketPerformance.rows(
                List.of(first, second), LocalDate.of(2026, 12, 31), date -> fx("4000"), "COP");
        var group = PortfolioPocketPerformance.groups(rows).getFirst();

        assertThat(group.name()).isEqualTo("Dólares");
        assertThat(group.currency()).isEqualTo("USD");
        assertThat(group.rows()).hasSize(2);
        assertThat(group.invested()).isEqualByComparingTo(rows.stream()
                .map(PortfolioPocketPerformance.Row::invested).reduce(BigDecimal.ZERO, BigDecimal::add));
        assertThat(group.result()).isEqualByComparingTo(rows.stream()
                .map(PortfolioPocketPerformance.Row::result).reduce(BigDecimal.ZERO, BigDecimal::add));
        assertThat(group.localReturn()).isNotNull();
        assertThat(group.baseReturn()).isNotNull();
    }

    @Test
    void aClosedPocketRenewedIntoANewOneCountsTheChainOnce() {
        var first = pocket("USD", "1000", "8", LocalDate.of(2026, 9, 3), 95);
        first.close(OffsetDateTime.of(2026, 12, 7, 12, 0, 0, 0, ZoneOffset.UTC));
        var second = pocket("USD", "890", "10", LocalDate.of(2026, 12, 10), 31);
        var rows = PortfolioPocketPerformance.rows(
                List.of(first, second), LocalDate.of(2026, 12, 31), date -> fx("4000"), "COP");

        var group = PortfolioPocketPerformance.groups(rows).getFirst();

        // La cadena vale hoy solo el tramo abierto, contra lo invertido al inicio de la cadena.
        assertThat(group.invested()).isEqualByComparingTo(rows.getFirst().invested());
        assertThat(group.value()).isEqualByComparingTo(rows.getLast().value());
        assertThat(group.result()).isEqualByComparingTo(
                rows.getLast().value().subtract(rows.getFirst().invested()));
    }

    @Test
    void renewalFindsItsPredecessorEvenWithAnotherPocketInBetween() {
        var first = pocket("USD", "1000", "8", LocalDate.of(2026, 1, 2), 170);
        first.close(OffsetDateTime.of(2026, 6, 5, 12, 0, 0, 0, ZoneOffset.UTC));
        var parallel = pocket("USD", "500", "10", LocalDate.of(2026, 3, 2), 200);
        var renewal = pocket("USD", "520", "10", LocalDate.of(2026, 6, 6), 90);
        var rows = PortfolioPocketPerformance.rows(
                List.of(first, parallel, renewal), LocalDate.of(2026, 12, 31), date -> fx("4000"), "COP");

        var group = PortfolioPocketPerformance.groups(rows).getFirst();

        // El bolsillo paralelo (abierto en marzo) no es renovación del cerrado en junio:
        // la cadena de A suma su primer invertido y el valor de su renovación, más los de B.
        assertThat(group.invested()).isEqualByComparingTo(
                rows.get(0).invested().add(rows.get(1).invested()));
        assertThat(group.value()).isEqualByComparingTo(
                rows.get(2).value().add(rows.get(1).value()));
    }

    @Test
    void aPocketClosedAfterTheCutoffIsStillOpenAtCutoff() {
        var pocket = pocket("USD", "1000", "10", LocalDate.of(2026, 11, 1), 90);
        pocket.close(OffsetDateTime.of(2026, 12, 10, 12, 0, 0, 0, ZoneOffset.UTC));
        var rows = PortfolioPocketPerformance.rows(
                List.of(pocket), LocalDate.of(2026, 12, 5), date -> fx("4000"), "COP");

        assertThat(rows).singleElement().satisfies(row -> {
            assertThat(row.open()).isTrue();
            assertThat(row.value()).isEqualByComparingTo(pocket.balanceAt(LocalDate.of(2026, 12, 5))
                    .multiply(new BigDecimal("4000")).setScale(2, java.math.RoundingMode.HALF_UP));
        });
    }

    @Test
    void aCopPocketHasNoCurrencyEffect() {
        var pocket = pocket("COP", "1000000", "10", MATURITY);
        var rows = PortfolioPocketPerformance.rows(List.of(pocket), MATURITY, date -> null, "COP");

        assertThat(rows).singleElement().satisfies(row -> {
            assertThat(row.currencyEffect()).isNull();
            assertThat(row.baseReturn()).isEqualByComparingTo(row.localReturn());
        });
    }

    @Test
    void withoutTheDollarRateThePocketIsSkippedInsteadOfInventingAValue() {
        var pocket = pocket("USD", "1000", "5", MATURITY);
        var rows = PortfolioPocketPerformance.rows(List.of(pocket), MATURITY, date -> null, "COP");
        assertThat(rows).isEmpty();
    }

    private PortfolioPocket pocket(String currency, String principal, String rate, LocalDate maturity) {
        return pocket(currency, principal, rate, START, (int) java.time.temporal.ChronoUnit.DAYS.between(START, maturity));
    }

    private PortfolioPocket pocket(String currency, String principal, String rate, LocalDate start, int termDays) {
        return new PortfolioPocket(null, "Dolares", PocketType.BOLSILLO, currency,
                new BigDecimal(principal), new BigDecimal(rate), start, termDays);
    }

    private MarketPriceDaily fx(String close) {
        return new MarketPriceDaily(new MarketInstrument("COP=X"),
                new DailyMarketBar(MATURITY, null, null, null, new BigDecimal(close), null, null, true),
                "TEST", OffsetDateTime.now(ZoneOffset.UTC));
    }
}
