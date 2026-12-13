package com.porbe.app.portfolio;

import static com.porbe.app.portfolio.PortfolioPerformanceCalculator.annualizedReturn;
import static com.porbe.app.portfolio.PortfolioPerformanceCalculator.compoundGrowth;
import static com.porbe.app.portfolio.PortfolioPerformanceCalculator.growthFactor;
import static com.porbe.app.portfolio.PortfolioPerformanceCalculator.moneyWeightedReturn;
import static com.porbe.app.portfolio.PortfolioPerformanceCalculator.returnFromGrowth;
import static com.porbe.app.portfolio.PortfolioValuationCalculator.latestPrice;
import static com.porbe.app.portfolio.PortfolioValuationCalculator.roundMoney;
import static com.porbe.app.portfolio.PortfolioValuationCalculator.returnRate;
import static com.porbe.app.portfolio.PortfolioValuationCalculator.sumAmounts;

import com.porbe.app.market.MarketInstrument;
import com.porbe.app.market.MarketInstrumentRepository;
import com.porbe.app.market.MarketPriceDaily;
import com.porbe.app.market.MarketPriceDailyRepository;
import com.porbe.app.operation.PortfolioOperation;
import com.porbe.app.operation.PortfolioOperationRepository;
import com.porbe.app.pocket.PortfolioPocket;
import com.porbe.app.pocket.PortfolioPocketAccrual;
import com.porbe.app.pocket.PortfolioPocketRepository;
import com.porbe.app.portfolio.PortfolioSummaryResponse.PortfolioValuationIssue;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Valora el portafolio: el resumen a la fecha actual y la serie semanal con TWR y MWR.
 * Ambos recorren las operaciones en orden cronológico con {@link PortfolioValuationCalculator}.
 */
@Service
public class PortfolioHistoryService {

    private static final ZoneId BUSINESS_ZONE = ZoneId.of("America/Bogota");
    private static final int VALUE_SCALE = 8;
    private static final String DOLLAR = "COP=X";

    private final PortfolioService portfolioService;
    private final PortfolioOperationRepository operationRepository;
    private final MarketInstrumentRepository instrumentRepository;
    private final MarketPriceDailyRepository priceRepository;
    private final PortfolioPocketRepository pocketRepository;
    private final Clock clock;

    public PortfolioHistoryService(
            PortfolioService portfolioService,
            PortfolioOperationRepository operationRepository,
            MarketInstrumentRepository instrumentRepository,
            MarketPriceDailyRepository priceRepository,
            PortfolioPocketRepository pocketRepository,
            Clock clock) {
        this.portfolioService = portfolioService;
        this.operationRepository = operationRepository;
        this.instrumentRepository = instrumentRepository;
        this.priceRepository = priceRepository;
        this.pocketRepository = pocketRepository;
        this.clock = clock;
    }

    /**
     * Reconstruye el estado actual en orden cronológico y usa costo promedio
     * ponderado para separar resultado realizado y no realizado.
     */
    @Transactional
    public PortfolioSummaryResponse currentSummary(Long portfolioId) {
        var portfolio = portfolioService.getPortfolio(portfolioId);
        var operations = operationRepository.findAllByPortfolioOrderByDateAscIdAsc(portfolio);
        var baseCurrency = portfolio.getBaseCurrency().toUpperCase(Locale.ROOT);
        var instruments = instrumentsByTicker(operations);
        var cutoff = LocalDate.ofInstant(clock.instant(), BUSINESS_ZONE);
        var fxHistory = priceHistory(instruments.get(DOLLAR), cutoff);
        Function<LocalDate, MarketPriceDaily> fxAt = date -> latestPrice(fxHistory, date);
        var pocketAccrual = PortfolioPocketAccrual.accrue(
                pocketRepository.findAllByPortfolioOrderByStartDateAscIdAsc(portfolio), cutoff, fxAt, baseCurrency);
        var calculator = new PortfolioValuationCalculator(baseCurrency, instruments, fxAt);
        operations.forEach(calculator::apply);
        var rawPositions = calculator.positions(ticker -> {
            if (DOLLAR.equals(ticker)) return fxAt.apply(cutoff);
            var instrument = instruments.get(ticker);
            return instrument == null ? null : priceRepository
                    .findTopByInstrumentAndPriceDateLessThanEqualOrderByPriceDateDesc(instrument, cutoff).orElse(null);
        });
        var issues = rawPositions.stream()
                .filter(position -> !position.calculationComplete())
                .map(position -> new PortfolioValuationIssue(
                        position.ticker(),
                        position.quantity().signum() < 0 ? "VENTA_SIN_POSICION" : "CONTABILIDAD_INCOMPLETA",
                        "Revisa saldos, monedas y cotizaciones históricas USD/COP; el costo o la cantidad no se pudo reconstruir."))
                .toList();
        var eligibleMarketValue = sumAmounts(rawPositions.stream()
                .filter(position -> !position.foreignCurrency() && position.calculationComplete())
                .toList(), PortfolioPositionResponse::marketValue);
        var positions = rawPositions.stream()
                .sorted(Comparator.comparing(PortfolioPositionResponse::closed)
                        .thenComparing(PortfolioPositionResponse::marketValue, Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(PortfolioPositionResponse::ticker))
                .map(position -> position.withAllocationRate(position.foreignCurrency() || position.marketValue() == null
                        || eligibleMarketValue.signum() == 0 ? null
                        : position.marketValue().divide(eligibleMarketValue, VALUE_SCALE, RoundingMode.HALF_UP)))
                .toList();
        var eligible = positions.stream()
                .filter(position -> !position.foreignCurrency() && position.calculationComplete())
                .toList();
        var marketValue = sumAmounts(eligible, PortfolioPositionResponse::marketValue);
        var dividends = sumAmounts(eligible, PortfolioPositionResponse::dividends).add(pocketAccrual.totalYield());
        var realizedGain = sumAmounts(eligible, PortfolioPositionResponse::realizedGain);
        var unrealizedGain = sumAmounts(eligible, PortfolioPositionResponse::unrealizedGain);
        var totalGain = realizedGain.add(unrealizedGain).add(dividends);
        var cashBalance = calculator.cashBalance().add(pocketAccrual.copCash());
        var unpriced = (int) positions.stream()
                .filter(position -> !position.closed() && !position.foreignCurrency() && !position.valued())
                .count();
        var foreign = (int) positions.stream().filter(PortfolioPositionResponse::foreignCurrency).count();

        return new PortfolioSummaryResponse(
                OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC),
                positions.stream().map(PortfolioPositionResponse::priceDate).filter(Objects::nonNull)
                        .max(Comparator.naturalOrder()).orElse(null),
                baseCurrency,
                operations.size(),
                (int) positions.stream().filter(position -> !position.closed()).count(),
                roundMoney(marketValue),
                roundMoney(sumAmounts(eligible, PortfolioPositionResponse::costBasis)),
                roundMoney(cashBalance),
                roundMoney(portfolioValue(marketValue, cashBalance, pocketAccrual, fxAt.apply(cutoff))),
                roundMoney(calculator.netContributions()),
                roundMoney(dividends),
                roundMoney(realizedGain),
                roundMoney(unrealizedGain),
                roundMoney(totalGain),
                returnRate(totalGain, calculator.totalPurchases()),
                issues.isEmpty() && unpriced == 0 && foreign == 0 && pocketAccrual.complete(),
                unpriced,
                foreign,
                positions,
                issues,
                pocketAccrual.totalYield(),
                pocketAccrual.usdCash());
    }

    /**
     * Aplica las operaciones una sola vez en orden cronológico y toma para cada
     * viernes el último cierre conocido, incluso cuando ese viernes fue festivo.
     * El TWR enlaza tramos separados por depósitos/retiros en orden fecha/id;
     * conserva el factor cero de una pérdida total y deja sin tasa las semanas sin capital.
     */
    @Transactional
    public PortfolioHistoryResponse weeklyHistory(Long portfolioId, LocalDate from, LocalDate to) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new IllegalArgumentException("La fecha inicial no puede ser posterior a la fecha final.");
        }

        var portfolio = portfolioService.getPortfolio(portfolioId);
        var operations = operationRepository.findAllByPortfolioOrderByDateAscIdAsc(portfolio);
        var pockets = pocketRepository.findAllByPortfolioOrderByStartDateAscIdAsc(portfolio);
        var lastCompletedWeek = LocalDate.ofInstant(clock.instant(), BUSINESS_ZONE)
                .with(TemporalAdjusters.previousOrSame(DayOfWeek.FRIDAY));
        var baseCurrency = portfolio.getBaseCurrency().toUpperCase(Locale.ROOT);
        var firstWeek = operations.isEmpty() ? null
                : operations.getFirst().getDate().with(TemporalAdjusters.nextOrSame(DayOfWeek.FRIDAY));
        var effectiveFrom = from == null ? firstWeek : from;
        var effectiveTo = to == null || to.isAfter(lastCompletedWeek) ? lastCompletedWeek : to;
        if (firstWeek == null || firstWeek.isAfter(effectiveTo)) {
            return new PortfolioHistoryResponse(OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC),
                    baseCurrency, null, null, lastCompletedWeek, operations.size(), 0, true, null, null, null, List.of());
        }

        var instruments = instrumentsByTicker(operations);
        var prices = new TreeMap<String, NavigableMap<LocalDate, MarketPriceDaily>>();
        instruments.forEach((ticker, instrument) -> prices.put(ticker, priceHistory(instrument, lastCompletedWeek)));
        var context = new WeekContext(baseCurrency, prices, pockets, date -> latestPrice(prices.get(DOLLAR), date));
        var calculator = new PortfolioValuationCalculator(baseCurrency, instruments, context.fxAt());
        var weeks = new ArrayList<PortfolioWeeklySnapshot>();
        var operationIndex = 0;
        BigDecimal previousPortfolioValue = null;
        var previousNetContributions = BigDecimal.ZERO;
        var cumulativeGrowth = BigDecimal.ONE;
        BigDecimal previousPerformanceValue = BigDecimal.ZERO;
        var everFunded = false;

        for (var week = firstWeek; !week.isAfter(effectiveTo); week = week.plusWeeks(1)) {
            var segmentStart = previousPerformanceValue;
            var weeklyGrowth = BigDecimal.ONE;
            var hasCapital = segmentStart != null && segmentStart.signum() > 0;
            while (operationIndex < operations.size()
                    && !operations.get(operationIndex).getDate().isAfter(week)) {
                var operation = operations.get(operationIndex++);
                if (PortfolioValuationCalculator.isContribution(operation)) {
                    // ponytail: sin horas intradía, cada flujo usa el último cierre de su fecha.
                    // Con horas y cotizaciones intradía se puede valorar el instante exacto del flujo.
                    var beforeFlow = performanceValue(snapshot(operation.getDate(), calculator, context, null));
                    weeklyGrowth = compoundGrowth(weeklyGrowth, growthFactor(segmentStart, beforeFlow));
                    var contributionsBefore = calculator.netContributions();
                    calculator.apply(operation);
                    var flow = calculator.netContributions().subtract(contributionsBefore);
                    segmentStart = beforeFlow == null ? null : beforeFlow.add(flow);
                    hasCapital |= segmentStart != null && segmentStart.signum() > 0;
                } else {
                    calculator.apply(operation);
                }
            }

            var snapshot = snapshot(week, calculator, context, previousPortfolioValue);
            var netContributions = calculator.netContributions();
            previousPerformanceValue = performanceValue(snapshot);
            weeklyGrowth = compoundGrowth(weeklyGrowth, growthFactor(segmentStart, previousPerformanceValue));
            cumulativeGrowth = compoundGrowth(cumulativeGrowth, weeklyGrowth);
            everFunded |= hasCapital;
            snapshot = snapshot.withPerformance(
                    roundMoney(netContributions.subtract(previousNetContributions)),
                    hasCapital ? returnFromGrowth(weeklyGrowth) : null,
                    everFunded ? returnFromGrowth(cumulativeGrowth) : null,
                    everFunded ? annualizedReturn(cumulativeGrowth, operations.getFirst().getDate(), week) : null);
            previousPortfolioValue = snapshot.portfolioValue();
            previousNetContributions = netContributions;
            if (!week.isBefore(effectiveFrom)) {
                weeks.add(snapshot);
            }
        }

        var moneyWeighted = weeks.isEmpty() ? MoneyWeighted.NONE
                : moneyWeightedReturns(operations, weeks.getLast(), instruments, context);
        return new PortfolioHistoryResponse(
                OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC),
                baseCurrency,
                weeks.isEmpty() ? null : weeks.getFirst().weekEnding(),
                weeks.isEmpty() ? null : weeks.getLast().weekEnding(),
                lastCompletedWeek,
                operations.size(),
                weeks.size(),
                weeks.stream().allMatch(PortfolioWeeklySnapshot::valuationComplete),
                moneyWeighted.total(),
                moneyWeighted.year(),
                moneyWeighted.annualized(),
                weeks);
    }

    /** TIR total, del año en curso y anualizada hasta el último cierre mostrado. */
    private MoneyWeighted moneyWeightedReturns(
            List<PortfolioOperation> operations,
            PortfolioWeeklySnapshot last,
            Map<String, MarketInstrument> instruments,
            WeekContext context) {
        var end = last.weekEnding();
        var finalValue = performanceValue(last);
        var flows = operations.stream()
                .filter(operation -> !operation.getDate().isAfter(end))
                .filter(PortfolioValuationCalculator::isContribution)
                .filter(operation -> operation.getTotalAmount().signum() != 0)
                .map(operation -> new PortfolioPerformanceCalculator.CashFlow(operation.getDate(),
                        operation.getTotalAmount().multiply(BigDecimal.valueOf(-operation.getType().cashSign()))))
                .toList();
        if (flows.isEmpty()) {
            return MoneyWeighted.NONE;
        }
        var firstContribution = flows.getFirst().date();
        var yearStart = LocalDate.of(end.getYear(), 1, 1);
        var opening = new PortfolioValuationCalculator(context.baseCurrency(), instruments, context.fxAt());
        operations.stream().filter(operation -> operation.getDate().isBefore(yearStart)).forEach(opening::apply);
        var initialValue = performanceValue(snapshot(yearStart.minusDays(1), opening, context, null));
        var yearFlows = flows.stream().filter(flow -> !flow.date().isBefore(yearStart)).toList();
        var start = firstContribution.isBefore(yearStart) ? yearStart.minusDays(1) : firstContribution;
        if (initialValue != null && initialValue.signum() == 0 && !yearFlows.isEmpty()) {
            start = yearFlows.getFirst().date();
        }
        return new MoneyWeighted(
                moneyWeightedReturn(firstContribution, BigDecimal.ZERO, flows, end, finalValue, false),
                moneyWeightedReturn(start, initialValue, yearFlows, end, finalValue, false),
                moneyWeightedReturn(firstContribution, BigDecimal.ZERO, flows, end, finalValue, true));
    }

    /** Construye el consolidado y el detalle por ticker para un único cierre semanal. */
    private PortfolioWeeklySnapshot snapshot(
            LocalDate week,
            PortfolioValuationCalculator calculator,
            WeekContext context,
            BigDecimal previousPortfolioValue) {
        var pocketAccrual = PortfolioPocketAccrual.accrue(context.pockets(), week, context.fxAt(), context.baseCurrency());
        var positions = calculator.positions(ticker -> latestPrice(context.prices().get(ticker), week)).stream()
                .map(PortfolioWeeklyPositionResponse::from)
                .sorted(Comparator.comparing(PortfolioWeeklyPositionResponse::ticker))
                .toList();
        var eligible = positions.stream()
                .filter(position -> !position.foreignCurrency() && position.calculationComplete())
                .toList();
        var marketValue = sumAmounts(eligible, PortfolioWeeklyPositionResponse::marketValue);
        var dividends = sumAmounts(eligible, PortfolioWeeklyPositionResponse::dividends)
                .add(pocketAccrual.totalYield());
        var realizedGain = calculator.realizedGain();
        var unrealizedGain = eligible.stream()
                .filter(PortfolioWeeklyPositionResponse::valued)
                .map(position -> position.marketValue().subtract(position.costBasis()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        var totalGain = realizedGain.add(unrealizedGain).add(dividends);
        var cashBalance = calculator.cashBalance().add(pocketAccrual.copCash());
        var portfolioValue = portfolioValue(marketValue, cashBalance, pocketAccrual, context.fxAt().apply(week));
        var nominalVariation = previousPortfolioValue == null ? null : portfolioValue.subtract(previousPortfolioValue);
        var unpriced = (int) positions.stream()
                .filter(position -> !position.foreignCurrency()
                        && position.quantity().signum() != 0
                        && !position.valued())
                .count();
        var foreign = (int) positions.stream().filter(PortfolioWeeklyPositionResponse::foreignCurrency).count();
        var inconsistent = (int) positions.stream().filter(position -> !position.calculationComplete()).count();

        return new PortfolioWeeklySnapshot(
                week,
                roundMoney(marketValue),
                roundMoney(sumAmounts(eligible, PortfolioWeeklyPositionResponse::costBasis)),
                roundMoney(calculator.netContributions()),
                roundMoney(dividends),
                roundMoney(cashBalance),
                roundMoney(portfolioValue),
                roundMoney(realizedGain),
                roundMoney(unrealizedGain),
                roundMoney(totalGain),
                returnRate(totalGain, calculator.totalPurchases()),
                null,
                null,
                null,
                null,
                nominalVariation == null ? null : roundMoney(nominalVariation),
                previousPortfolioValue == null || previousPortfolioValue.signum() == 0 ? null
                        : nominalVariation.divide(previousPortfolioValue, VALUE_SCALE, RoundingMode.HALF_UP),
                unpriced == 0 && foreign == 0 && inconsistent == 0 && pocketAccrual.complete(),
                unpriced,
                foreign,
                inconsistent,
                positions,
                pocketAccrual.totalYield());
    }

    /**
     * Valor total: mercado, efectivo (incluido el rendimiento liquidado en COP), rendimiento aún
     * dentro de bolsillos abiertos y el rendimiento liquidado en USD a la tasa del corte.
     */
    private static BigDecimal portfolioValue(
            BigDecimal marketValue, BigDecimal cashBalance, PortfolioPocketAccrual.Accrual pockets, MarketPriceDaily fx) {
        var usdCashValue = pockets.usdCash().signum() == 0 || fx == null
                ? BigDecimal.ZERO
                : pockets.usdCash().multiply(fx.getClose());
        return marketValue.add(cashBalance).add(pockets.assetValue()).add(usdCashValue);
    }

    /**
     * Usa el valor del cierre aunque el precio aún sea provisional. La marca se
     * conserva por posición y en el informe, pero no impide calcular la tasa.
     */
    private static BigDecimal performanceValue(PortfolioWeeklySnapshot snapshot) {
        return snapshot.valuationComplete() ? snapshot.portfolioValue() : null;
    }

    private Map<String, MarketInstrument> instrumentsByTicker(List<PortfolioOperation> operations) {
        var tickers = PortfolioValuationCalculator.tickers(operations);
        if (tickers.isEmpty()) {
            return Map.of();
        }
        return instrumentRepository.findByTickerIn(tickers).stream()
                .collect(Collectors.toMap(MarketInstrument::getTicker, Function.identity()));
    }

    /** Cierres diarios del instrumento hasta la fecha de corte, indexados para buscar el último de cada día. */
    private NavigableMap<LocalDate, MarketPriceDaily> priceHistory(MarketInstrument instrument, LocalDate cutoff) {
        var history = new TreeMap<LocalDate, MarketPriceDaily>();
        if (instrument != null) {
            priceRepository.findByInstrumentAndPriceDateLessThanEqualOrderByPriceDateAsc(instrument, cutoff)
                    .forEach(price -> history.put(price.getPriceDate(), price));
        }
        return history;
    }

    private record MoneyWeighted(BigDecimal total, BigDecimal year, BigDecimal annualized) {
        static final MoneyWeighted NONE = new MoneyWeighted(null, null, null);
    }

    /** Datos fijos de una reconstrucción semanal: precios por ticker, bolsillos y tasa USD/COP. */
    private record WeekContext(
            String baseCurrency,
            Map<String, NavigableMap<LocalDate, MarketPriceDaily>> prices,
            List<PortfolioPocket> pockets,
            Function<LocalDate, MarketPriceDaily> fxAt) {
    }
}
