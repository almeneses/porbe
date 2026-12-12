package com.porbe.app.pocket;

import com.porbe.app.market.MarketPriceDaily;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.function.Function;

/** Traduce los bolsillos a rendimiento acumulado en la moneda base del portafolio. */
public final class PortfolioPocketAccrual {

    private static final int MONEY_SCALE = 2;

    private PortfolioPocketAccrual() {
    }

    /**
     * @param assetValue rendimiento aún dentro de un bolsillo abierto, en moneda base
     * @param copCash rendimiento ya cerrado que quedó en efectivo COP
     * @param usdCash rendimiento ya cerrado que quedó en efectivo USD
     * @param cashValue valor en moneda base del efectivo liquidado
     * @param totalYield assetValue + cashValue; es el ingreso acumulado para el informe
     * @param complete false si falta la tasa USD/COP de alguna conversión
     */
    public record Accrual(
            BigDecimal assetValue,
            BigDecimal copCash,
            BigDecimal usdCash,
            BigDecimal cashValue,
            BigDecimal totalYield,
            boolean complete) {
    }

    public static Accrual accrue(
            List<PortfolioPocket> pockets,
            LocalDate date,
            Function<LocalDate, MarketPriceDaily> fxAtDate,
            String baseCurrency) {
        var asset = BigDecimal.ZERO;
        var copCash = BigDecimal.ZERO;
        var usdCash = BigDecimal.ZERO;
        var cashValue = BigDecimal.ZERO;
        var complete = true;
        MarketPriceDaily fx = null;
        var fxLoaded = false;

        for (var pocket : pockets) {
            if (date.isBefore(pocket.getStartDate())) {
                continue;
            }
            if (pocket.isClosed() && !date.isBefore(pocket.closedDate())) {
                var yield = pocket.yieldAt(pocket.closedDate());
                if (pocket.getCurrency().equalsIgnoreCase(baseCurrency)) {
                    copCash = copCash.add(yield);
                    cashValue = cashValue.add(yield);
                } else {
                    usdCash = usdCash.add(yield);
                    if (!fxLoaded) {
                        fx = fxAtDate.apply(date);
                        fxLoaded = true;
                    }
                    if (fx == null) {
                        complete = false;
                    } else {
                        cashValue = cashValue.add(yield.multiply(fx.getClose()));
                    }
                }
                continue;
            }
            var yield = pocket.yieldAt(date);
            if (pocket.getCurrency().equalsIgnoreCase(baseCurrency)) {
                asset = asset.add(yield);
            } else {
                if (!fxLoaded) {
                    fx = fxAtDate.apply(date);
                    fxLoaded = true;
                }
                if (fx == null) {
                    complete = false;
                } else {
                    asset = asset.add(yield.multiply(fx.getClose()));
                }
            }
        }
        return new Accrual(
                round(asset),
                round(copCash),
                usdCash,
                round(cashValue),
                round(asset.add(cashValue)),
                complete);
    }

    private static BigDecimal round(BigDecimal value) {
        return value.setScale(MONEY_SCALE, RoundingMode.HALF_UP);
    }
}
