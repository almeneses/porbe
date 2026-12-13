package com.porbe.app.report;

import com.porbe.app.portfolio.Portfolio;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/** Informe generado y sus artefactos binarios para descarga y entrega posterior. */
@Entity
@Table(name = "portfolio_report")
public class PortfolioReport {

    public static final String GENERATING = "GENERATING";
    public static final String READY = "READY";
    public static final String FAILED = "FAILED";
    public static final String DELIVERY_NOT_CONFIGURED = "NOT_CONFIGURED";
    public static final String DELIVERY_PENDING = "PENDING";
    public static final String DELIVERY_SENT = "SENT";
    public static final String DELIVERY_FAILED = "FAILED";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "portfolio_id", nullable = false)
    private Portfolio portfolio;

    @Column(name = "portfolio_name", nullable = false, length = 120)
    private String portfolioName;

    @Column(name = "report_from", nullable = false)
    private LocalDate from;

    @Column(name = "report_to", nullable = false)
    private LocalDate to;

    @Column(name = "baseline_date", nullable = false)
    private LocalDate baselineDate;

    @Column(name = "valuation_date", nullable = false)
    private LocalDate valuationDate;

    @Column(name = "base_currency", nullable = false, length = 3)
    private String baseCurrency;

    @Column(name = "trigger_type", nullable = false, length = 20)
    private String triggerType;

    @Column(nullable = false, length = 20)
    private String status;

    @Column(name = "generated_by", nullable = false, length = 120)
    private String generatedBy;

    @Column(name = "valuation_complete", nullable = false)
    private boolean valuationComplete;

    @Column(name = "provisional_prices", nullable = false)
    private int provisionalPrices;

    @Column(name = "image_data")
    private byte[] imageData;

    @Column(name = "pdf_data")
    private byte[] pdfData;

    @Column(name = "image_size", nullable = false)
    private int imageSize;

    @Column(name = "pdf_size", nullable = false)
    private int pdfSize;

    @Column(name = "delivery_status", nullable = false, length = 30)
    private String deliveryStatus;

    @Column(name = "delivery_message", length = 500)
    private String deliveryMessage;

    @Column(name = "error_message", length = 1000)
    private String errorMessage;

    @Column(name = "generated_at")
    private OffsetDateTime generatedAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    protected PortfolioReport() {
    }

    public PortfolioReport(Portfolio portfolio, PortfolioReportData data, String triggerType, String generatedBy) {
        this.portfolio = portfolio;
        this.portfolioName = data.portfolioName();
        this.from = data.from();
        this.to = data.to();
        this.baselineDate = data.baselineDate();
        this.valuationDate = data.valuationDate();
        this.baseCurrency = data.baseCurrency();
        this.triggerType = triggerType;
        this.status = GENERATING;
        this.generatedBy = generatedBy;
        this.valuationComplete = data.valuationComplete();
        this.provisionalPrices = data.provisionalPrices();
        this.deliveryStatus = DELIVERY_NOT_CONFIGURED;
        this.deliveryMessage = "WhatsApp Web todavía no ha enviado este informe.";
    }

    /** Un informe solo pasa a listo desde la generación y con ambos artefactos. */
    public void markReady(byte[] imageData, byte[] pdfData, OffsetDateTime generatedAt) {
        requireStatus(GENERATING, "marcar como listo");
        if (imageData == null || imageData.length == 0 || pdfData == null || pdfData.length == 0) {
            throw new IllegalStateException("Un informe listo debe incluir imagen y PDF.");
        }
        this.imageData = imageData;
        this.pdfData = pdfData;
        this.imageSize = imageData.length;
        this.pdfSize = pdfData.length;
        this.generatedAt = generatedAt;
        this.status = READY;
        this.errorMessage = null;
    }

    /** Una generación interrumpida termina fallida; un informe listo no se degrada. */
    public void markFailed(String message) {
        requireStatus(GENERATING, "marcar como fallido");
        this.status = FAILED;
        this.errorMessage = shorten(
                message == null || message.isBlank() ? "No fue posible generar el informe." : message,
                1000);
    }

    /** La entrega solo existe sobre informes listos y conserva el último resultado. */
    public void markDelivery(String status, String message) {
        requireStatus(READY, "registrar una entrega");
        this.deliveryStatus = status;
        this.deliveryMessage = shorten(message, 500);
    }

    public boolean isGenerating() {
        return GENERATING.equals(status);
    }

    private void requireStatus(String expected, String action) {
        if (!expected.equals(status)) {
            throw new IllegalStateException(
                    "No se puede " + action + " un informe en estado " + status + ".");
        }
    }

    private String shorten(String value, int limit) {
        return value == null || value.length() <= limit ? value : value.substring(0, limit);
    }

    /** Metadatos para el historial; misma forma que la proyección de {@link PortfolioReportRepository#listRecent}. */
    PortfolioReportListItem toListItem() {
        return new PortfolioReportListItem(id, portfolio.getId(), portfolioName, from, to, valuationDate, baseCurrency,
                triggerType, status, generatedBy, valuationComplete, provisionalPrices, imageSize, pdfSize,
                deliveryStatus, deliveryMessage, errorMessage, generatedAt, createdAt);
    }

    /** Nombre sugerido para la descarga o el adjunto, p. ej. {@code informe_portafolio_2026-01-05_2026-01-09.png}. */
    String filename(String extension) {
        return "informe_portafolio_" + from + "_" + to + "." + extension;
    }

    public Long getId() { return id; }
    public Portfolio getPortfolio() { return portfolio; }
    public String getPortfolioName() { return portfolioName; }
    public LocalDate getFrom() { return from; }
    public LocalDate getTo() { return to; }
    public String getStatus() { return status; }
    public byte[] getImageData() { return imageData; }
    public byte[] getPdfData() { return pdfData; }
    public String getDeliveryStatus() { return deliveryStatus; }
    public String getDeliveryMessage() { return deliveryMessage; }
    public String getErrorMessage() { return errorMessage; }
}
