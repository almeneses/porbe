package com.porbe.app.report;

import com.porbe.app.pocket.PortfolioPocketPerformance;
import com.porbe.app.report.PortfolioReportData.Movement;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * Presentación del informe: la plantilla de Thymeleaf lee {@link PortfolioReportData} y usa esta
 * clase (variable {@code fmt}) para cifras, fechas y tonos, y para la geometría ya escalada de los
 * gráficos, de modo que la plantilla no contenga lógica matemática.
 */
public class PortfolioReportTemplateModel {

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

    public String upper(String value) {
        return value.toUpperCase(SPANISH);
    }

    public String period(LocalDate from, LocalDate to) {
        return capitalize(from.format(PERIOD_DATE)) + " - " + capitalize(to.format(PERIOD_DATE));
    }

    /** Activo destacado del periodo o, si no existe, el mensaje que ocupa su bloque. */
    public Asset impact(PortfolioReportData.AssetHighlight asset, boolean positive) {
        if (asset == null) {
            return new Asset(
                    false,
                    positive ? "Todavía no hay una acción destacada" : "Ninguna acción redujo el resultado",
                    positive ? "Sin aumento registrado" : "Buena señal para este periodo",
                    positive ? "neutral" : "positive",
                    positive ? "-" : "✓",
                    null);
        }
        return new Asset(
                true,
                asset.name() == null || asset.name().isBlank() ? asset.ticker() : asset.name(),
                (positive ? "+ " : "- ") + compactMoney(asset.amount().abs()),
                positive ? "positive" : "negative",
                initials(asset.ticker()),
                icon(asset.icon()));
    }

    /** Barras proporcionales para comparar montos acumulados entre activos. */
    public List<Performance> performance(List<PortfolioReportData.AssetValue> values, boolean signed) {
        var maximum = values.stream()
                .map(value -> value.amount().abs())
                .max(BigDecimal::compareTo)
                .orElse(BigDecimal.ONE)
                .max(BigDecimal.ONE);
        return IntStream.range(0, values.size())
                .mapToObj(index -> {
                    var value = values.get(index);
                    var width = value.amount().abs()
                            .divide(maximum, RATE_SCALE, RoundingMode.HALF_UP)
                            .multiply(BigDecimal.valueOf(100))
                            .max(BigDecimal.valueOf(3));
                    return new Performance(
                            value.name() == null || value.name().isBlank() ? value.ticker() : value.name(),
                            signed ? signed(compactMoney(value.amount().abs()), value.amount()) : compactMoney(value.amount()),
                            String.format(Locale.ROOT, "%.2f%%", width.doubleValue()),
                            signed ? tone(value.amount()) : "",
                            CHART_COLORS[index % CHART_COLORS.length]);
                })
                .toList();
    }

    /** Porciones de la dona: trazo, desplazamiento y posición de la etiqueta de cada activo. */
    public List<Breakdown> breakdowns(List<PortfolioReportData.Allocation> allocations) {
        var result = new ArrayList<Breakdown>();
        double offset = 0;
        for (var index = 0; index < allocations.size(); index++) {
            var allocation = allocations.get(index);
            var rate = allocation.rate().max(BigDecimal.ZERO).doubleValue();
            var percentage = allocation.rate().multiply(BigDecimal.valueOf(100));
            var angle = Math.toRadians(-90 + (offset + rate / 2) * 360);
            result.add(new Breakdown(
                    allocation.key(),
                    allocation.name(),
                    decimal("0.#", percentage) + "%",
                    String.format(Locale.ROOT, "%.4f%%", rate * 100),
                    "OTROS".equals(allocation.key()) ? "#95a5a6" : CHART_COLORS[index % CHART_COLORS.length],
                    String.format(Locale.ROOT, "%.4f %.4f", rate * 100, (1 - rate) * 100),
                    String.format(Locale.ROOT, "%.4f", -offset * 100),
                    120 + 82 * Math.cos(angle),
                    120 + 82 * Math.sin(angle)));
            offset += rate;
        }
        return List.copyOf(result);
    }

    /** Escala ambas series sobre el mismo máximo y devuelve polilíneas SVG deterministas. */
    public Chart chart(List<PortfolioReportData.ChartPoint> points) {
        if (points.isEmpty()) {
            return new Chart(true, "", "", "", "", "", null, null, List.of());
        }
        var maximum = points.stream()
                .flatMap(point -> Stream.of(point.portfolioValue(), point.netContributions()))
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
        var area = svgPoint(CHART_LEFT, CHART_BOTTOM) + " " + portfolioLine + " " + svgPoint(CHART_RIGHT, CHART_BOTTOM);
        var gridLines = IntStream.rangeClosed(0, 4)
                .mapToObj(index -> new GridLine(
                        CHART_TOP + (CHART_BOTTOM - CHART_TOP) * index / 4d,
                        compactMoney(maximum.multiply(BigDecimal.valueOf(4 - index))
                                .divide(BigDecimal.valueOf(4), 2, RoundingMode.HALF_UP))))
                .toList();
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
        return new Chart(
                false,
                portfolioLine,
                String.join(" ", contributionPoints),
                area,
                points.getFirst().date().format(CHART_DATE),
                last.date().format(CHART_DATE),
                endLabel(portfolioY, portfolioLabelY, last.portfolioValue()),
                endLabel(contributionY, contributionLabelY, last.netContributions()),
                gridLines);
    }

    /** Cadena de renovaciones de un grupo, p. ej. "2 tramos · 3 sep 2025 → 7 dic 2025 · 8,00 %  |  …". */
    public String pocketDetail(PortfolioPocketPerformance.Group group) {
        var chain = group.rows().stream()
                .map(row -> row.startDate().format(PERIOD_DATE) + " → " + row.endDate().format(PERIOD_DATE)
                        + " · " + percent(row.localReturn()))
                .collect(Collectors.joining("  |  "));
        var count = group.rows().size();
        return (count == 1 ? "1 bolsillo" : count + " tramos") + " · " + chain;
    }

    /**
     * Pendiente invertido → valor actual del ahorro agregado. El efecto cambiario se detecta
     * comparando la moneda de cada grupo con la moneda base del portafolio (en grupos de la
     * moneda base el {@code currencyEffect} agregado puede venir no nulo en cero).
     */
    public PocketChart pocketChart(PortfolioReportData data) {
        var pocketYield = data.pocketYield();
        if (pocketYield == null || pocketYield.groups().isEmpty()) {
            return new PocketChart("", "", "", 0, 0, "", "", "", "", false);
        }
        var groups = pocketYield.groups();
        var totalInvested = groups.stream().map(PortfolioPocketPerformance.Group::invested)
                .filter(java.util.Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
        var totalValue = groups.stream().map(PortfolioPocketPerformance.Group::value)
                .filter(java.util.Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
        var maximum = totalInvested.max(totalValue).max(BigDecimal.ONE);
        var startY = 215 - totalInvested.divide(maximum, 8, RoundingMode.HALF_UP).doubleValue() * 137;
        var endY = 215 - totalValue.divide(maximum, 8, RoundingMode.HALF_UP).doubleValue() * 137;
        var points = svgPoint(25, startY) + " " + svgPoint(915, endY);
        var month = DateTimeFormatter.ofPattern("MMMM", SPANISH);
        var startDate = groups.stream()
                .flatMap(group -> group.rows().stream())
                .map(PortfolioPocketPerformance.Row::startDate)
                .min(LocalDate::compareTo)
                .orElse(data.from());
        return new PocketChart(
                groups.size() == 1 ? groups.getFirst().name() : "Tu ahorro",
                points,
                svgPoint(25, 215) + " " + points + " " + svgPoint(915, 215),
                startY,
                endY,
                compactMoney(totalInvested) + " pusiste",
                compactMoney(totalValue) + " hoy",
                startDate.format(month),
                data.valuationDate().format(month),
                groups.stream().anyMatch(group -> group.currency() != null
                        && !group.currency().equalsIgnoreCase(data.baseCurrency())));
    }

    public String movementTitle(Movement movement) {
        return capitalize(movement.type()) + (movement.ticker() == null ? "" : " · " + movement.ticker());
    }

    public String movementDetail(Movement movement) {
        if (movement.quantity() == null) {
            return compactMoney(movement.totalAmount());
        }
        return decimal("#,##0.##", movement.quantity())
                + (movement.type().toLowerCase(SPANISH).endsWith("usd") ? " USD · " : " acciones · ")
                + compactMoney(movement.totalAmount()) + " " + movement.currency();
    }

    public String movementTone(String type) {
        return switch (type.toLowerCase(SPANISH)) {
            case "compra", "depósito" -> "positive";
            case "venta", "retiro" -> "negative";
            default -> "accent";
        };
    }

    public String valuationMessage(PortfolioReportData data) {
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

    public String signedMoney(BigDecimal value, String currency) {
        return signed(money(value.abs(), currency), value);
    }

    public String money(BigDecimal value, String currency) {
        var formatted = decimal("#,##0", value);
        return "COP".equals(currency) ? "$ " + formatted : currency + " " + formatted;
    }

    public String compactMoney(BigDecimal value) {
        var safeValue = value == null ? BigDecimal.ZERO : value;
        var absolute = safeValue.abs();
        var divisor = absolute.compareTo(ONE_MILLION) >= 0
                ? ONE_MILLION
                : absolute.compareTo(ONE_THOUSAND) >= 0 ? ONE_THOUSAND : BigDecimal.ONE;
        var suffix = divisor.equals(ONE_MILLION) ? " M" : divisor.compareTo(BigDecimal.ONE) > 0 ? " mil" : "";
        var amount = safeValue.divide(divisor, 1, RoundingMode.HALF_UP);
        return "$ " + decimal("#,##0.#", amount) + suffix;
    }

    /** Monto compacto con signo explícito (+/−), para las cifras chicas del resumen. */
    public String signedCompact(BigDecimal value) {
        var safeValue = value == null ? BigDecimal.ZERO : value;
        return signed(compactMoney(safeValue.abs()), safeValue);
    }

    public String percent(BigDecimal value) {
        if (value == null) {
            return "N/D";
        }
        return decimal("0.00", value.multiply(BigDecimal.valueOf(100))) + "%";
    }

    public String signedPercent(BigDecimal value) {
        return (value != null && value.signum() > 0 ? "+" : "") + percent(value);
    }

    public String tone(BigDecimal value) {
        return value != null && value.signum() < 0 ? "negative" : "positive";
    }

    public String initials(String ticker) {
        var clean = ticker.replace(".CL", "").replaceAll("[^A-Za-z0-9]", "");
        return clean.isBlank() ? "-" : clean.substring(0, Math.min(2, clean.length())).toUpperCase(SPANISH);
    }

    public String icon(byte[] icon) {
        if (icon == null || icon.length == 0) {
            return null;
        }
        var jpeg = icon.length >= 2 && (icon[0] & 0xff) == 0xff && (icon[1] & 0xff) == 0xd8;
        return "data:" + (jpeg ? "image/jpeg" : "image/png") + ";base64," + Base64.getEncoder().encodeToString(icon);
    }

    /** Antepone el signo de {@code value} a un monto ya formateado sin signo. */
    private String signed(String formatted, BigDecimal value) {
        return (value.signum() > 0 ? "+" : value.signum() < 0 ? "-" : "") + formatted;
    }

    /** Número con separadores colombianos (punto de miles, coma decimal). */
    private String decimal(String pattern, BigDecimal value) {
        return new DecimalFormat(pattern, DecimalFormatSymbols.getInstance(SPANISH)).format(value);
    }

    private String capitalize(String value) {
        return value == null || value.isBlank() ? value : value.substring(0, 1).toUpperCase(SPANISH) + value.substring(1);
    }

    private EndLabel endLabel(double pointY, double labelY, BigDecimal value) {
        return new EndLabel(CHART_RIGHT, pointY, CHART_RIGHT + 14,
                Math.max(CHART_TOP + 6, Math.min(CHART_BOTTOM - 4, labelY)), compactMoney(value));
    }

    private double coordinate(BigDecimal value, BigDecimal maximum) {
        var normalized = value.max(BigDecimal.ZERO).divide(maximum, 8, RoundingMode.HALF_UP).doubleValue();
        return CHART_BOTTOM - normalized * (CHART_BOTTOM - CHART_TOP);
    }

    private String svgPoint(double x, double y) {
        return String.format(Locale.ROOT, "%.2f,%.2f", x, y);
    }

    /** Bloque destacado de mayor o menor impacto con su avatar opcional. */
    public record Asset(boolean available, String name, String result, String tone, String initials, String iconDataUri) {
    }

    /** Serie SVG ya escalada; {@code empty} cuando no hay cierres para graficar. */
    public record Chart(boolean empty, String portfolioPoints, String contributionPoints, String areaPoints,
            String firstDate, String lastDate, EndLabel portfolioEnd, EndLabel contributionEnd, List<GridLine> gridLines) {
    }

    /** Valor rotulado al final de una serie del gráfico. */
    public record EndLabel(double pointX, double pointY, double labelX, double labelY, String value) {
    }

    /** Etiqueta y posición vertical de una guía del gráfico. */
    public record GridLine(double y, String label) {
    }

    /** Fila legible que explica cuánto representa una acción, sector o grupo de bolsillos. */
    public record Breakdown(String key, String name, String percentage, String width, String color, String donutDash,
            String donutOffset, double donutLabelX, double donutLabelY) {
    }

    /** Gráfica de dos puntos del ahorro: lo invertido frente al valor actual, ya escalada. */
    public record PocketChart(String label, String points, String area, double startY, double endY,
            String startLabel, String endLabel, String startDateLabel, String endDateLabel,
            boolean includesCurrencyEffect) {
    }

    /** Barra proporcional para comparar montos acumulados entre acciones. */
    public record Performance(String name, String amount, String width, String tone, String color) {
    }

    /** Fuente de información utilizada en el comentario. */
    public record Source(String title, String url) {
    }

    /** Comentario opcional que traduce el resultado del periodo a palabras sencillas. */
    public record Note(String title, String body, List<String> actions, List<Source> sources) {
    }
}
