package com.porbe.app.pocket;

import static org.assertj.core.api.Assertions.assertThat;

import com.porbe.app.PorbeApplication;
import com.porbe.app.importer.ImportBatch;
import com.porbe.app.importer.ImportBatchRepository;
import com.porbe.app.importer.ImportSourceType;
import com.porbe.app.operation.OperationType;
import com.porbe.app.operation.PortfolioOperation;
import com.porbe.app.operation.PortfolioOperationRepository;
import com.porbe.app.pocket.PortfolioPocketService.PocketRequest;
import com.porbe.app.portfolio.PortfolioHistoryService;
import com.porbe.app.portfolio.PortfolioService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/** El rendimiento del bolsillo entra en el histórico semanal y en el resumen actual. */
@SpringBootTest(classes = PorbeApplication.class)
class PocketPortfolioIntegrationTest {

    @Autowired private PortfolioPocketService pocketService;
    @Autowired private PortfolioPocketRepository pocketRepository;
    @Autowired private PortfolioHistoryService historyService;
    @Autowired private PortfolioHistoryService valuationService;
    @Autowired private PortfolioService portfolioService;
    @Autowired private PortfolioOperationRepository operationRepository;
    @Autowired private ImportBatchRepository importBatchRepository;

    @BeforeEach
    void cleanDatabase() {
        pocketRepository.deleteAll();
        operationRepository.deleteAll();
        importBatchRepository.deleteAll();
    }

    @AfterEach
    void removeRows() {
        pocketRepository.deleteAll();
        operationRepository.deleteAll();
        importBatchRepository.deleteAll();
    }

    @Test
    void includesThePocketYieldInTheWeeklyHistoryAndTheCurrentSummary() {
        var portfolio = portfolioService.getOrCreateDefaultPortfolio();
        var batch = importBatchRepository.save(new ImportBatch(
                portfolio, "pocket-test.xlsx", "pocket-" + UUID.randomUUID(), 1, "test", ImportSourceType.MANUAL));
        operationRepository.save(new PortfolioOperation(
                portfolio, batch, LocalDate.now().minusDays(120), OperationType.DEPOSITO,
                null, null, null, null, BigDecimal.ZERO, new BigDecimal("5000000"), null));
        pocketService.create(portfolio.getId(), new PocketRequest(
                "Bolsillo de viaje", "BOLSILLO", "COP", new BigDecimal("1000000"),
                new BigDecimal("10"), LocalDate.now().minusDays(60), 90));

        var history = historyService.weeklyHistory(portfolio.getId(), null, null);
        var last = history.weeks().getLast();
        assertThat(last.pocketYield()).isPositive();
        assertThat(last.dividends()).isGreaterThanOrEqualTo(last.pocketYield());
        assertThat(last.portfolioValue()).isGreaterThan(new BigDecimal("5000000"));

        var summary = valuationService.currentSummary(portfolio.getId());
        assertThat(summary.pocketYield()).isPositive();
        assertThat(summary.portfolioValue()).isGreaterThan(new BigDecimal("5000000"));
    }
}
