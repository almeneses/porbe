package com.porbe.app.pocket;

import com.porbe.app.market.MarketPriceDaily;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Function;

/** Rentabilidad real de los bolsillos: su tasa en su moneda y el efecto del tipo de cambio. */
public final class PortfolioPocketPerformance {

    private static final int RATE_SCALE = 8;
    private static final int VALUE_SCALE = 2;

    private PortfolioPocketPerformance() {
    }

    /**
     * @param invested capital aportado en moneda base: el principal, o su valor en COP al abrir
     * @param value valor hoy en moneda base: capital más rendimiento, o su valor en COP al cerrar
     * @param nominal rendimiento del bolsillo en su propia moneda
     * @param result ganancia en moneda base; para un bolsillo en COP coincide con {@code nominal}
     * @param localReturn tasa del bolsillo en su moneda
     * @param baseReturn rentabilidad real en moneda base; null si no hay capital
     * @param currencyEffect aporte del tipo de cambio al rendimiento real; null para la misma moneda
     */
    public record Row(
            String name,
            String currency,
            LocalDate startDate,
            LocalDate endDate,
            BigDecimal principal,
            BigDecimal invested,
            BigDecimal value,
            BigDecimal nominal,
            BigDecimal result,
            BigDecimal localReturn,
            BigDecimal baseReturn,
            BigDecimal currencyEffect,
            boolean open) {

        /** Clave estable para ubicar el bolsillo como una posición más del portafolio. */
        public String ticker() {
            return "BOLSA-" + startDate + "-" + name.trim().toUpperCase(Locale.ROOT);
        }
    }

    public static List<Row> rows(
            List<PortfolioPocket> pockets,
            LocalDate date,
            Function<LocalDate, MarketPriceDaily> fxAtDate,
            String baseCurrency) {
        return pockets.stream()
                .filter(pocket -> !date.isBefore(pocket.getStartDate()))
                .map(pocket -> row(pocket, date, fxAtDate, baseCurrency))
                .filter(Objects::nonNull)
                .toList();
    }

    private static Row row(
            PortfolioPocket pocket,
            LocalDate date,
            Function<LocalDate, MarketPriceDaily> fxAtDate,
            String baseCurrency) {
        var inBase = pocket.getCurrency().equalsIgnoreCase(baseCurrency);
        var opened = inBase ? null : fx(pocket.getStartDate(), fxAtDate);
        if (!inBase && opened == null) {
            return null;
        }
        var closed = pocket.isClosed();
        var closedFx = closed && !inBase ? fx(pocket.closedDate(), fxAtDate) : null;
        if (closed && !inBase && closedFx == null) {
            return null;
        }
        var valuationDate = closed ? pocket.closedDate() : date;
        var todayFx = inBase ? null : (closed ? closedFx : fx(date, fxAtDate));
        if (!inBase && todayFx == null) {
            return null;
        }
        var invested = inBase ? pocket.getPrincipal() : pocket.getPrincipal().multiply(opened.getClose());
        var value = inBase
                ? pocket.balanceAt(valuationDate)
                : pocket.balanceAt(valuationDate).multiply(todayFx.getClose());
        var nominal = closed ? pocket.yieldAt(pocket.closedDate()) : pocket.yieldAt(date);
        var result = value.subtract(invested);
        var localReturn = rate(nominal, pocket.getPrincipal());
        var baseReturn = rate(result, invested);
        return new Row(
                pocket.getName(),
                pocket.getCurrency(),
                pocket.getStartDate(),
                valuationDate,
                money(pocket.getPrincipal()),
                money(invested),
                money(value),
                money(nominal),
                money(result),
                localReturn,
                baseReturn,
                inBase ? null : baseReturn.subtract(localReturn),
                !closed);
    }

    /** Rendimiento ponderado por capital: resultados sumados sobre capital sumado. */
    public static BigDecimal weightedReturn(List<Row> rows) {
        var result = rows.stream().map(Row::result).reduce(BigDecimal.ZERO, BigDecimal::add);
        var invested = rows.stream().map(Row::invested).reduce(BigDecimal.ZERO, BigDecimal::add);
        return rate(result, invested);
    }

    private static MarketPriceDaily fx(LocalDate date, Function<LocalDate, MarketPriceDaily> fxAtDate) {
        return date == null ? null : fxAtDate.apply(date);
    }

    private static BigDecimal rate(BigDecimal gain, BigDecimal invested) {
        if (gain == null || invested == null || invested.signum() == 0) {
            return null;
        }
        return gain.divide(invested, RATE_SCALE, RoundingMode.HALF_UP);
    }

    private static BigDecimal money(BigDecimal value) {
        return value == null ? null : value.setScale(VALUE_SCALE, RoundingMode.HALF_UP);
    }
}
