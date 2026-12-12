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
     * @param assetValue rendimiento aún dentro del bolsillo (activo o vencido)
     * @param cashValue rendimiento ya cerrado y convertido en efectivo
     * @param totalYield suma de ambos; es el ingreso acumulado para el informe
     * @param complete false si falta la tasa USD/COP de alguna conversión
     */
    public record Accrual(BigDecimal assetValue, BigDecimal cashValue, BigDecimal totalYield, boolean complete) {
    }

    public static Accrual accrue(
            List<PortfolioPocket> pockets,
            LocalDate date,
            Function<LocalDate, MarketPriceDaily> fxAtDate,
            String baseCurrency) {
        var asset = BigDecimal.ZERO;
        var cash = BigDecimal.ZERO;
        var complete = true;
        for (var pocket : pockets) {
            if (date.isBefore(pocket.getStartDate())) {
                continue;
            }
            if (pocket.isClosed() && !date.isBefore(pocket.getClosedAt().toLocalDate())) {
                var converted = convert(pocket.yieldAt(pocket.getClosedAt().toLocalDate()),
                        pocket, pocket.getClosedAt().toLocalDate(), fxAtDate, baseCurrency);
                if (converted == null) {
                    complete = false;
                } else {
                    cash = cash.add(converted);
                }
                continue;
            }
            var converted = convert(pocket.yieldAt(date), pocket, date, fxAtDate, baseCurrency);
            if (converted == null) {
                complete = false;
            } else {
                asset = asset.add(converted);
            }
        }
        return new Accrual(round(asset), round(cash), round(asset.add(cash)), complete);
    }

    private static BigDecimal convert(
            BigDecimal amount,
            PortfolioPocket pocket,
            LocalDate date,
            Function<LocalDate, MarketPriceDaily> fxAtDate,
            String baseCurrency) {
        if (amount.signum() == 0) {
            return BigDecimal.ZERO;
        }
        if (pocket.getCurrency().equalsIgnoreCase(baseCurrency)) {
            return amount;
        }
        var fx = fxAtDate.apply(date);
        return fx == null ? null : amount.multiply(fx.getClose());
    }

    private static BigDecimal round(BigDecimal value) {
        return value.setScale(MONEY_SCALE, RoundingMode.HALF_UP);
    }
}
