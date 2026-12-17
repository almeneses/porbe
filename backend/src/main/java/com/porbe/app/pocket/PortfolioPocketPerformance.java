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
            BigDecimal income,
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
        // Cerrado solo a partir de su fecha de cierre: en un corte anterior seguía abierto.
        var closed = pocket.isClosed() && !date.isBefore(pocket.closedDate());
        var valuationDate = closed ? pocket.closedDate() : date;
        // Tasa USD/COP al abrir y a la fecha de valoración (la del cierre si ya cerró); en pesos vale 1.
        var openingFx = BigDecimal.ONE;
        var fxRate = BigDecimal.ONE;
        if (!inBase) {
            var opened = fxAtDate.apply(pocket.getStartDate());
            var current = opened == null ? null : fxAtDate.apply(valuationDate);
            if (current == null) {
                return null;
            }
            openingFx = opened.getClose();
            fxRate = current.getClose();
        }
        var endDate = closed && pocket.closedDate().isBefore(pocket.maturityDate())
                ? pocket.closedDate() : pocket.maturityDate();
        var invested = pocket.getPrincipal().multiply(openingFx);
        var value = pocket.balanceAt(valuationDate).multiply(fxRate);
        var nominal = pocket.yieldAt(valuationDate);
        var result = value.subtract(invested);
        var income = nominal.multiply(fxRate);
        var localReturn = rate(nominal, pocket.getPrincipal());
        var baseReturn = rate(result, invested);
        return new Row(
                pocket.getName(),
                pocket.getCurrency(),
                pocket.getStartDate(),
                endDate,
                money(pocket.getPrincipal()),
                money(invested),
                money(value),
                money(nominal),
                money(result),
                localReturn,
                baseReturn,
                inBase ? null : baseReturn.subtract(localReturn),
                money(income),
                !closed);
    }

    /**
     * Agrupa los bolsillos por moneda: el informe muestra un solo activo "Dólares" o
     * "Ahorros en pesos" y conserva las renovaciones como detalle.
     */
    public record Group(
            String currency,
            String name,
            BigDecimal invested,
            BigDecimal value,
            BigDecimal nominal,
            BigDecimal result,
            BigDecimal income,
            BigDecimal localReturn,
            BigDecimal baseReturn,
            BigDecimal currencyEffect,
            List<Row> rows) {
    }

    public static List<Group> groups(List<Row> rows) {
        var byCurrency = new java.util.LinkedHashMap<String, List<Row>>();
        for (var row : rows) {
            byCurrency.computeIfAbsent(row.currency().toUpperCase(java.util.Locale.ROOT), key -> new java.util.ArrayList<>())
                    .add(row);
        }
        var groups = new java.util.ArrayList<Group>();
        for (var entry : byCurrency.entrySet()) {
            var items = entry.getValue();
            // Una renovación cierra un bolsillo y abre el siguiente con su saldo: contar ambas
            // filas sumaría el mismo principal dos veces. Por cadena viva manda el último tramo
            // abierto y el invertido inicial de la cadena.
            var chains = renewalChains(items);
            var liveChains = chains.stream()
                    .filter(chain -> chain.getLast().open())
                    .toList();
            boolean useLiveChains = !liveChains.isEmpty();
            var invested = useLiveChains
                    ? liveChains.stream().map(chain -> chain.getFirst().invested()).reduce(BigDecimal.ZERO, BigDecimal::add)
                    : items.stream().map(Row::invested).reduce(BigDecimal.ZERO, BigDecimal::add);
            var value = useLiveChains
                    ? liveChains.stream().map(chain -> chain.getLast().value()).reduce(BigDecimal.ZERO, BigDecimal::add)
                    : items.stream().map(Row::value).reduce(BigDecimal.ZERO, BigDecimal::add);
            var scoped = useLiveChains
                    ? liveChains.stream().flatMap(List::stream).toList()
                    : items;
            var nominal = scoped.stream().map(Row::nominal).reduce(BigDecimal.ZERO, BigDecimal::add);
            var principal = useLiveChains
                    ? liveChains.stream().map(chain -> chain.getFirst().principal()).reduce(BigDecimal.ZERO, BigDecimal::add)
                    : items.stream().map(Row::principal).reduce(BigDecimal.ZERO, BigDecimal::add);
            var result = value.subtract(invested);
            var income = scoped.stream().map(Row::income).reduce(BigDecimal.ZERO, BigDecimal::add);
            var local = rate(nominal, principal);
            var base = rate(result, invested);
            groups.add(new Group(
                    entry.getKey(),
                    "USD".equals(entry.getKey()) ? "Dólares" : "Ahorros en pesos",
                    money(invested),
                    money(value),
                    money(nominal),
                    money(result),
                    money(income),
                    local,
                    base,
                    base == null || local == null ? null : base.subtract(local),
                    List.copyOf(items)));
        }
        return List.copyOf(groups);
    }

    /**
     * Cadenas de renovación: un tramo continúa a un bolsillo cerrado del mismo nombre cuya
     * fecha de cierre (su {@code endDate}) no es posterior a la apertura del nuevo tramo.
     * Se busca entre todas las colas de cadena, no solo la última abierta.
     */
    private static List<List<Row>> renewalChains(List<Row> items) {
        var sorted = items.stream().sorted(java.util.Comparator.comparing(Row::startDate)).toList();
        var chains = new java.util.ArrayList<List<Row>>();
        for (var row : sorted) {
            var predecessor = chains.stream()
                    .map(List::getLast)
                    .filter(tail -> isRenewal(tail, row))
                    .max(java.util.Comparator.comparing(Row::endDate))
                    .orElse(null);
            if (predecessor == null) {
                var chain = new java.util.ArrayList<Row>();
                chain.add(row);
                chains.add(chain);
            } else {
                chains.stream()
                        .filter(chain -> chain.getLast() == predecessor)
                        .findFirst()
                        .orElseThrow()
                        .add(row);
            }
        }
        return chains;
    }

    private static boolean isRenewal(Row previous, Row next) {
        return !previous.open()
                && previous.name().equalsIgnoreCase(next.name())
                && !next.startDate().isBefore(previous.endDate())
                && !next.startDate().isAfter(previous.endDate().plusDays(7));
    }

    /** Rendimiento ponderado por capital: resultados sumados sobre capital sumado. */
    public static BigDecimal weightedReturn(List<Row> rows) {
        var result = rows.stream().map(Row::result).reduce(BigDecimal.ZERO, BigDecimal::add);
        var invested = rows.stream().map(Row::invested).reduce(BigDecimal.ZERO, BigDecimal::add);
        return rate(result, invested);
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
