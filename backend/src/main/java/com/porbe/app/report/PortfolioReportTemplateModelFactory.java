package com.porbe.app.report;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Component;

/** Formatea los datos calculados y prepara las coordenadas consumidas por Thymeleaf. */
@Component
public class PortfolioReportTemplateModelFactory {

    private static final Locale SPANISH = Locale.forLanguageTag("es-CO");
    private static final DateTimeFormatter PERIOD_DATE = DateTimeFormatter.ofPattern("d MMM yyyy", SPANISH);
    private static final DateTimeFormatter CHART_DATE = DateTimeFormatter.ofPattern("dd MMM yy", SPANISH);
    private static final BigDecimal ONE_MILLION = new BigDecimal("1000000");
    private static final BigDecimal ONE_THOUSAND = new BigDecimal("1000");
    private static final int RATE_SCALE = 8;
    private static final double CHART_RIGHT = 790d;
    private static final double CHART_LEFT = 100d;
    private static final double CHART_TOP = 10d;
    private static final double CHART_BOTTOM = 210d;
    private static final String[] CHART_COLORS = {
        "#6f5bd3", "#268bd2", "#2d896c", "#e76f51", "#d3a52f", "#9b4dca", "#0f9d8a", "#d1495b"
    };

    public PortfolioReportTemplateModel create(PortfolioReportData data) {
        return create(data, null);
    }

    /** Permite incluir una nota preparada sin hacerla obligatoria en los informes normales. */
    public PortfolioReportTemplateModel create(
            PortfolioReportData data,
            PortfolioReportTemplateModel.Note note) {
        var periodTone = tone(data.periodGain());
        var periodDividends = data.periodDividends() == null ? BigDecimal.ZERO : data.periodDividends();
        var priceContribution = data.priceContribution() == null
                ? data.periodGain().subtract(periodDividends)
                : data.priceContribution();
        return new PortfolioReportTemplateModel(
                data.portfolioName().toUpperCase(SPANISH),
                capitalize(data.from().format(PERIOD_DATE)) + " - " + capitalize(data.to().format(PERIOD_DATE)),
                data.valuationComplete() ? "DATOS AL DÍA" : "REVISAR DATOS",
                data.valuationComplete() ? "positive" : "negative",
                signedMoney(data.periodGain(), data.baseCurrency()),
                signedPercent(data.periodReturn()),
                periodTone,
                impactAsset(data.bestPeriodImpact(), true),
                impactAsset(data.worstPeriodImpact(), false),
                compactMoney(data.accumulatedDividends()),
                signedCompactMoney(data.accumulatedGain()),
                percent(data.timeWeightedReturn()),
                compactMoney(data.netContributions()),
                chart(data.chart()),
                performance(data.gainsByAsset(), true),
                performance(data.dividendsByAsset(), false),
                breakdowns(data.assetAllocation()),
                data.movementCount(),
                data.movements().stream().map(this::movement).toList(),
                note,
                valuationMessage(data),
                data.valuationComplete() ? "neutral" : "negative",
                pockets(data),
                signedCompactMoney(priceContribution),
                tone(priceContribution),
                signedCompactMoney(periodDividends),
                tone(periodDividends),
                compactMoney(data.portfolioValue()),
                data.timeWeightedReturn() == null ? "neutral" : tone(data.timeWeightedReturn()),
                tone(data.accumulatedGain()),
                tone(data.accumulatedDividends()));
    }

    private PortfolioReportTemplateModel.Pockets pockets(PortfolioReportData data) {
        var pocketYield = data.pocketYield();
        if (pocketYield == null || pocketYield.groups().isEmpty()) {
            return new PortfolioReportTemplateModel.Pockets(
                    false, "", "neutral", "", "neutral", List.of(), "", "", "", 0, 0, "", "", "", "", false);
        }
        var items = pocketYield.groups().stream()
                .map(group -> new PortfolioReportTemplateModel.Pocket(
                        group.name(),
                        pocketDetail(group),
                        group.currency(),
                        formatMoney(group.invested(), "COP"),
                        formatMoney(group.value(), "COP"),
                        percent(group.localReturn()),
                        group.currencyEffect() == null ? "—" : percent(group.currencyEffect()),
                        percent(group.baseReturn()),
                        group.baseReturn() != null && group.baseReturn().signum() < 0 ? "negative" : "positive"))
                .toList();
        var totalInvested = pocketYield.groups().stream().map(PortfolioReportPocketYield.Group::invested)
                .filter(java.util.Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
        var totalValue = pocketYield.groups().stream().map(PortfolioReportPocketYield.Group::value)
                .filter(java.util.Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
        var maximum = totalInvested.max(totalValue).max(BigDecimal.ONE);
        var startY = 215 - totalInvested.divide(maximum, RATE_SCALE, RoundingMode.HALF_UP).doubleValue() * 137;
        var endY = 215 - totalValue.divide(maximum, RATE_SCALE, RoundingMode.HALF_UP).doubleValue() * 137;
        var points = svgPoint(25, startY) + " " + svgPoint(915, endY);
        var month = DateTimeFormatter.ofPattern("MMMM", SPANISH);
        var startDate = pocketYield.groups().stream()
                .flatMap(group -> group.items().stream())
                .map(PortfolioReportPocketYield.Item::startDate)
                .min(java.time.LocalDate::compareTo)
                .orElse(data.from());
        return new PortfolioReportTemplateModel.Pockets(
                true,
                signedMoney(pocketYield.result(), "COP"),
                pocketYield.result() != null && pocketYield.result().signum() < 0 ? "negative" : "positive",
                percent(pocketYield.baseReturn()),
                pocketYield.baseReturn() != null && pocketYield.baseReturn().signum() < 0 ? "negative" : "positive",
                items,
                pocketYield.groups().size() == 1 ? pocketYield.groups().getFirst().name() : "Tu ahorro",
                points,
                svgPoint(25, 215) + " " + points + " " + svgPoint(915, 215),
                startY,
                endY,
                compactMoney(totalInvested) + " pusiste",
                compactMoney(totalValue) + " hoy",
                startDate.format(month),
                data.valuationDate().format(month),
                pocketYield.groups().stream().anyMatch(group -> group.currencyEffect() != null));
    }

    private String pocketDetail(PortfolioReportPocketYield.Group group) {
        var chain = group.items().stream()
                .map(item -> item.startDate().format(PERIOD_DATE) + " → " + item.endDate().format(PERIOD_DATE)
                        + " · " + percent(item.localReturn()))
                .collect(java.util.stream.Collectors.joining("  |  "));
        var count = group.items().size();
        var label = count == 1 ? "1 bolsillo" : count + " tramos";
        return label + " · " + chain;
    }

    private List<PortfolioReportTemplateModel.Performance> performance(
            List<PortfolioReportAssetValue> values,
            boolean signed) {
        var maximum = values.stream()
                .map(value -> value.amount().abs())
                .max(BigDecimal::compareTo)
                .orElse(BigDecimal.ONE)
                .max(BigDecimal.ONE);
        return java.util.stream.IntStream.range(0, values.size())
                .mapToObj(index -> {
                    var value = values.get(index);
                    var width = value.amount().abs()
                            .divide(maximum, RATE_SCALE, RoundingMode.HALF_UP)
                            .multiply(BigDecimal.valueOf(100))
                            .max(BigDecimal.valueOf(3));
                    return new PortfolioReportTemplateModel.Performance(
                            value.name() == null || value.name().isBlank() ? value.ticker() : value.name(),
                            signed ? signedCompactMoney(value.amount()) : compactMoney(value.amount()),
                            String.format(Locale.ROOT, "%.2f%%", width.doubleValue()),
                            signed ? tone(value.amount()) : "",
                            CHART_COLORS[index % CHART_COLORS.length]);
                })
                .toList();
    }

    private PortfolioReportTemplateModel.Asset impactAsset(
            PortfolioReportAssetHighlight asset,
            boolean positive) {
        if (asset == null) {
            return new PortfolioReportTemplateModel.Asset(
                    false,
                    "-",
                    positive ? "Todavía no hay una acción destacada" : "Ninguna acción redujo el resultado",
                    positive ? "Sin aumento registrado" : "Buena señal para este periodo",
                    positive ? "neutral" : "positive",
                    positive ? "-" : "✓",
                    null);
        }
        return new PortfolioReportTemplateModel.Asset(
                true,
                asset.ticker(),
                asset.name() == null || asset.name().isBlank() ? asset.ticker() : asset.name(),
                (positive ? "+ " : "- ") + compactMoney(asset.amount().abs()),
                positive ? "positive" : "negative",
                initials(asset.ticker()),
                iconDataUri(asset.icon()));
    }

    List<PortfolioReportTemplateModel.Breakdown> breakdowns(
            List<PortfolioReportAllocation> allocations) {
        var result = new ArrayList<PortfolioReportTemplateModel.Breakdown>();
        double offset = 0;
        for (var index = 0; index < allocations.size(); index++) {
            var allocation = allocations.get(index);
            var rate = allocation.rate().max(BigDecimal.ZERO).doubleValue();
            var percentage = allocation.rate().multiply(BigDecimal.valueOf(100));
            var angle = Math.toRadians(-90 + (offset + rate / 2) * 360);
            result.add(new PortfolioReportTemplateModel.Breakdown(
                    allocation.key(),
                    allocation.name(),
                    new DecimalFormat("0.#", DecimalFormatSymbols.getInstance(SPANISH)).format(percentage) + "%",
                    String.format(Locale.ROOT, "%.4f%%", rate * 100),
                    CHART_COLORS[index % CHART_COLORS.length],
                    String.format(Locale.ROOT, "%.4f %.4f", rate * 100, (1 - rate) * 100),
                    String.format(Locale.ROOT, "%.4f", -offset * 100),
                    120 + 82 * Math.cos(angle),
                    120 + 82 * Math.sin(angle)));
            offset += rate;
        }
        return List.copyOf(result);
    }

    private PortfolioReportTemplateModel.Movement movement(PortfolioReportMovement movement) {
        var ticker = movement.ticker();
        var title = capitalize(movement.type()) + (ticker == null ? "" : " · " + ticker);
        var detail = movement.quantity() == null
                ? compactMoney(movement.totalAmount())
                : formatQuantity(movement.quantity()) + (movement.type().toLowerCase(SPANISH).endsWith("usd") ? " USD · " : " acciones · ") + compactMoney(movement.totalAmount()) + " " + movement.currency();
        return new PortfolioReportTemplateModel.Movement(
                movement.type(),
                ticker,
                title,
                detail,
                movementTone(movement.type()),
                ticker == null ? null : initials(ticker),
                iconDataUri(movement.icon()));
    }

    /** Escala ambas series sobre el mismo máximo y devuelve polilíneas SVG deterministas. */
    private PortfolioReportTemplateModel.Chart chart(List<PortfolioReportChartPoint> points) {
        if (points.isEmpty()) {
            return new PortfolioReportTemplateModel.Chart(
                    true, "", "", "", "", "", null, null, List.of());
        }
        var maximum = points.stream()
                .flatMap(point -> java.util.stream.Stream.of(point.portfolioValue(), point.netContributions()))
                .max(BigDecimal::compareTo)
                .orElse(BigDecimal.ONE)
                .max(BigDecimal.ONE);
        var portfolioPoints = new ArrayList<String>();
        var contributionPoints = new ArrayList<String>();
        for (var index = 0; index < points.size(); index++) {
            var point = points.get(index);
            var x = points.size() == 1
                    ? (CHART_LEFT + CHART_RIGHT) / 2
                    : CHART_LEFT + (CHART_RIGHT - CHART_LEFT) * index / (points.size() - 1d);
            portfolioPoints.add(svgPoint(x, coordinate(point.portfolioValue(), maximum)));
            contributionPoints.add(svgPoint(x, coordinate(point.netContributions(), maximum)));
        }
        var portfolioLine = String.join(" ", portfolioPoints);
        var area = svgPoint(CHART_LEFT, CHART_BOTTOM) + " " + portfolioLine + " "
                + svgPoint(CHART_RIGHT, CHART_BOTTOM);
        var gridLines = new ArrayList<PortfolioReportTemplateModel.GridLine>();
        for (var index = 0; index <= 4; index++) {
            var y = CHART_TOP + (CHART_BOTTOM - CHART_TOP) * index / 4d;
            var value = maximum.multiply(BigDecimal.valueOf(4 - index))
                    .divide(BigDecimal.valueOf(4), 2, RoundingMode.HALF_UP);
            gridLines.add(new PortfolioReportTemplateModel.GridLine(y, compactMoney(value)));
        }
        var last = points.getLast();
        var portfolioY = coordinate(last.portfolioValue(), maximum);
        var contributionY = coordinate(last.netContributions(), maximum);
        var portfolioLabelY = portfolioY;
        var contributionLabelY = contributionY;
        if (Math.abs(portfolioY - contributionY) < 18) {
            var portfolioAbove = last.portfolioValue().compareTo(last.netContributions()) >= 0;
            portfolioLabelY += portfolioAbove ? -9 : 9;
            contributionLabelY += portfolioAbove ? 9 : -9;
        }
        return new PortfolioReportTemplateModel.Chart(
                false,
                portfolioLine,
                String.join(" ", contributionPoints),
                area,
                points.getFirst().date().format(CHART_DATE),
                points.getLast().date().format(CHART_DATE),
                endLabel(portfolioY, portfolioLabelY, last.portfolioValue()),
                endLabel(contributionY, contributionLabelY, last.netContributions()),
                List.copyOf(gridLines));
    }

    private PortfolioReportTemplateModel.EndLabel endLabel(
            double pointY,
            double labelY,
            BigDecimal value) {
        return new PortfolioReportTemplateModel.EndLabel(
                CHART_RIGHT,
                pointY,
                CHART_RIGHT + 14,
                Math.max(CHART_TOP + 6, Math.min(CHART_BOTTOM - 4, labelY)),
                compactMoney(value));
    }

    private double coordinate(BigDecimal value, BigDecimal maximum) {
        var normalized = value.max(BigDecimal.ZERO)
                .divide(maximum, 8, RoundingMode.HALF_UP)
                .doubleValue();
        return CHART_BOTTOM - normalized * (CHART_BOTTOM - CHART_TOP);
    }

    private String svgPoint(double x, double y) {
        return String.format(Locale.ROOT, "%.2f,%.2f", x, y);
    }

    private String valuationMessage(PortfolioReportData data) {
        if (data.valuationComplete()) {
            return "Rendimiento entre cierres del " + data.baselineDate().format(PERIOD_DATE)
                    + " al " + data.valuationDate().format(PERIOD_DATE);
        }
        if (data.unpricedPositions() == 0 && data.provisionalPrices() == 0) {
            return "Hay precios históricos o movimientos que necesitan revisión antes de completar el informe";
        }
        return "Faltan precios para " + data.unpricedPositions() + " activos y "
                + data.provisionalPrices() + " precios todavía son aproximados";
    }

    private String signedMoney(BigDecimal value, String currency) {
        return (value.signum() > 0 ? "+" : value.signum() < 0 ? "-" : "")
                + formatMoney(value.abs(), currency);
    }

    private String formatMoney(BigDecimal value, String currency) {
        var formatted = new DecimalFormat("#,##0", DecimalFormatSymbols.getInstance(SPANISH)).format(value);
        return "COP".equals(currency) ? "$ " + formatted : currency + " " + formatted;
    }

    private String compactMoney(BigDecimal value) {
        var safeValue = value == null ? BigDecimal.ZERO : value;
        var absolute = safeValue.abs();
        var divisor = absolute.compareTo(ONE_MILLION) >= 0
                ? ONE_MILLION
                : absolute.compareTo(ONE_THOUSAND) >= 0 ? ONE_THOUSAND : BigDecimal.ONE;
        var suffix = divisor.equals(ONE_MILLION) ? " M" : divisor.compareTo(BigDecimal.ONE) > 0 ? " mil" : "";
        var amount = safeValue.divide(divisor, 1, RoundingMode.HALF_UP);
        return "$ " + new DecimalFormat("#,##0.#", DecimalFormatSymbols.getInstance(SPANISH)).format(amount)
                + suffix;
    }

    private String signedCompactMoney(BigDecimal value) {
        return (value.signum() > 0 ? "+" : value.signum() < 0 ? "-" : "")
                + compactMoney(value.abs());
    }

    private String percent(BigDecimal value) {
        if (value == null) {
            return "N/D";
        }
        return new DecimalFormat("0.00", DecimalFormatSymbols.getInstance(SPANISH))
                .format(value.multiply(BigDecimal.valueOf(100))) + "%";
    }

    private String signedPercent(BigDecimal value) {
        return (value != null && value.signum() > 0 ? "+" : "") + percent(value);
    }

    private String formatQuantity(BigDecimal value) {
        return new DecimalFormat("#,##0.##", DecimalFormatSymbols.getInstance(SPANISH)).format(value);
    }

    private String movementTone(String type) {
        return switch (type.toLowerCase(SPANISH)) {
            case "compra", "depósito" -> "positive";
            case "venta", "retiro" -> "negative";
            default -> "accent";
        };
    }

    private String tone(BigDecimal value) {
        return value != null && value.signum() < 0 ? "negative" : "positive";
    }

    private String initials(String ticker) {
        var clean = ticker.replace(".CL", "").replaceAll("[^A-Za-z0-9]", "");
        if (clean.isBlank()) {
            return "-";
        }
        return clean.substring(0, Math.min(2, clean.length())).toUpperCase(SPANISH);
    }

    private String iconDataUri(byte[] icon) {
        if (icon == null || icon.length == 0) {
            return null;
        }
        var mime = icon.length >= 2 && (icon[0] & 0xff) == 0xff && (icon[1] & 0xff) == 0xd8
                ? "image/jpeg"
                : "image/png";
        return "data:" + mime + ";base64," + Base64.getEncoder().encodeToString(icon);
    }

    private String capitalize(String value) {
        return value == null || value.isBlank()
                ? value
                : value.substring(0, 1).toUpperCase(SPANISH) + value.substring(1);
    }
}
