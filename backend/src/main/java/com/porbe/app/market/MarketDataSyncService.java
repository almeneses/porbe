package com.porbe.app.market;

import com.porbe.app.auth.ApiException;
import com.porbe.app.market.MarketDataSyncResponse.TickerSyncResult;
import com.porbe.app.market.MarketPriceDailyRepository.PriceCoverage;
import com.porbe.app.market.MarketPriceDailyRepository.PricePoint;
import com.porbe.app.operation.PortfolioOperationRepository;
import com.porbe.app.operation.PortfolioTickerRange;
import com.porbe.app.portfolio.Portfolio;
import com.porbe.app.portfolio.PortfolioService;
import com.porbe.app.scheduling.WeeklySchedule;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/** Coordina la cobertura requerida, consulta al proveedor y reporta resultados. */
@Service
public class MarketDataSyncService {

    public static final LocalDate MARKET_HISTORY_START = LocalDate.of(2024, 1, 19);
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("America/Bogota");
    private static final String DOLLAR = "COP=X";

    private final PortfolioOperationRepository operationRepository;
    private final MarketInstrumentRepository instrumentRepository;
    private final MarketPriceDailyRepository priceRepository;
    private final MarketDataProvider yahooProvider;
    private final MarketDataProvider stockAnalysisProvider;
    private final MarketDataPersistenceService persistenceService;
    private final PortfolioService portfolioService;
    private final MarketDataScheduleService scheduleService;
    private final Clock clock;

    public MarketDataSyncService(
            PortfolioOperationRepository operationRepository,
            MarketInstrumentRepository instrumentRepository,
            MarketPriceDailyRepository priceRepository,
            YahooFinanceMarketDataClient yahooProvider,
            StockAnalysisMarketDataClient stockAnalysisProvider,
            MarketDataPersistenceService persistenceService,
            PortfolioService portfolioService,
            MarketDataScheduleService scheduleService,
            Clock clock) {
        this.operationRepository = operationRepository;
        this.instrumentRepository = instrumentRepository;
        this.priceRepository = priceRepository;
        this.yahooProvider = yahooProvider;
        this.stockAnalysisProvider = stockAnalysisProvider;
        this.persistenceService = persistenceService;
        this.portfolioService = portfolioService;
        this.scheduleService = scheduleService;
        this.clock = clock;
    }

    /** Sondea la programación persistida y, cuando vence, actualiza los precios de todos los portafolios. */
    @Scheduled(
            initialDelayString = "${app.market-data.schedule-initial-delay-ms:30000}",
            fixedDelayString = "${app.market-data.schedule-poll-ms:60000}")
    public void updateIfDue() {
        var claim = scheduleService.claimIfDue();
        if (claim.isEmpty()) {
            return;
        }
        try {
            var result = syncPortfolio();
            var status = result.successfulTickers() == result.totalTickers() ? WeeklySchedule.SUCCESS : WeeklySchedule.PARTIAL;
            scheduleService.finish(claim.get(), status, result.message());
        } catch (RuntimeException exception) {
            scheduleService.finish(claim.get(), WeeklySchedule.FAILED, exception.getMessage() == null
                    ? "No fue posible completar la actualización automática."
                    : exception.getMessage());
        }
    }

    /**
     * Actualiza cada ticker de todos los portafolios de forma independiente para reportar
     * fallos parciales sin perder los precios válidos obtenidos para los demás activos.
     */
    public MarketDataSyncResponse syncPortfolio() {
        return syncRanges(withDollar(
                operationRepository.findPortfolioTickerRanges(), operationRepository.firstUsdOperationDate()));
    }

    public MarketDataSyncResponse syncPortfolio(Long portfolioId) {
        return syncRanges(ranges(portfolioService.getPortfolio(portfolioId)));
    }

    /** Combina operaciones, instrumentos y último precio en una vista compacta. */
    @Transactional(readOnly = true)
    public MarketDataStatusResponse status(Long portfolioId) {
        var ranges = ranges(portfolioService.getPortfolio(portfolioId));
        var instruments = instrumentsByTicker(ranges);
        var coverage = new HashMap<String, PriceCoverage>();
        var latestPrices = new HashMap<String, PricePoint>();
        if (!instruments.isEmpty()) {
            priceRepository.findCoverage(instruments.values()).forEach(item -> coverage.put(item.ticker(), item));
            priceRepository.findPricePointsOn(instruments.values(), coverage.values().stream()
                            .map(PriceCoverage::lastPriceDate).collect(Collectors.toSet())).stream()
                    .filter(price -> price.priceDate().equals(coverage.get(price.ticker()).lastPriceDate()))
                    .forEach(price -> latestPrices.put(price.ticker(), price));
        }
        var statuses = ranges.stream()
                .map(range -> {
                    var ticker = range.ticker();
                    var instrument = instrumentOrPlaceholder(instruments, ticker);
                    var latest = latestPrices.get(ticker);
                    return new MarketTickerStatus(
                            ticker,
                            instrument.getName(),
                            instrument.getCurrency(),
                            instrument.getExchange(),
                            instrument.getSector(),
                            range.firstOperationDate(),
                            latest == null ? null : latest.priceDate(),
                            latest == null ? null : latest.close(),
                            latest != null && !latest.finalClose(),
                            coverage.containsKey(ticker) ? coverage.get(ticker).storedDays() : 0,
                            instrument.getLastSyncedAt(),
                            instrument.hasIcon(),
                            instrument.getIconUpdatedAt(),
                            latest == null ? providerFor(ticker).source() : latest.source());
                })
                .toList();
        return new MarketDataStatusResponse(
                ranges.stream().map(range -> providerFor(range.ticker()).source())
                        .distinct().collect(Collectors.joining(", ")),
                OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC),
                statuses);
    }

    @Transactional(readOnly = true)
    public TickerPricesResponse prices(String ticker, LocalDate from, LocalDate to) {
        var normalizedTicker = normalize(ticker);
        var instrument = instrumentRepository.findByTicker(normalizedTicker)
                .orElseThrow(() -> ApiException.notFound(
                        "PRECIOS_NO_ENCONTRADOS", "No hay datos guardados para " + normalizedTicker + "."));
        if (from.isAfter(to)) {
            throw new IllegalArgumentException("La fecha inicial no puede ser posterior a la fecha final.");
        }
        var prices = priceRepository.findByInstrumentAndPriceDateBetweenOrderByPriceDateAsc(instrument, from, to)
                .stream()
                .map(MarketPriceDaily::toBar)
                .toList();
        return new TickerPricesResponse(
                instrument.getTicker(), instrument.getName(), instrument.getCurrency(), instrument.getExchange(), prices);
    }

    /**
     * Proyecta el último cierre conocido sobre cada viernes para todos los
     * símbolos actuales, incluso antes de su primera operación en el libro.
     */
    @Transactional(readOnly = true)
    public MarketWeeklyClosesResponse weeklyCloses(Long portfolioId) {
        var ranges = ranges(portfolioService.getPortfolio(portfolioId));
        var instruments = instrumentsByTicker(ranges);
        var lastFriday = LocalDate.ofInstant(clock.instant(), BUSINESS_ZONE)
                .with(TemporalAdjusters.previousOrSame(DayOfWeek.FRIDAY));
        var pricesByTicker = new HashMap<String, TreeMap<LocalDate, PricePoint>>();
        if (!instruments.isEmpty()) {
            priceRepository.findPricePoints(instruments.values(), lastFriday).forEach(price -> pricesByTicker
                    .computeIfAbsent(price.ticker(), key -> new TreeMap<>()).put(price.priceDate(), price));
        }
        var fridays = Stream.iterate(MARKET_HISTORY_START.with(TemporalAdjusters.nextOrSame(DayOfWeek.FRIDAY)),
                friday -> !friday.isAfter(lastFriday), friday -> friday.plusWeeks(1)).toList();
        var complete = true;
        var series = new ArrayList<MarketTickerWeeklyCloses>();
        for (var range : ranges) {
            var ticker = range.ticker();
            var instrument = instrumentOrPlaceholder(instruments, ticker);
            var prices = pricesByTicker.getOrDefault(ticker, new TreeMap<>());
            var closes = new ArrayList<MarketWeeklyClosePoint>();
            for (var friday : fridays) {
                var entry = prices.floorEntry(friday);
                var price = entry == null ? null : entry.getValue();
                complete &= price != null;
                closes.add(new MarketWeeklyClosePoint(
                        friday,
                        price == null ? null : price.close(),
                        price == null ? null : price.priceDate(),
                        price != null && !price.finalClose()));
            }
            series.add(new MarketTickerWeeklyCloses(
                    ticker, instrument.getName(), instrument.getCurrency(), instrument.getSector(), closes));
        }
        return new MarketWeeklyClosesResponse(
                OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC),
                MARKET_HISTORY_START,
                lastFriday,
                series.size(),
                fridays.size(),
                complete,
                series);
    }

    @Transactional
    public MarketSectorResponse updateSector(String ticker, String sector) {
        var normalizedTicker = normalize(ticker);
        var instrument = instrumentRepository.findByTicker(normalizedTicker)
                .orElseGet(() -> new MarketInstrument(normalizedTicker));
        instrument.updateSector(sector);
        var saved = instrumentRepository.save(instrument);
        return new MarketSectorResponse(saved.getTicker(), saved.getSector());
    }

    /** Valida que el archivo sea una imagen PNG o JPEG pequeña antes de persistirla. */
    @Transactional
    public MarketTickerIconResponse updateIcon(String ticker, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Selecciona una imagen PNG o JPG.");
        }
        if (file.getSize() > 1024 * 1024) {
            throw new IllegalArgumentException("El ícono no puede superar 1 MB.");
        }
        var contentType = file.getContentType();
        if (!"image/png".equals(contentType) && !"image/jpeg".equals(contentType)) {
            throw new IllegalArgumentException("El ícono debe estar en formato PNG o JPG.");
        }
        try {
            var bytes = file.getBytes();
            var image = ImageIO.read(new ByteArrayInputStream(bytes));
            if (image == null || image.getWidth() > 2048 || image.getHeight() > 2048) {
                throw new IllegalArgumentException("La imagen no es válida o supera 2048 × 2048 píxeles.");
            }
            var normalizedTicker = normalize(ticker);
            var instrument = instrumentRepository.findByTicker(normalizedTicker)
                    .orElseGet(() -> new MarketInstrument(normalizedTicker));
            var updatedAt = OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
            instrument.updateIcon(bytes, contentType, updatedAt);
            instrumentRepository.save(instrument);
            return new MarketTickerIconResponse(normalizedTicker, true, updatedAt);
        } catch (IOException exception) {
            throw new IllegalArgumentException("No fue posible leer la imagen seleccionada.");
        }
    }

    @Transactional(readOnly = true)
    public MarketTickerIconFile icon(String ticker) {
        var instrument = instrumentRepository.findByTicker(normalize(ticker))
                .filter(MarketInstrument::hasIcon)
                .orElseThrow(() -> ApiException.notFound(
                        "PRECIOS_NO_ENCONTRADOS", "Este ticker no tiene un ícono configurado."));
        return new MarketTickerIconFile(instrument.getIconData(), instrument.getIconContentType());
    }

    @Transactional
    public MarketTickerIconResponse removeIcon(String ticker) {
        var normalizedTicker = normalize(ticker);
        var instrument = instrumentRepository.findByTicker(normalizedTicker)
                .orElseThrow(() -> ApiException.notFound("PRECIOS_NO_ENCONTRADOS", "El ticker no existe."));
        instrument.removeIcon();
        instrumentRepository.save(instrument);
        return new MarketTickerIconResponse(normalizedTicker, false, null);
    }

    private MarketDataSyncResponse syncRanges(List<PortfolioTickerRange> tickerRanges) {
        if (tickerRanges.isEmpty()) {
            return new MarketDataSyncResponse(0, 0, 0,
                    "No hay tickers en el portafolio. Importa operaciones antes de actualizar precios.", List.of());
        }
        var results = new ArrayList<TickerSyncResult>();
        var totalStored = 0;
        var successful = 0;
        var toExclusive = LocalDate.ofInstant(clock.instant(), BUSINESS_ZONE).plusDays(1);
        for (var range : tickerRanges) {
            var ticker = range.ticker();
            var provider = providerFor(ticker);
            var instrument = instrumentRepository.findByTicker(ticker);
            var firstDate = range.firstOperationDate();
            var from = instrument.flatMap(priceRepository::findTopByInstrumentOrderByPriceDateDesc)
                    .filter(price -> provider.source().equals(price.getSource()))
                    .map(MarketPriceDaily::getPriceDate)
                    .orElse(firstDate.isBefore(MARKET_HISTORY_START) ? firstDate : MARKET_HISTORY_START);
            if (DOLLAR.equals(ticker) && instrument.flatMap(dollar -> priceRepository
                    .findTopByInstrumentAndPriceDateLessThanEqualOrderByPriceDateDesc(dollar, firstDate)).isEmpty()) {
                // Incluye la semana anterior para que una operación de fin de semana use el cierre previo.
                var historicalStart = firstDate.minusDays(7);
                if (historicalStart.isBefore(from)) from = historicalStart;
            }
            try {
                var series = provider.fetchDaily(ticker, from, toExclusive);
                var stored = persistenceService.save(series, provider.source());
                totalStored += stored;
                successful++;
                var message = stored == 0 ? "El proveedor no devolvió cierres para el rango." : "Precios actualizados.";
                if (provider == stockAnalysisProvider && !series.bars().isEmpty()
                        && series.bars().getFirst().date().isAfter(from)) {
                    message += " Stock Analysis solo cubre desde " + series.bars().getFirst().date()
                            + "; los precios anteriores se conservan.";
                }
                results.add(new TickerSyncResult(ticker, true, stored, message));
            } catch (RuntimeException exception) {
                var message = exception.getMessage() == null || exception.getMessage().isBlank()
                        ? "No fue posible consultar este ticker."
                        : exception.getMessage();
                results.add(new TickerSyncResult(ticker, false, 0, message));
            }
        }
        var message = successful == tickerRanges.size()
                ? "Datos de mercado actualizados correctamente."
                : "La actualización terminó con novedades en uno o más tickers.";
        return new MarketDataSyncResponse(tickerRanges.size(), successful, totalStored, message, results);
    }

    /** Tickers del portafolio y, si tiene movimientos en USD, la tasa COP=X desde el primero de ellos. */
    private List<PortfolioTickerRange> ranges(Portfolio portfolio) {
        return withDollar(operationRepository.findPortfolioTickerRanges(portfolio),
                operationRepository.firstUsdOperationDate(portfolio));
    }

    private static List<PortfolioTickerRange> withDollar(List<PortfolioTickerRange> ranges, Optional<LocalDate> firstUsdDate) {
        if (firstUsdDate.isEmpty() || ranges.stream().anyMatch(range -> DOLLAR.equals(range.ticker()))) {
            return ranges;
        }
        var result = new ArrayList<>(ranges);
        result.add(new PortfolioTickerRange(DOLLAR, firstUsdDate.get()));
        return result;
    }

    private Map<String, MarketInstrument> instrumentsByTicker(List<PortfolioTickerRange> ranges) {
        return instrumentRepository.findByTickerIn(ranges.stream().map(PortfolioTickerRange::ticker).toList()).stream()
                .collect(Collectors.toMap(MarketInstrument::getTicker, Function.identity()));
    }

    /** Un ticker aún sin instrumento se muestra sin metadatos, con su sector sugerido y sin ícono. */
    private static MarketInstrument instrumentOrPlaceholder(Map<String, MarketInstrument> instruments, String ticker) {
        var instrument = instruments.get(ticker);
        return instrument == null ? new MarketInstrument(ticker) : instrument;
    }

    private MarketDataProvider providerFor(String ticker) {
        return "NUCO.CL".equals(ticker) ? stockAnalysisProvider : yahooProvider;
    }

    private static String normalize(String ticker) {
        return ticker.trim().toUpperCase(Locale.ROOT);
    }

    /** Resumen de cobertura disponible para todos los activos del portafolio. */
    public record MarketDataStatusResponse(String source, OffsetDateTime checkedAt, List<MarketTickerStatus> tickers) {
    }

    /** Estado de actualización y último cierre disponible para un ticker. */
    public record MarketTickerStatus(
            String ticker,
            String name,
            String currency,
            String exchange,
            String sector,
            LocalDate firstOperationDate,
            LocalDate lastPriceDate,
            BigDecimal lastClose,
            boolean provisional,
            long storedDays,
            OffsetDateTime lastSyncedAt,
            boolean hasIcon,
            OffsetDateTime iconUpdatedAt,
            String source) {
    }

    /** Serie de precios diarios devuelta al cliente para un único ticker. */
    public record TickerPricesResponse(
            String ticker, String name, String currency, String exchange, List<DailyMarketBar> prices) {
    }

    /** Matriz de cierres semanales desde la fecha base del histórico. */
    public record MarketWeeklyClosesResponse(
            OffsetDateTime calculatedAt,
            LocalDate from,
            LocalDate to,
            int tickerCount,
            int weekCount,
            boolean complete,
            List<MarketTickerWeeklyCloses> tickers) {
    }

    /** Serie de viernes para uno de los tickers registrados en el portafolio. */
    public record MarketTickerWeeklyCloses(
            String ticker, String name, String currency, String sector, List<MarketWeeklyClosePoint> closes) {
    }

    /** Último cierre disponible para un viernes calendario. */
    public record MarketWeeklyClosePoint(
            LocalDate weekEnding, BigDecimal closePrice, LocalDate priceDate, boolean provisional) {
    }

    /** Sector vigente de un instrumento. */
    public record MarketSectorResponse(String ticker, String sector) {
    }

    /** Confirma el estado del ícono editable de un ticker. */
    public record MarketTickerIconResponse(String ticker, boolean hasIcon, OffsetDateTime updatedAt) {
    }

    /** Contenido binario y tipo MIME de un ícono guardado. */
    public record MarketTickerIconFile(byte[] content, String contentType) {
    }
}
