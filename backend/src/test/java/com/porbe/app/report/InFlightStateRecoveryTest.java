package com.porbe.app.report;

import static org.assertj.core.api.Assertions.assertThat;

import com.porbe.app.PorbeApplication;
import com.porbe.app.market.MarketDataSchedule;
import com.porbe.app.market.MarketDataScheduleRepository;
import com.porbe.app.portfolio.Portfolio;
import com.porbe.app.portfolio.PortfolioService;
import com.porbe.app.system.InFlightStateRecovery;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/** Reconciliación de las ejecuciones que un reinicio deja a medias. */
@SpringBootTest(classes = PorbeApplication.class)
class InFlightStateRecoveryTest {

    @Autowired private InFlightStateRecovery recovery;
    @Autowired private PortfolioReportRepository reportRepository;
    @Autowired private PortfolioReportDeliveryRepository deliveryRepository;
    @Autowired private PortfolioReportScheduleRepository reportScheduleRepository;
    @Autowired private MarketDataScheduleRepository marketScheduleRepository;
    @Autowired private PortfolioService portfolioService;

    private Portfolio portfolio;

    @BeforeEach
    void cleanDatabase() {
        deliveryRepository.deleteAll();
        reportRepository.deleteAll();
        reportScheduleRepository.deleteAll();
        marketScheduleRepository.deleteAll();
        portfolio = portfolioService.getOrCreateDefaultPortfolio();
    }

    @AfterEach
    void removeRows() {
        deliveryRepository.deleteAll();
        reportRepository.deleteAll();
        reportScheduleRepository.deleteAll();
        marketScheduleRepository.deleteAll();
    }

    @Test
    void closesReportsAndSchedulesLeftRunningByAnInterruptedProcess() {
        var generating = reportRepository.save(report(portfolio));
        var delivering = reportRepository.save(report(portfolio));
        delivering.markReady(new byte[] {1, 2}, new byte[] {1, 2}, OffsetDateTime.now());
        delivering.markDelivery(PortfolioReport.DELIVERY_PENDING, "Enviando…");
        reportRepository.save(delivering);
        var sent = reportRepository.save(report(portfolio));
        sent.markReady(new byte[] {1, 2}, new byte[] {1, 2}, OffsetDateTime.now());
        sent.markDelivery(PortfolioReport.DELIVERY_SENT, "Informe enviado.");
        reportRepository.save(sent);
        var delivery = deliveryRepository.save(new PortfolioReportDelivery(
                delivering, new WhatsAppRecipient("Prueba", "573001111111", true, "test"), OffsetDateTime.now()));

        var reportSchedule = reportScheduleRepository.save(new PortfolioReportSchedule(
                DayOfWeek.FRIDAY, LocalTime.of(17, 30), "America/Bogota", "test"));
        reportSchedule.markRunning(OffsetDateTime.now(ZoneId.of("America/Bogota")));
        reportScheduleRepository.save(reportSchedule);
        var marketSchedule = marketScheduleRepository.save(new MarketDataSchedule(
                DayOfWeek.SATURDAY, LocalTime.of(8, 0), "America/Bogota", "test"));
        marketSchedule.markRunning(OffsetDateTime.now(ZoneId.of("America/Bogota")));
        marketScheduleRepository.save(marketSchedule);

        assertThat(recovery.recover()).isEqualTo(5);

        var recoveredReport = reportRepository.findById(generating.getId()).orElseThrow();
        assertThat(recoveredReport.getStatus()).isEqualTo(PortfolioReport.FAILED);
        assertThat(recoveredReport.getErrorMessage()).contains("generación se interrumpió");

        var recoveredDelivery = reportRepository.findById(delivering.getId()).orElseThrow();
        assertThat(recoveredDelivery.getDeliveryStatus()).isEqualTo(PortfolioReport.DELIVERY_FAILED);
        assertThat(recoveredDelivery.getDeliveryMessage()).contains("envío se interrumpió");
        assertThat(deliveryRepository.findById(delivery.getId()).orElseThrow().getStatus())
                .isEqualTo(PortfolioReportDelivery.FAILED);

        assertThat(reportRepository.findById(sent.getId()).orElseThrow().getDeliveryStatus())
                .isEqualTo(PortfolioReport.DELIVERY_SENT);
        assertThat(reportScheduleRepository.findById(PortfolioReportSchedule.WEEKLY_REPORT)
                .orElseThrow().getLastRunStatus()).isEqualTo("FAILED");
        assertThat(marketScheduleRepository.findByScheduleKey(MarketDataSchedule.PORTFOLIO_CLOSES)
                .orElseThrow().getLastRunStatus()).isEqualTo("FAILED");
    }

    @Test
    void leavesAnEmptyDatabaseUntouched() {
        assertThat(recovery.recover()).isZero();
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
