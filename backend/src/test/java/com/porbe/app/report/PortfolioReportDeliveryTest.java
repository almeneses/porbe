package com.porbe.app.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.porbe.app.PorbeApplication;
import com.porbe.app.portfolio.Portfolio;
import com.porbe.app.portfolio.PortfolioService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** La entrega reintenta solo a quien falta y no repite un envío confirmado. */
@SpringBootTest(classes = PorbeApplication.class)
class PortfolioReportDeliveryTest {

    @Autowired private PortfolioReportService service;
    @Autowired private PortfolioReportRepository reportRepository;
    @Autowired private PortfolioReportDeliveryRepository deliveryRepository;
    @Autowired private WhatsAppRecipientRepository recipientRepository;
    @Autowired private PortfolioService portfolioService;
    @MockitoBean private PortfolioReportDeliveryProvider provider;

    private PortfolioReport report;
    private WhatsAppRecipient first;
    private WhatsAppRecipient second;

    @BeforeEach
    void setUp() {
        deliveryRepository.deleteAll();
        reportRepository.deleteAll();
        recipientRepository.deleteAll();
        var portfolio = portfolioService.getOrCreateDefaultPortfolio();
        report = reportRepository.save(report(portfolio));
        report.markReady(new byte[] {1}, new byte[] {1}, OffsetDateTime.now());
        report = reportRepository.save(report);
        first = recipientRepository.save(new WhatsAppRecipient("Primero", "573001111111", true, "test"));
        second = recipientRepository.save(new WhatsAppRecipient("Segundo", "573002222222", true, "test"));
        when(provider.configured()).thenReturn(true);
    }

    @AfterEach
    void cleanDatabase() {
        deliveryRepository.deleteAll();
        reportRepository.deleteAll();
        recipientRepository.deleteAll();
    }

    @Test
    void retriesOnlyTheRecipientThatDidNotReceiveTheReport() {
        when(provider.deliver(any(PortfolioReport.class), eq(first.getPhoneNumber())))
                .thenThrow(new WhatsAppDeliveryException("falló"));
        when(provider.deliver(any(PortfolioReport.class), eq(second.getPhoneNumber())))
                .thenReturn(new PortfolioReportDeliveryResult("SENT", "enviado"));

        var partial = service.deliverToActiveRecipients(report.getId());
        assertThat(partial.deliveryStatus()).isEqualTo(PortfolioReport.DELIVERY_FAILED);
        assertThat(partial.deliveryMessage()).contains("1 de 2");
        assertThat(statusOf(first)).isEqualTo(PortfolioReportDelivery.FAILED);
        assertThat(statusOf(second)).isEqualTo(PortfolioReportDelivery.SENT);

        when(provider.deliver(any(PortfolioReport.class), eq(first.getPhoneNumber())))
                .thenReturn(new PortfolioReportDeliveryResult("SENT", "enviado"));
        var retried = service.deliverToActiveRecipients(report.getId());

        assertThat(retried.deliveryStatus()).isEqualTo(PortfolioReport.DELIVERY_SENT);
        assertThat(retried.deliveryMessage()).contains("2 de 2");
        verify(provider, times(2)).deliver(any(PortfolioReport.class), eq(first.getPhoneNumber()));
        verify(provider, times(1)).deliver(any(PortfolioReport.class), eq(second.getPhoneNumber()));

        service.deliverToActiveRecipients(report.getId());
        verify(provider, times(2)).deliver(any(PortfolioReport.class), eq(first.getPhoneNumber()));
        verify(provider, times(1)).deliver(any(PortfolioReport.class), eq(second.getPhoneNumber()));
    }

    @Test
    void marksTheReportAsSentOnlyWhenEveryActiveRecipientHasIt() {
        when(provider.deliver(any(PortfolioReport.class), any()))
                .thenReturn(new PortfolioReportDeliveryResult("SENT", "enviado"));

        var result = service.deliverToActiveRecipients(report.getId());

        assertThat(result.deliveryStatus()).isEqualTo(PortfolioReport.DELIVERY_SENT);
        assertThat(deliveryRepository.findByReportId(report.getId()))
                .extracting(PortfolioReportDelivery::getStatus)
                .containsOnly(PortfolioReportDelivery.SENT);
    }

    private String statusOf(WhatsAppRecipient recipient) {
        return deliveryRepository.findByReportIdAndPhoneNumber(report.getId(), recipient.getPhoneNumber())
                .orElseThrow()
                .getStatus();
    }

    private PortfolioReport report(Portfolio portfolio) {
        var from = LocalDate.of(2026, 12, 7);
        var to = LocalDate.of(2026, 12, 11);
        var data = new PortfolioReportData(
                portfolio.getId(), portfolio.getName(), from, to, from, to, "COP",
                BigDecimal.ZERO, null, null, null,
                BigDecimal.ZERO, BigDecimal.ZERO, null, null,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                0, List.of(), List.of(), List.of(), List.of(), List.of(), List.of(),
                true, 0, 0, null, List.of());
        return new PortfolioReport(portfolio, data, "MANUAL", "test");
    }
}
