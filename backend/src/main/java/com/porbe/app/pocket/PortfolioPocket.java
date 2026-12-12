package com.porbe.app.pocket;

import com.porbe.app.portfolio.Portfolio;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * Principal colocado en un bolsillo o CDT. El rendimiento se devenga día a día
 * con la tasa efectiva anual y se capitaliza; el principal sigue siendo parte
 * del efectivo del portafolio y aquí solo se acumula el rendimiento.
 */
@Entity
@Table(name = "portfolio_pocket")
public class PortfolioPocket {

    private static final int MONEY_SCALE = 8;
    private static final int DAYS_PER_YEAR = 365;
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("America/Bogota");

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "portfolio_id", nullable = false)
    private Portfolio portfolio;

    @Column(nullable = false, length = 120)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "pocket_type", nullable = false, length = 20)
    private PocketType type;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(nullable = false, precision = 24, scale = 8)
    private BigDecimal principal;

    /** Tasa efectiva anual en porcentaje: 11,5 significa 11,5 % EA. */
    @Column(name = "annual_rate", nullable = false, precision = 9, scale = 6)
    private BigDecimal annualRate;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "term_days", nullable = false)
    private int termDays;

    @Column(name = "closed_at")
    private OffsetDateTime closedAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    protected PortfolioPocket() {
    }

    public PortfolioPocket(
            Portfolio portfolio,
            String name,
            PocketType type,
            String currency,
            BigDecimal principal,
            BigDecimal annualRate,
            LocalDate startDate,
            int termDays) {
        this.portfolio = portfolio;
        this.name = name;
        this.type = type;
        this.currency = currency;
        this.principal = principal;
        this.annualRate = annualRate;
        this.startDate = startDate;
        this.termDays = termDays;
    }

    public void update(
            String name,
            PocketType type,
            String currency,
            BigDecimal principal,
            BigDecimal annualRate,
            LocalDate startDate,
            int termDays) {
        if (isClosed()) {
            throw new IllegalStateException("Un bolsillo cerrado no se puede modificar.");
        }
        this.name = name;
        this.type = type;
        this.currency = currency;
        this.principal = principal;
        this.annualRate = annualRate;
        this.startDate = startDate;
        this.termDays = termDays;
    }

    /** Cierra el bolsillo; a partir de ese día deja de devengar. */
    public void close(OffsetDateTime at) {
        if (isClosed()) {
            throw new IllegalStateException("El bolsillo ya está cerrado.");
        }
        if (businessDate(at).isBefore(startDate)) {
            throw new IllegalArgumentException("El cierre no puede ser anterior al inicio del bolsillo.");
        }
        this.closedAt = at;
    }

    public LocalDate maturityDate() {
        return startDate.plusDays(termDays);
    }

    /** Fecha de negocio del cierre; el timestamp puede venir en UTC. */
    public LocalDate closedDate() {
        return closedAt == null ? null : businessDate(closedAt);
    }

    private LocalDate businessDate(OffsetDateTime instant) {
        return instant.atZoneSameInstant(BUSINESS_ZONE).toLocalDate();
    }

    public PocketStatus statusAt(LocalDate date) {
        if (isClosed()) {
            return PocketStatus.CLOSED;
        }
        return date.isBefore(maturityDate()) ? PocketStatus.ACTIVE : PocketStatus.MATURED;
    }

    /** Días efectivos de rendimiento, recortados por el plazo y por el cierre. */
    public int daysAccruedAt(LocalDate date) {
        if (date.isBefore(startDate)) {
            return 0;
        }
        var end = date.isBefore(maturityDate()) ? date : maturityDate();
        if (closedAt != null && closedDate().isBefore(end)) {
            end = closedDate();
        }
        var days = ChronoUnit.DAYS.between(startDate, end);
        return (int) Math.max(0, Math.min(termDays, days));
    }

    /** Saldo capitalizado a la fecha: principal × (1 + EA)^(días/365). */
    public BigDecimal balanceAt(LocalDate date) {
        var principalValue = principal.setScale(MONEY_SCALE, RoundingMode.HALF_UP);
        var days = daysAccruedAt(date);
        if (days == 0 || annualRate.signum() == 0) {
            return principalValue;
        }
        var factor = Math.pow(1 + annualRate.doubleValue() / 100.0, days / (double) DAYS_PER_YEAR);
        return principal.multiply(BigDecimal.valueOf(factor)).setScale(MONEY_SCALE, RoundingMode.HALF_UP);
    }

    /** Rendimiento acumulado; nunca negativo. */
    public BigDecimal yieldAt(LocalDate date) {
        var yield = balanceAt(date).subtract(principal);
        return yield.signum() <= 0 ? BigDecimal.ZERO.setScale(MONEY_SCALE) : yield.setScale(MONEY_SCALE, RoundingMode.HALF_UP);
    }

    public BigDecimal dailyYieldAt(LocalDate date) {
        if (date.isBefore(startDate) || !date.isBefore(maturityDate()) || isClosed()) {
            return BigDecimal.ZERO.setScale(MONEY_SCALE);
        }
        var dailyFactor = Math.pow(1 + annualRate.doubleValue() / 100.0, 1.0 / DAYS_PER_YEAR) - 1.0;
        return balanceAt(date).multiply(BigDecimal.valueOf(dailyFactor)).setScale(MONEY_SCALE, RoundingMode.HALF_UP);
    }

    public boolean isClosed() {
        return closedAt != null;
    }

    public Long getId() {
        return id;
    }

    public Portfolio getPortfolio() {
        return portfolio;
    }

    public String getName() {
        return name;
    }

    public PocketType getType() {
        return type;
    }

    public String getCurrency() {
        return currency;
    }

    public BigDecimal getPrincipal() {
        return principal;
    }

    public BigDecimal getAnnualRate() {
        return annualRate;
    }

    public LocalDate getStartDate() {
        return startDate;
    }

    public int getTermDays() {
        return termDays;
    }

    public OffsetDateTime getClosedAt() {
        return closedAt;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }
}
