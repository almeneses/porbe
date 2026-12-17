package com.porbe.app.pocket;

import com.porbe.app.auth.ApiException;
import com.porbe.app.market.MarketInstrumentRepository;
import com.porbe.app.market.MarketPriceDaily;
import com.porbe.app.market.MarketPriceDailyRepository;
import com.porbe.app.portfolio.Portfolio;
import com.porbe.app.portfolio.PortfolioHistoryService;
import com.porbe.app.portfolio.PortfolioPositionResponse;
import com.porbe.app.portfolio.PortfolioService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Administra bolsillos y CDTs y calcula su rendimiento a una fecha. */
@Service
public class PortfolioPocketService {

    private static final ZoneId BUSINESS_ZONE = ZoneId.of("America/Bogota");
    private static final int MONEY_SCALE = 2;
    private static final int AMOUNT_SCALE = 8;
    private static final BigDecimal MAX_RATE = new BigDecimal("1000");

    private final PortfolioPocketRepository repository;
    private final PortfolioService portfolioService;
    private final PortfolioHistoryService valuationService;
    private final MarketInstrumentRepository instrumentRepository;
    private final MarketPriceDailyRepository priceRepository;
    private final Clock clock;

    public PortfolioPocketService(
            PortfolioPocketRepository repository,
            PortfolioService portfolioService,
            PortfolioHistoryService valuationService,
            MarketInstrumentRepository instrumentRepository,
            MarketPriceDailyRepository priceRepository,
            Clock clock) {
        this.repository = repository;
        this.portfolioService = portfolioService;
        this.valuationService = valuationService;
        this.instrumentRepository = instrumentRepository;
        this.priceRepository = priceRepository;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<PocketResponse> list(Long portfolioId) {
        var portfolio = portfolioService.getPortfolio(portfolioId);
        var today = today();
        var fx = fxAt(today);
        return repository.findAllByPortfolioOrderByStartDateAscIdAsc(portfolio).stream()
                .map(pocket -> response(pocket, today, fx))
                .toList();
    }

    @Transactional
    public PocketResponse create(Long portfolioId, PocketRequest request) {
        var data = validate(request);
        var portfolio = portfolioService.getPortfolio(portfolioId);
        ensureFunded(portfolio, data, null);
        return response(repository.save(new PortfolioPocket(portfolio, data.name(), data.type(), data.currency(),
                data.principal(), data.annualRate(), data.startDate(), data.termDays())));
    }

    @Transactional
    public PocketResponse update(Long portfolioId, Long id, PocketRequest request) {
        var pocket = find(portfolioId, id);
        if (pocket.isClosed()) {
            throw new IllegalArgumentException("Un bolsillo cerrado no se puede modificar.");
        }
        var data = validate(request);
        ensureFunded(pocket.getPortfolio(), data, pocket.getId());
        pocket.update(data.name(), data.type(), data.currency(), data.principal(), data.annualRate(), data.startDate(),
                data.termDays());
        return response(repository.save(pocket));
    }

    @Transactional
    public PocketResponse close(Long portfolioId, Long id) {
        var pocket = find(portfolioId, id);
        if (pocket.isClosed()) {
            throw new IllegalArgumentException("El bolsillo ya está cerrado.");
        }
        pocket.close(OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC));
        return response(repository.save(pocket));
    }

    /**
     * Elimina el bolsillo y, con él, su rendimiento: el informe se recalcula sin ese ingreso.
     * Ejecutar el archivo de prueba de la suite asume esta regla: no hay rendimiento huérfano.
     */
    @Transactional
    public void delete(Long portfolioId, Long id) {
        repository.delete(find(portfolioId, id));
    }

    /**
     * El principal no puede superar el efectivo disponible en esa moneda. En USD el disponible es
     * la posición COP=X más el rendimiento ya liquidado de bolsillos USD; solo comprometen capital
     * los bolsillos abiertos de la misma moneda.
     */
    private void ensureFunded(Portfolio portfolio, ValidatedPocket data, Long currentPocketId) {
        var summary = valuationService.currentSummary(portfolio.getId());
        var available = "USD".equals(data.currency())
                ? summary.positions().stream()
                        .filter(position -> "COP=X".equals(position.ticker()))
                        .map(PortfolioPositionResponse::quantity)
                        .findFirst()
                        .orElse(BigDecimal.ZERO)
                        .add(summary.pocketCashUsd() == null ? BigDecimal.ZERO : summary.pocketCashUsd())
                : summary.cashBalance();
        var committed = repository.findAllByPortfolioOrderByStartDateAscIdAsc(portfolio).stream()
                .filter(pocket -> !pocket.isClosed())
                .filter(pocket -> !pocket.getId().equals(currentPocketId))
                .filter(pocket -> pocket.getCurrency().equals(data.currency()))
                .map(PortfolioPocket::getPrincipal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (committed.add(data.principal()).compareTo(available) > 0) {
            throw new IllegalArgumentException(
                    "El portafolio no tiene suficiente efectivo en " + data.currency() + " para ese principal.");
        }
    }

    private PortfolioPocket find(Long portfolioId, Long id) {
        var portfolio = portfolioService.getPortfolio(portfolioId);
        return repository.findById(id)
                .filter(pocket -> pocket.getPortfolio().getId().equals(portfolio.getId()))
                .orElseThrow(() -> ApiException.notFound(
                        "BOLSILLO_NO_ENCONTRADO", "El bolsillo no existe en el portafolio seleccionado."));
    }

    private PocketResponse response(PortfolioPocket pocket) {
        return response(pocket, today(), fxAt(today()));
    }

    private PocketResponse response(PortfolioPocket pocket, LocalDate today, MarketPriceDaily fx) {
        var accruedYield = pocket.yieldAt(today);
        var balance = pocket.balanceAt(today);
        var dailyYield = pocket.dailyYieldAt(today);
        return new PocketResponse(
                pocket.getId(),
                pocket.getName(),
                pocket.getType().name(),
                pocket.getType().label(),
                pocket.getCurrency(),
                pocket.getPrincipal().setScale(AMOUNT_SCALE, RoundingMode.HALF_UP),
                pocket.getAnnualRate().stripTrailingZeros(),
                pocket.getStartDate(),
                pocket.getTermDays(),
                pocket.maturityDate(),
                pocket.statusAt(today).name(),
                pocket.daysAccruedAt(today),
                Math.max(0, pocket.getTermDays() - pocket.daysAccruedAt(today)),
                accruedYield,
                baseValue(pocket, accruedYield, fx),
                balance,
                baseValue(pocket, balance, fx),
                dailyYield,
                baseValue(pocket, dailyYield, fx),
                pocket.getClosedAt(),
                true);
    }

    private BigDecimal baseValue(PortfolioPocket pocket, BigDecimal amount, MarketPriceDaily fx) {
        if (amount.signum() == 0) {
            return BigDecimal.ZERO.setScale(MONEY_SCALE);
        }
        if ("COP".equals(pocket.getCurrency())) {
            return amount.setScale(MONEY_SCALE, RoundingMode.HALF_UP);
        }
        return fx == null ? null : amount.multiply(fx.getClose()).setScale(MONEY_SCALE, RoundingMode.HALF_UP);
    }

    private MarketPriceDaily fxAt(LocalDate date) {
        return instrumentRepository.findByTicker("COP=X")
                .flatMap(instrument -> priceRepository.findTopByInstrumentAndPriceDateLessThanEqualOrderByPriceDateDesc(
                        instrument, date))
                .orElse(null);
    }

    private LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), BUSINESS_ZONE);
    }

    private ValidatedPocket validate(PocketRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Envia los datos del bolsillo.");
        }
        var name = request.name() == null ? "" : request.name().trim();
        if (name.isBlank()) {
            throw new IllegalArgumentException("Escribe un nombre para el bolsillo.");
        }
        if (name.length() > 120) {
            throw new IllegalArgumentException("El nombre no puede superar 120 caracteres.");
        }
        var type = PocketType.from(request.type())
                .orElseThrow(() -> new IllegalArgumentException("Selecciona bolsillo o CDT."));
        var currency = request.currency() == null ? "" : request.currency().trim().toUpperCase(Locale.ROOT);
        if (!"COP".equals(currency) && !"USD".equals(currency)) {
            throw new IllegalArgumentException("La moneda debe ser COP o USD.");
        }
        var principal = request.principal();
        if (principal == null || principal.signum() <= 0) {
            throw new IllegalArgumentException("El monto debe ser mayor que cero.");
        }
        if (principal.stripTrailingZeros().scale() > AMOUNT_SCALE) {
            throw new IllegalArgumentException("El monto admite máximo 8 decimales.");
        }
        var rate = request.annualRate();
        if (rate == null || rate.signum() < 0 || rate.compareTo(MAX_RATE) > 0) {
            throw new IllegalArgumentException("La tasa EA debe estar entre 0 y 1000 %.");
        }
        if (rate.stripTrailingZeros().scale() > 6) {
            throw new IllegalArgumentException("La tasa admite máximo 6 decimales.");
        }
        var startDate = request.startDate();
        if (startDate == null) {
            throw new IllegalArgumentException("La fecha de inicio es obligatoria.");
        }
        if (startDate.isAfter(today())) {
            throw new IllegalArgumentException("La fecha de inicio no puede estar en el futuro.");
        }
        if (request.termDays() == null || request.termDays() < 1 || request.termDays() > 3650) {
            throw new IllegalArgumentException("El plazo debe estar entre 1 y 3650 días.");
        }
        return new ValidatedPocket(name, type, currency, principal, rate, startDate, request.termDays());
    }

    private record ValidatedPocket(
            String name,
            PocketType type,
            String currency,
            BigDecimal principal,
            BigDecimal annualRate,
            LocalDate startDate,
            int termDays) {
    }

    /** Datos editables de un bolsillo o CDT. */
    public record PocketRequest(
            String name,
            String type,
            String currency,
            BigDecimal principal,
            BigDecimal annualRate,
            LocalDate startDate,
            Integer termDays) {
    }

    /** Vista calculada de un bolsillo para la interfaz. */
    public record PocketResponse(
            Long id,
            String name,
            String type,
            String typeLabel,
            String currency,
            BigDecimal principal,
            BigDecimal annualRate,
            LocalDate startDate,
            int termDays,
            LocalDate maturityDate,
            String status,
            int daysAccrued,
            int daysRemaining,
            BigDecimal accruedYield,
            BigDecimal accruedYieldBase,
            BigDecimal balance,
            BigDecimal balanceBase,
            BigDecimal dailyYield,
            BigDecimal dailyYieldBase,
            OffsetDateTime closedAt,
            boolean deletable) {
    }
}
