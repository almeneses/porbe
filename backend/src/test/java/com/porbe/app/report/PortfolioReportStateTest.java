package com.porbe.app.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

/** El ciclo de vida del informe solo admite las transiciones documentadas. */
@SpringBootTest(classes = PorbeApplication.class)
class PortfolioReportStateTest {

    @Autowired private PortfolioService portfolioService;
    @Autowired private PortfolioReportRepository reportRepository;
    @Autowired private JdbcTemplate jdbcTemplate;

    private Portfolio portfolio;

    @BeforeEach
    void cleanDatabase() {
        reportRepository.deleteAll();
        portfolio = portfolioService.getOrCreateDefaultPortfolio();
    }

    @AfterEach
    void removeReports() {
        reportRepository.deleteAll();
    }

    @Test
    void rejectsTransitionsThatWouldContradictTheStoredState() {
        var report = report(portfolio);

        assertThat(report.getStatus()).isEqualTo(PortfolioReport.GENERATING);
        assertThatThrownBy(() -> report.markDelivery(PortfolioReport.DELIVERY_PENDING, "Enviando"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("registrar una entrega");
        assertThatThrownBy(() -> report.markReady(new byte[0], new byte[] {1}, OffsetDateTime.now()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("imagen y PDF");

        report.markReady(new byte[] {1}, new byte[] {1}, OffsetDateTime.now());
        assertThat(report.getStatus()).isEqualTo(PortfolioReport.READY);

        assertThatThrownBy(() -> report.markFailed("tarde"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("marcar como fallido");
        assertThatThrownBy(() -> report.markReady(new byte[] {1}, new byte[] {1}, OffsetDateTime.now()))
                .isInstanceOf(IllegalStateException.class);
        report.markDelivery(PortfolioReport.DELIVERY_SENT, "Enviado");
        assertThat(report.getDeliveryStatus()).isEqualTo(PortfolioReport.DELIVERY_SENT);
    }

    @Test
    void failedReportsAlwaysExplainTheReason() {
        var report = report(portfolio);
        report.markFailed(null);
        assertThat(report.getStatus()).isEqualTo(PortfolioReport.FAILED);
        assertThat(report.getErrorMessage()).isNotBlank();
    }

    @Test
    void databaseRejectsAReadyReportWithoutArtifacts() {
        assertThatThrownBy(() -> jdbcTemplate.update("""
                        insert into portfolio_report
                            (portfolio_id, portfolio_name, report_from, report_to, baseline_date, valuation_date,
                             base_currency, trigger_type, status, generated_by, valuation_complete,
                             provisional_prices, image_size, pdf_size, delivery_status)
                        values (?, 'Prueba', DATE '2026-12-07', DATE '2026-12-11', DATE '2026-12-07',
                                DATE '2026-12-11', 'COP', 'MANUAL', 'READY', 'test', true, 0, 0, 0,
                                'NOT_CONFIGURED')
                        """, portfolio.getId()))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void databaseRejectsADeliveryStartedBeforeTheReportIsReady() {
        assertThatThrownBy(() -> jdbcTemplate.update("""
                        insert into portfolio_report
                            (portfolio_id, portfolio_name, report_from, report_to, baseline_date, valuation_date,
                             base_currency, trigger_type, status, generated_by, valuation_complete,
                             provisional_prices, image_size, pdf_size, delivery_status)
                        values (?, 'Prueba', DATE '2026-12-07', DATE '2026-12-11', DATE '2026-12-07',
                                DATE '2026-12-11', 'COP', 'MANUAL', 'GENERATING', 'test', true, 0, 0, 0,
                                'PENDING')
                        """, portfolio.getId()))
                .isInstanceOf(DataIntegrityViolationException.class);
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
