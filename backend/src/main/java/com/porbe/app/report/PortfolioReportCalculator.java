package com.porbe.app.report;

import static com.porbe.app.portfolio.PortfolioPerformanceCalculator.compoundReturns;
import static com.porbe.app.portfolio.PortfolioPerformanceCalculator.nominalGain;
import static com.porbe.app.portfolio.PortfolioValuationCalculator.roundMoney;

import com.porbe.app.market.MarketInstrument;
import com.porbe.app.market.MarketInstrumentRepository;
import com.porbe.app.market.MarketPriceDaily;
import com.porbe.app.market.MarketPriceDailyRepository;
import com.porbe.app.operation.PortfolioOperation;
import com.porbe.app.operation.PortfolioOperationRepository;
import com.porbe.app.pocket.PortfolioPocket;
import com.porbe.app.pocket.PortfolioPocketPerformance;
import com.porbe.app.pocket.PortfolioPocketRepository;
import com.porbe.app.portfolio.Portfolio;
import com.porbe.app.portfolio.PortfolioHistoryService;
import com.porbe.app.portfolio.PortfolioService;
import com.porbe.app.portfolio.PortfolioWeeklyPositionResponse;
import com.porbe.app.portfolio.PortfolioWeeklySnapshot;
import com.porbe.app.report.PortfolioReportData.Allocation;
import com.porbe.app.report.PortfolioReportData.AssetHighlight;
import com.porbe.app.report.PortfolioReportData.AssetValue;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PortfolioReportCalculator {

    private static final ZoneId BUSINESS_ZONE = ZoneId.of("America/Bogota");
    private static final int RATE_SCALE = 8;

    private final PortfolioHistoryService historyService;
    private final PortfolioService portfolioService;
    private final PortfolioOperationRepository operationRepository;
    private final MarketInstrumentRepository instrumentRepository;
    private final MarketPriceDailyRepository priceRepository;
    private final PortfolioPocketRepository pocketRepository;
    private final Clock clock;

    public PortfolioReportCalculator(
            PortfolioHistoryService historyService,
            PortfolioService portfolioService,
            PortfolioOperationRepository operationRepository,
            MarketInstrumentRepository instrumentRepository,
            MarketPriceDailyRepository priceRepository,
            PortfolioPocketRepository pocketRepository,
            Clock clock) {
        this.historyService = historyService;
        this.portfolioService = portfolioService;
        this.operationRepository = operationRepository;
        this.instrumentRepository = instrumentRepository;
        this.priceRepository = priceRepository;
        this.pocketRepository = pocketRepository;
        this.clock = clock;
    }

    /**
     * Usa el viernes anterior como línea base y el último viernes incluido como
     * cierre. Los movimientos conservan las fechas exactas elegidas por el usuario.
     */
    @Transactional(readOnly = true)
    public PortfolioReportData calculate(Long portfolioId, LocalDate from, LocalDate to) {
        validateDates(from, to);
        var endFriday = to.with(TemporalAdjusters.previousOrSame(DayOfWeek.FRIDAY));
        if (endFriday.isBefore(from)) {
            throw new IllegalArgumentException("El periodo seleccionado debe incluir al menos un cierre semanal (viernes).");
        }
        var history = historyService.weeklyHistory(portfolioId, null, endFriday);
        if (history.weeks().isEmpty()) {
            throw new IllegalArgumentException(
                    "No hay cierres semanales disponibles para generar el informe seleccionado.");
        }

        var end = history.weeks().stream()
                .filter(week -> !week.weekEnding().isAfter(endFriday))
                .reduce((first, second) -> second)
                .orElseThrow();
        var prior = history.weeks().stream()
                .filter(week -> week.weekEnding().isBefore(from))
                .reduce((first, second) -> second);
        var baseline = prior.orElse(history.weeks().getFirst());
        var hasPriorBaseline = prior.isPresent();

        var portfolio = portfolioService.getPortfolio(portfolioId);
        var operations = operationRepository
                .findAllByPortfolioAndDateBetweenOrderByDateAscIdAsc(portfolio, from, to);
        var externalCashFlow = end.netContributions()
                .subtract(hasPriorBaseline ? baseline.netContributions() : BigDecimal.ZERO);
        var baselineValue = hasPriorBaseline ? baseline.portfolioValue() : BigDecimal.ZERO;
        var periodGain = nominalGain(baselineValue, end.portfolioValue(), externalCashFlow);
        var periodDividends = end.dividends()
                .subtract(hasPriorBaseline ? baseline.dividends() : BigDecimal.ZERO);
        var priceContribution = periodGain.subtract(periodDividends);
        var periodReturn = compoundReturns(history.weeks().stream()
                .filter(week -> !week.weekEnding().isBefore(from))
                .map(PortfolioWeeklySnapshot::periodReturn).toList());
        if (!end.valuationComplete() || (hasPriorBaseline && !baseline.valuationComplete()) || periodReturn == null) {
            throw new IllegalArgumentException(
                    "No se puede calcular el rendimiento del periodo: revisa los precios de cierre, "
                            + "las operaciones y que exista capital para calcular una tasa.");
        }

        var icons = iconsByTicker(end.positions(), operations);
        var impacts = periodImpacts(hasPriorBaseline ? baseline.positions() : List.of(), end.positions(), icons);
        var byImpact = Comparator.comparing(AssetHighlight::amount);
        var chart = history.weeks().stream()
                .filter(week -> !week.weekEnding().isAfter(end.weekEnding()))
                .map(week -> new PortfolioReportData.ChartPoint(
                        week.weekEnding(), week.portfolioValue(), week.netContributions()))
                .toList();
        var gainsByAsset = new ArrayList<>(assetValues(end.positions(), PortfolioWeeklyPositionResponse::totalGain, true));
        var dividendsByAsset = new ArrayList<>(assetValues(end.positions(), PortfolioWeeklyPositionResponse::dividends, false));
        // Los bolsillos se calculan una sola vez: alimentan las barras, la dona y la sección propia.
        var pocketRows = pocketRows(portfolio, end.weekEnding());
        var pocketGroups = PortfolioPocketPerformance.groups(pocketRows);
        if (sum(pocketRows.stream().map(PortfolioPocketPerformance.Row::value)).signum() != 0) {
            // Cada bolsillo entra como un activo más: su rentabilidad incluye el efecto del dólar.
            for (var group : pocketGroups) {
                if (group.result().signum() != 0) {
                    gainsByAsset.add(new AssetValue("POCKET-" + group.currency(), group.name(), group.result()));
                }
                if (group.income().signum() != 0) {
                    dividendsByAsset.add(new AssetValue("POCKET-" + group.currency(), group.name(), group.income()));
                }
            }
            gainsByAsset.sort(Comparator.comparing(AssetValue::amount).reversed());
            dividendsByAsset.sort(Comparator.comparing((AssetValue value) -> value.amount().abs()).reversed());
        }
        var stocks = end.positions().stream()
                .filter(this::includedInAllocation)
                .filter(position -> !"COP=X".equals(position.ticker()))
                .sorted(Comparator.comparing(PortfolioWeeklyPositionResponse::marketValue).reversed())
                .toList();
        var dollarPosition = end.positions().stream()
                .filter(position -> "COP=X".equals(position.ticker()))
                .findFirst().orElse(null);
        var pocketCurrentTotal = sum(pocketGroups.stream()
                .map(group -> currentPocketValue(group)));
        var compositionTotal = end.portfolioValue().signum() > 0
                ? end.portfolioValue()
                : sum(stocks.stream().map(PortfolioWeeklyPositionResponse::marketValue))
                        .add(pocketCurrentTotal).add(end.cashBalance());
        var stockAllocations = new ArrayList<>(assetAllocation(stocks, compositionTotal, icons));
        var cashValue = availableCash(end.cashBalance(), dollarPosition, pocketRows,
                history.baseCurrency().toString());
        if (compositionTotal.signum() > 0 && cashValue.signum() > 0) {
            stockAllocations.add(new Allocation("CASH", "Efectivo", share(cashValue, compositionTotal), null));
        }
        var pocketInvestedTotal = sum(pocketGroups.stream().map(PortfolioPocketPerformance.Group::invested));
        var pocketBaseReturn = pocketInvestedTotal.signum() == 0 ? null
                : sum(pocketGroups.stream().map(PortfolioPocketPerformance.Group::result))
                        .divide(pocketInvestedTotal, RATE_SCALE, RoundingMode.HALF_UP);
        var provisionalPrices = (int) end.positions().stream()
                .filter(position -> position.quantity().signum() != 0 && position.provisionalPrice())
                .count();

        return new PortfolioReportData(
                portfolio.getName(),
                from,
                to,
                hasPriorBaseline ? baseline.weekEnding() : baseline.weekEnding().minusWeeks(1),
                end.weekEnding(),
                history.baseCurrency().toUpperCase(Locale.ROOT),
                roundMoney(periodGain),
                rate(periodReturn),
                impacts.stream().filter(value -> value.amount().signum() > 0).max(byImpact).orElse(null),
                impacts.stream().filter(value -> value.amount().signum() < 0).min(byImpact).orElse(null),
                end.dividends(),
                end.totalGain(),
                end.timeWeightedReturn(),
                end.netContributions(),
                end.cashBalance(),
                end.portfolioValue(),
                operations.size(),
                recentMovements(operations, icons),
                chart,
                gainsByAsset,
                dividendsByAsset,
                stockAllocations,
                end.valuationComplete() && provisionalPrices == 0 && end.timeWeightedReturn() != null,
                provisionalPrices,
                end.unpricedPositions(),
                new PortfolioReportData.PocketYield(
                        roundMoney(sum(pocketGroups.stream().map(PortfolioPocketPerformance.Group::result))),
                        pocketBaseReturn,
                        pocketGroups),
                pocketAllocations(pocketGroups, compositionTotal),
                roundMoney(periodDividends),
                roundMoney(priceContribution));
    }

    /**
     * Cada grupo de bolsillos entra como un activo más con su valor actual (solo tramos abiertos,
     * para no duplicar el principal de una renovación), medido sobre el valor total del portafolio.
     */
    private List<Allocation> pocketAllocations(List<PortfolioPocketPerformance.Group> groups, BigDecimal total) {
        if (total.signum() == 0) {
            return List.of();
        }
        return groups.stream()
                .map(group -> new Allocation(
                        "POCKET-" + group.currency(),
                        group.name(),
                        share(currentPocketValue(group), total),
                        null))
                .filter(allocation -> allocation.rate().signum() > 0)
                .toList();
    }

    /** Valor hoy de los tramos abiertos del grupo, sin contar renovaciones ya cerradas. */
    private static BigDecimal currentPocketValue(PortfolioPocketPerformance.Group group) {
        return group.rows().stream()
                .filter(PortfolioPocketPerformance.Row::open)
                .map(PortfolioPocketPerformance.Row::value)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /**
     * Efectivo libre para la composición: el saldo en pesos menos los principales de bolsillos
     * abiertos en la moneda base (ese principal sigue en el saldo de efectivo) más los dólares
     * disponibles fuera de bolsillos.
     */
    static BigDecimal availableCash(BigDecimal cashBalance, PortfolioWeeklyPositionResponse dollarPosition,
            List<PortfolioPocketPerformance.Row> pocketRows, String baseCurrency) {
        var openBasePrincipals = pocketRows.stream()
                .filter(row -> row.open() && baseCurrency.equalsIgnoreCase(row.currency()))
                .map(row -> row.value().subtract(row.income()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return cashBalance.subtract(openBasePrincipals).max(BigDecimal.ZERO)
                .add(usdAvailableValue(dollarPosition, pocketRows));
    }

    /**
     * Dólares disponibles fuera de bolsillos: la posición COP=X menos los principales abiertos
     * (a la tasa del corte) más los rendimientos ya liquidados en USD, también a la tasa del corte.
     */
    private static BigDecimal usdAvailableValue(
            PortfolioWeeklyPositionResponse dollarPosition, List<PortfolioPocketPerformance.Row> pocketRows) {
        if (dollarPosition == null || dollarPosition.marketValue() == null || dollarPosition.closePrice() == null) {
            return BigDecimal.ZERO;
        }
        var fx = dollarPosition.closePrice();
        var openPrincipals = pocketRows.stream()
                .filter(row -> row.open() && "USD".equalsIgnoreCase(row.currency()))
                .map(row -> row.value().subtract(row.income()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        var settledYields = pocketRows.stream()
                .filter(row -> !row.open() && "USD".equalsIgnoreCase(row.currency()))
                .map(row -> row.nominal().multiply(fx))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return dollarPosition.marketValue().subtract(openPrincipals).add(settledYields)
                .max(BigDecimal.ZERO);
    }

    private List<PortfolioPocketPerformance.Row> pocketRows(Portfolio portfolio, LocalDate cutoff) {
        var pockets = pocketRepository.findAllByPortfolioOrderByStartDateAscIdAsc(portfolio);
        return PortfolioPocketPerformance.rows(
                pockets, cutoff, fxSeries(pockets, cutoff), portfolio.getBaseCurrency().toUpperCase(Locale.ROOT));
    }

    /** Serie diaria del dólar desde la apertura del bolsillo más antiguo hasta el cierre. */
    private Function<LocalDate, MarketPriceDaily> fxSeries(List<PortfolioPocket> pockets, LocalDate cutoff) {
        var start = pockets.stream().map(PortfolioPocket::getStartDate).min(LocalDate::compareTo)
                .orElse(cutoff.minusDays(1));
        var history = new TreeMap<LocalDate, MarketPriceDaily>();
        if (pockets.stream().anyMatch(pocket -> !"COP".equalsIgnoreCase(pocket.getCurrency()))) {
            instrumentRepository.findByTicker("COP=X").ifPresent(dollar -> priceRepository
                    .findByInstrumentAndPriceDateBetweenOrderByPriceDateAsc(dollar, start, cutoff)
                    .forEach(price -> history.put(price.getPriceDate(), price)));
        }
        return date -> {
            var entry = history.floorEntry(date);
            return entry == null ? null : entry.getValue();
        };
    }

    private List<AssetValue> assetValues(
            List<PortfolioWeeklyPositionResponse> positions,
            Function<PortfolioWeeklyPositionResponse, BigDecimal> extractor,
            boolean gains) {
        var values = positions.stream()
                .map(position -> new AssetValue(position.ticker(), position.name(), extractor.apply(position)))
                .filter(value -> value.amount() != null && value.amount().signum() != 0)
                .sorted(Comparator.comparing((AssetValue value) -> gains ? value.amount() : value.amount().abs()).reversed())
                .toList();
        if (!gains) {
            return values.stream().limit(5).toList();
        }
        var winners = values.stream().filter(value -> value.amount().signum() > 0).limit(3).toList();
        var lowest = values.reversed().stream().filter(value -> !winners.contains(value)).limit(2).toList();
        return Stream.concat(winners.stream(), lowest.stream()).toList();
    }

    /**
     * Compara la ganancia contable de cada acción al inicio y al final. Así el
     * informe explica en pesos qué acción ayudó o redujo más el resultado.
     */
    private List<AssetHighlight> periodImpacts(
            List<PortfolioWeeklyPositionResponse> startPositions,
            List<PortfolioWeeklyPositionResponse> endPositions,
            Map<String, byte[]> icons) {
        var startByTicker = startPositions.stream()
                .collect(Collectors.toMap(PortfolioWeeklyPositionResponse::ticker, Function.identity()));
        var endByTicker = endPositions.stream()
                .collect(Collectors.toMap(PortfolioWeeklyPositionResponse::ticker, Function.identity()));
        return Stream.concat(startByTicker.keySet().stream(), endByTicker.keySet().stream())
                .collect(Collectors.toSet()).stream()
                .map(ticker -> periodImpact(ticker, startByTicker.get(ticker), endByTicker.get(ticker), icons.get(ticker)))
                .filter(Objects::nonNull)
                .toList();
    }

    private AssetHighlight periodImpact(
            String ticker,
            PortfolioWeeklyPositionResponse start,
            PortfolioWeeklyPositionResponse end,
            byte[] icon) {
        if ((start == null || start.totalGain() == null) && (end == null || end.totalGain() == null)) {
            return null;
        }
        var impact = zeroIfNull(end == null ? null : end.totalGain())
                .subtract(zeroIfNull(start == null ? null : start.totalGain()));
        return new AssetHighlight(ticker, end != null ? end.name() : start.name(), roundMoney(impact), icon);
    }

    private boolean includedInAllocation(PortfolioWeeklyPositionResponse position) {
        return !position.foreignCurrency()
                && position.quantity().signum() != 0
                && position.marketValue() != null
                && position.marketValue().signum() > 0;
    }

    /** Todas las acciones (sin la posición de dólares COP=X) medidas sobre el valor del portafolio. */
    private List<Allocation> assetAllocation(
            List<PortfolioWeeklyPositionResponse> stocks, BigDecimal total, Map<String, byte[]> icons) {
        if (total.signum() == 0) {
            return List.of();
        }
        return stocks.stream().map(stock -> new Allocation(
                stock.ticker(), stock.name(), share(stock.marketValue(), total), icons.get(stock.ticker()))).toList();
    }

    private List<PortfolioReportData.Movement> recentMovements(List<PortfolioOperation> operations, Map<String, byte[]> icons) {
        return operations.reversed().stream().limit(4).map(operation -> new PortfolioReportData.Movement(
                operation.getDate(),
                operation.getType().label(),
                operation.getTicker(),
                operation.getName(),
                operation.getQuantity(),
                operation.getTotalAmount(),
                operation.getTicker() == null ? null : icons.get(operation.getTicker().toUpperCase(Locale.ROOT)),
                operation.getCurrency()))
                .toList();
    }

    /** Carga una sola vez los íconos necesarios para que el renderizado no consulte la base de datos. */
    private Map<String, byte[]> iconsByTicker(
            List<PortfolioWeeklyPositionResponse> positions,
            List<PortfolioOperation> operations) {
        var tickers = Stream.concat(
                        positions.stream().map(PortfolioWeeklyPositionResponse::ticker),
                        operations.stream().map(PortfolioOperation::getTicker).filter(Objects::nonNull))
                .map(ticker -> ticker.toUpperCase(Locale.ROOT))
                .collect(Collectors.toSet());
        if (tickers.isEmpty()) {
            return Map.of();
        }
        return instrumentRepository.findByTickerIn(tickers).stream()
                .filter(MarketInstrument::hasIcon)
                .collect(Collectors.toMap(MarketInstrument::getTicker, MarketInstrument::getIconData));
    }

    private void validateDates(LocalDate from, LocalDate to) {
        if (from == null || to == null) {
            throw new IllegalArgumentException("Selecciona las dos fechas del informe.");
        }
        if (from.isAfter(to)) {
            throw new IllegalArgumentException("La fecha inicial no puede ser posterior a la fecha final.");
        }
        if (to.isAfter(LocalDate.ofInstant(clock.instant(), BUSINESS_ZONE))) {
            throw new IllegalArgumentException("La fecha final no puede estar en el futuro.");
        }
    }

    private static BigDecimal sum(Stream<BigDecimal> values) {
        return values.reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static BigDecimal zeroIfNull(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private static BigDecimal share(BigDecimal value, BigDecimal total) {
        return rate(value.divide(total, RATE_SCALE, RoundingMode.HALF_UP));
    }

    private static BigDecimal rate(BigDecimal value) {
        return value.setScale(RATE_SCALE, RoundingMode.HALF_UP);
    }

}
