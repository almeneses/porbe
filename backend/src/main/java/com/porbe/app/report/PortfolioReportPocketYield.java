package com.porbe.app.report;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Rendimiento de los bolsillos agrupado por moneda: cada grupo entra en el informe como un
 * activo más, con su tasa en la moneda original y el efecto del tipo de cambio.
 *
 * @param result ganancia total en moneda base
 * @param baseReturn rentabilidad real ponderada por capital; null si no hay capital
 * @param groups un grupo por moneda ("Dólares", "Ahorros en pesos")
 */
public record PortfolioReportPocketYield(
        BigDecimal result,
        BigDecimal baseReturn,
        List<Group> groups) {

    /**
     * @param income rendimiento en moneda base sin el efecto del tipo de cambio
     * @param currencyEffect aporte del tipo de cambio; null cuando la moneda coincide con la base
     * @param items renovaciones del mismo dinero, para leer la cadena de tasas
     */
    public record Group(
            String name,
            String currency,
            BigDecimal invested,
            BigDecimal value,
            BigDecimal result,
            BigDecimal income,
            BigDecimal localReturn,
            BigDecimal baseReturn,
            BigDecimal currencyEffect,
            List<Item> items) {
    }

    /**
     * @param localReturn tasa de esa renovación en su moneda
     * @param open true si todavía está devengando
     */
    public record Item(
            LocalDate startDate,
            LocalDate endDate,
            BigDecimal localReturn,
            boolean open) {
    }
}
