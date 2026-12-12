package com.porbe.app.report;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Duration;
import java.time.OffsetDateTime;

/** Intento de entrega de un informe a un destinatario concreto. */
@Entity
@Table(name = "portfolio_report_delivery")
public class PortfolioReportDelivery {

    public static final String PENDING = "PENDING";
    public static final String SENT = "SENT";
    public static final String FAILED = "FAILED";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "report_id", nullable = false)
    private PortfolioReport report;

    @Column(name = "phone_number", nullable = false, length = 15)
    private String phoneNumber;

    @Column(name = "recipient_name", nullable = false, length = 80)
    private String recipientName;

    @Column(nullable = false, length = 20)
    private String status;

    @Column(length = 500)
    private String message;

    @Column(name = "attempted_at", nullable = false)
    private OffsetDateTime attemptedAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    protected PortfolioReportDelivery() {
    }

    PortfolioReportDelivery(PortfolioReport report, WhatsAppRecipient recipient, OffsetDateTime now) {
        this.report = report;
        this.phoneNumber = recipient.getPhoneNumber();
        this.recipientName = recipient.getName();
        this.status = PENDING;
        this.message = "Enviando el informe por WhatsApp Web…";
        this.attemptedAt = now;
        this.updatedAt = now;
    }

    /** Reclama el destinatario; solo se llama cuando no hay un envío vigente. */
    void markPending(OffsetDateTime now) {
        if (SENT.equals(status)) {
            throw new IllegalStateException("El informe ya fue enviado a este destinatario.");
        }
        this.status = PENDING;
        this.message = "Enviando el informe por WhatsApp Web…";
        this.attemptedAt = now;
        this.updatedAt = now;
    }

    void markSent(String message, OffsetDateTime now) {
        if (!PENDING.equals(status)) {
            throw new IllegalStateException("Solo un envío pendiente puede confirmarse.");
        }
        this.status = SENT;
        this.message = shorten(message, 500);
        this.updatedAt = now;
    }

    public void markFailed(String message, OffsetDateTime now) {
        if (!PENDING.equals(status)) {
            throw new IllegalStateException("Solo un envío pendiente puede marcarse fallido.");
        }
        this.status = FAILED;
        this.message = shorten(
                message == null || message.isBlank() ? "No fue posible entregar el informe." : message,
                500);
        this.updatedAt = now;
    }

    /** Un PENDING más viejo que el arriendo se considera interrumpido y se puede reintentar. */
    boolean isStale(OffsetDateTime now, Duration lease) {
        return PENDING.equals(status) && attemptedAt.isBefore(now.minus(lease));
    }

    boolean isSent() {
        return SENT.equals(status);
    }

    boolean isPending() {
        return PENDING.equals(status);
    }

    private String shorten(String value, int limit) {
        return value == null || value.length() <= limit ? value : value.substring(0, limit);
    }

    public Long getId() {
        return id;
    }

    public String getPhoneNumber() {
        return phoneNumber;
    }

    public String getRecipientName() {
        return recipientName;
    }

    public String getStatus() {
        return status;
    }

    public String getMessage() {
        return message;
    }

    public OffsetDateTime getAttemptedAt() {
        return attemptedAt;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }
}
