package com.porbe.app.report;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Datos financieros normalizados que alimentan todos los formatos del informe. */
public record PortfolioReportData(
        Long portfolioId,
        String portfolioName,
        LocalDate from,
        LocalDate to,
        LocalDate baselineDate,
        LocalDate valuationDate,
        String baseCurrency,
        BigDecimal periodGain,
        BigDecimal periodReturn,
        PortfolioReportAssetHighlight bestPeriodImpact,
        PortfolioReportAssetHighlight worstPeriodImpact,
        BigDecimal accumulatedDividends,
        BigDecimal accumulatedGain,
        BigDecimal accumulatedReturn,
        BigDecimal timeWeightedReturn,
        BigDecimal netContributions,
        BigDecimal cashBalance,
        BigDecimal portfolioValue,
        int movementCount,
        List<PortfolioReportMovement> movements,
        List<PortfolioReportChartPoint> chart,
        List<PortfolioReportAssetValue> gainsByAsset,
        List<PortfolioReportAssetValue> dividendsByAsset,
        List<PortfolioReportAllocation> assetAllocation,
        List<PortfolioReportAllocation> sectorAllocation,
        boolean valuationComplete,
        int provisionalPrices,
        int unpricedPositions,
        PortfolioReportPocketYield pocketYield,
        List<PortfolioReportAllocation> pocketAllocations,
        BigDecimal periodDividends,
        BigDecimal priceContribution) {

    /** Compatibilidad para datos de prueba anteriores: sin desglose, todo el resultado es por precio/valorización. */
    public PortfolioReportData(
            Long portfolioId,
            String portfolioName,
            java.time.LocalDate from,
            java.time.LocalDate to,
            java.time.LocalDate baselineDate,
            java.time.LocalDate valuationDate,
            String baseCurrency,
            BigDecimal periodGain,
            BigDecimal periodReturn,
            PortfolioReportAssetHighlight bestPeriodImpact,
            PortfolioReportAssetHighlight worstPeriodImpact,
            BigDecimal accumulatedDividends,
            BigDecimal accumulatedGain,
            BigDecimal accumulatedReturn,
            BigDecimal timeWeightedReturn,
            BigDecimal netContributions,
            BigDecimal cashBalance,
            BigDecimal portfolioValue,
            int movementCount,
            List<PortfolioReportMovement> movements,
            List<PortfolioReportChartPoint> chart,
            List<PortfolioReportAssetValue> gainsByAsset,
            List<PortfolioReportAssetValue> dividendsByAsset,
            List<PortfolioReportAllocation> assetAllocation,
            List<PortfolioReportAllocation> sectorAllocation,
            boolean valuationComplete,
            int provisionalPrices,
            int unpricedPositions,
            PortfolioReportPocketYield pocketYield,
            List<PortfolioReportAllocation> pocketAllocations) {
        this(portfolioId, portfolioName, from, to, baselineDate, valuationDate, baseCurrency,
                periodGain, periodReturn, bestPeriodImpact, worstPeriodImpact, accumulatedDividends,
                accumulatedGain, accumulatedReturn, timeWeightedReturn, netContributions, cashBalance,
                portfolioValue, movementCount, movements, chart, gainsByAsset, dividendsByAsset,
                assetAllocation, sectorAllocation, valuationComplete, provisionalPrices, unpricedPositions,
                pocketYield, pocketAllocations, BigDecimal.ZERO, periodGain);
    }
}
