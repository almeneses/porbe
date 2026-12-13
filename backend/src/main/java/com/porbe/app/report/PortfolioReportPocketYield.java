package com.porbe.app.report;

import java.math.BigDecimal;
import java.util.List;

/**
 * Rendimiento de los bolsillos como activos: el de su moneda y el que resulta de sumar el
 * efecto del tipo de cambio, para mostrar la rentabilidad real en pesos.
 *
 * @param result ganancia en moneda base (capital incluido el efecto del dólar)
 * @param baseReturn rentabilidad real ponderada por capital; null si no hay capital
 * @param items detalle por bolsillo
 */
public record PortfolioReportPocketYield(
        BigDecimal result,
        BigDecimal baseReturn,
        List<Item> items) {

    /**
     * @param invested capital en moneda base al abrir el bolsillo
     * @param value valor hoy en moneda base, capital más rendimiento
     * @param localReturn tasa del bolsillo en su moneda
     * @param baseReturn rentabilidad real en moneda base (bolsillo + tipo de cambio)
     * @param currencyEffect aporte del tipo de cambio; null cuando la moneda coincide con la base
     */
    public record Item(
            String name,
            String currency,
            BigDecimal invested,
            BigDecimal value,
            BigDecimal result,
            BigDecimal localReturn,
            BigDecimal baseReturn,
            BigDecimal currencyEffect,
            boolean open) {
    }
}
