package com.porbe.app.report;

import java.util.List;

/** Modelo de presentación desacoplado de los cálculos financieros del informe. */
public record PortfolioReportTemplateModel(
        String portfolioName,
        String period,
        String statusLabel,
        String statusTone,
        String periodGain,
        String periodReturn,
        String periodTone,
        Asset bestImpact,
        Asset worstImpact,
        String accumulatedDividends,
        String accumulatedGain,
        String totalPerformance,
        String netContributions,
        Chart historicalChart,
        List<Performance> gainsByAsset,
        List<Performance> dividendsByAsset,
        List<Breakdown> assetAllocation,
        int movementCount,
        List<Movement> movements,
        Note note,
        String valuationMessage,
        String valuationTone,
        Pockets pockets,
        String priceContribution,
        String priceContributionTone,
        String periodDividends,
        String periodDividendsTone,
        String portfolioValue,
        String totalPerformanceTone,
        String accumulatedGainTone,
        String accumulatedDividendsTone) {

    /**
     * Rentabilidad de los bolsillos vista como un activo más: tasa en su moneda y efecto del
     * tipo de cambio.
     *
     * @param available false cuando no hay bolsillos abiertos o cerrados con datos
     */
    public record Pockets(
            boolean available,
            String result,
            String resultTone,
            String baseReturn,
            String baseReturnTone,
            List<Pocket> items,
            String chartLabel,
            String chartPoints,
            String chartArea,
            double chartStartY,
            double chartEndY,
            String chartStartLabel,
            String chartEndLabel,
            String chartStartDateLabel,
            String chartEndDateLabel,
            boolean includesCurrencyEffect) {
    }

    /**
     * @param detail cadena de renovaciones, p. ej. "2 renovaciones · 3 sep → 7 dic · 8,00 %"
     * @param currencyEffect aporte del tipo de cambio; "—" cuando la moneda coincide con la base
     */
    public record Pocket(
            String name,
            String detail,
            String currency,
            String invested,
            String value,
            String localReturn,
            String currencyEffect,
            String baseReturn,
            String tone) {
    }

    /** Activo preparado para un bloque destacado y su avatar opcional. */
    public record Asset(
            boolean available,
            String ticker,
            String name,
            String result,
            String tone,
            String initials,
            String iconDataUri) {
    }

    /** Serie SVG ya escalada para que la plantilla no contenga lógica matemática. */
    public record Chart(
            boolean empty,
            String portfolioPoints,
            String contributionPoints,
            String areaPoints,
            String firstDate,
            String lastDate,
            EndLabel portfolioEnd,
            EndLabel contributionEnd,
            List<GridLine> gridLines) {
    }

    /** Valor rotulado al final de una serie del gráfico. */
    public record EndLabel(
            double pointX,
            double pointY,
            double labelX,
            double labelY,
            String value) {
    }

    /** Etiqueta y posición vertical de una guía del gráfico. */
    public record GridLine(
            double y,
            String label) {
    }

    /** Fila legible que explica cuánto representa una acción o sector. */
    public record Breakdown(
            String key,
            String name,
            String percentage,
            String width,
            String color,
            String donutDash,
            String donutOffset,
            double donutLabelX,
            double donutLabelY) {
    }

    /** Barra proporcional para comparar montos acumulados entre acciones. */
    public record Performance(
            String name,
            String amount,
            String width,
            String tone,
            String color) {
    }

    /** Movimiento breve mostrado al final del resumen. */
    public record Movement(
            String type,
            String ticker,
            String title,
            String detail,
            String tone,
            String initials,
            String iconDataUri) {
    }

    /** Fuente de información utilizada en el comentario. */
    public record Source(
            String title,
            String url) {
    }

    /** Comentario opcional que traduce el resultado del periodo a palabras sencillas. */
    public record Note(
            String title,
            String body,
            List<String> actions,
            List<Source> sources) {
    }
}
