package com.porbe.app.operation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.porbe.app.PorbeApplication;
import com.porbe.app.portfolio.PortfolioRepository;
import com.porbe.app.portfolio.PortfolioService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Una edición basada en datos viejos no puede pisar la edición más reciente. */
@SpringBootTest(classes = PorbeApplication.class)
class OperationConcurrencyTest {

    @Autowired private OperationManagementService service;
    @Autowired private PortfolioService portfolioService;
    @Autowired private PortfolioOperationRepository operationRepository;
    @Autowired private PortfolioRepository portfolioRepository;
    @Autowired private PlatformTransactionManager transactionManager;

    @BeforeEach
    void cleanDatabase() {
        operationRepository.deleteAll();
        portfolioRepository.deleteAll();
    }

    @Test
    void rejectsAnUpdateBasedOnAStaleSnapshot() {
        var portfolio = portfolioService.getOrCreateDefaultPortfolio();
        var created = service.create(portfolio.getId(), request("10"), "autor");
        var stale = new TransactionTemplate(transactionManager)
                .execute(status -> operationRepository.findById(created.id()).orElseThrow());

        var winner = service.update(portfolio.getId(), created.id(), request("12"), "segunda-pestana");
        assertThat(winner.quantity()).isEqualByComparingTo("12");

        assertThatThrownBy(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                    stale.update(
                            stale.getDate(),
                            stale.getType(),
                            stale.getTicker(),
                            stale.getName(),
                            new BigDecimal("99"),
                            stale.getUnitPrice(),
                            stale.getCommission(),
                            new BigDecimal("9900"),
                            stale.getNotes(),
                            "primera-pestana");
                    operationRepository.saveAndFlush(stale);
                }))
                .isInstanceOf(OptimisticLockingFailureException.class);

        assertThat(operationRepository.findById(created.id()).orElseThrow().getQuantity())
                .isEqualByComparingTo("12");
    }

    private OperationRequest request(String quantity) {
        var units = new BigDecimal(quantity);
        var price = new BigDecimal("100");
        return new OperationRequest(
                LocalDate.now(ZoneId.of("America/Bogota")).minusDays(1),
                "compra",
                "ECOPETROL.CL",
                "Ecopetrol",
                units,
                price,
                BigDecimal.ZERO,
                units.multiply(price),
                null,
                "COP");
    }
}
