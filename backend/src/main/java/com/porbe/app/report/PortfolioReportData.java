package com.porbe.app.report;

import com.porbe.app.pocket.PortfolioPocketPerformance;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;

/** Datos financieros normalizados que alimentan todos los formatos del informe. */
public record PortfolioReportData(
        String portfolioName,
        LocalDate from,
        LocalDate to,
        LocalDate baselineDate,
        LocalDate valuationDate,
        String baseCurrency,
        BigDecimal periodGain,
        BigDecimal periodReturn,
        AssetHighlight bestPeriodImpact,
        AssetHighlight worstPeriodImpact,
        BigDecimal accumulatedDividends,
        BigDecimal accumulatedGain,
        BigDecimal timeWeightedReturn,
        BigDecimal netContributions,
        BigDecimal cashBalance,
        BigDecimal portfolioValue,
        int movementCount,
        List<Movement> movements,
        List<ChartPoint> chart,
        List<AssetValue> gainsByAsset,
        List<AssetValue> dividendsByAsset,
        List<Allocation> assetAllocation,
        boolean valuationComplete,
        int provisionalPrices,
        int unpricedPositions,
        PocketYield pocketYield,
        List<Allocation> pocketAllocations,
        BigDecimal periodDividends,
        BigDecimal priceContribution) {

    /** Compatibilidad para datos de prueba anteriores: sin desglose, todo el resultado es por precio/valorización. */
    public PortfolioReportData(
            String portfolioName,
            LocalDate from,
            LocalDate to,
            LocalDate baselineDate,
            LocalDate valuationDate,
            String baseCurrency,
            BigDecimal periodGain,
            BigDecimal periodReturn,
            AssetHighlight bestPeriodImpact,
            AssetHighlight worstPeriodImpact,
            BigDecimal accumulatedDividends,
            BigDecimal accumulatedGain,
            BigDecimal timeWeightedReturn,
            BigDecimal netContributions,
            BigDecimal cashBalance,
            BigDecimal portfolioValue,
            int movementCount,
            List<Movement> movements,
            List<ChartPoint> chart,
            List<AssetValue> gainsByAsset,
            List<AssetValue> dividendsByAsset,
            List<Allocation> assetAllocation,
            boolean valuationComplete,
            int provisionalPrices,
            int unpricedPositions,
            PocketYield pocketYield,
            List<Allocation> pocketAllocations) {
        this(portfolioName, from, to, baselineDate, valuationDate, baseCurrency, periodGain, periodReturn,
                bestPeriodImpact, worstPeriodImpact, accumulatedDividends, accumulatedGain, timeWeightedReturn,
                netContributions, cashBalance, portfolioValue, movementCount, movements, chart, gainsByAsset,
                dividendsByAsset, assetAllocation, valuationComplete, provisionalPrices, unpricedPositions,
                pocketYield, pocketAllocations, BigDecimal.ZERO, periodGain);
    }

    /** Acción que más sumó o restó al resultado del periodo, con el monto de su aporte. */
    public record AssetHighlight(String ticker, String name, BigDecimal amount, byte[] icon) {
    }

    /** Monto acumulado asociado a una acción dentro del informe. */
    public record AssetValue(String ticker, String name, BigDecimal amount) {
    }

    /** Participación de una acción o grupo de bolsillos dentro del valor invertido. */
    public record Allocation(String key, String name, BigDecimal rate, byte[] icon) {

        Allocation withRate(BigDecimal newRate) {
            return new Allocation(key, name, newRate.setScale(8, RoundingMode.HALF_UP), icon);
        }
    }

    /** Punto semanal usado para comparar valor del portafolio y aportes netos. */
    public record ChartPoint(LocalDate date, BigDecimal portfolioValue, BigDecimal netContributions) {
    }

    /** Movimiento resumido que se incluye en la composición visual. */
    public record Movement(LocalDate date, String type, String ticker, String name, BigDecimal quantity,
            BigDecimal totalAmount, byte[] icon, String currency) {

        public Movement(LocalDate date, String type, String ticker, String name, BigDecimal quantity,
                BigDecimal totalAmount, byte[] icon) {
            this(date, type, ticker, name, quantity, totalAmount, icon, "COP");
        }
    }

    /**
     * Rendimiento de los bolsillos agrupado por moneda ("Dólares", "Ahorros en pesos"): cada grupo
     * entra en el informe como un activo más y conserva su cadena de renovaciones en {@code rows}.
     *
     * @param result ganancia total en moneda base
     * @param baseReturn rentabilidad real ponderada por capital; null si no hay capital
     */
    public record PocketYield(BigDecimal result, BigDecimal baseReturn, List<PortfolioPocketPerformance.Group> groups) {
    }
}
