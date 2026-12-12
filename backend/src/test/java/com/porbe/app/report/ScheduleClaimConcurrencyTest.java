package com.porbe.app.report;

import static org.assertj.core.api.Assertions.assertThat;

import com.porbe.app.PorbeApplication;
import com.porbe.app.market.MarketDataSchedule;
import com.porbe.app.market.MarketDataScheduleRepository;
import com.porbe.app.market.MarketDataScheduleService;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/** Dos instancias que comparten base de datos no pueden reclamar la misma ejecución. */
@SpringBootTest(classes = PorbeApplication.class)
class ScheduleClaimConcurrencyTest {

    private static final ZoneId BOGOTA = ZoneId.of("America/Bogota");

    @Autowired private MarketDataScheduleService marketScheduleService;
    @Autowired private MarketDataScheduleRepository marketScheduleRepository;
    @Autowired private PortfolioReportScheduleService reportScheduleService;
    @Autowired private PortfolioReportScheduleRepository reportScheduleRepository;

    @BeforeEach
    void makeBothSchedulesDue() {
        var today = LocalDate.now(BOGOTA).getDayOfWeek();
        marketScheduleRepository.deleteAll();
        reportScheduleRepository.deleteAll();
        var market = marketScheduleRepository.save(
                new MarketDataSchedule(today, LocalTime.MIDNIGHT, BOGOTA.getId(), "test"));
        market.update(true, today, LocalTime.MIDNIGHT, "test");
        marketScheduleRepository.save(market);
        reportScheduleRepository.save(new PortfolioReportSchedule(today, LocalTime.MIDNIGHT, BOGOTA.getId(), "test"));
    }

    @Test
    void onlyOneCallerClaimsTheMarketUpdate() throws Exception {
        assertThat(claims(() -> marketScheduleService.claimIfDue().isPresent())).isEqualTo(1);
    }

    @Test
    void onlyOneCallerClaimsTheWeeklyReport() throws Exception {
        assertThat(claims(() -> reportScheduleService.claimIfDue().isPresent())).isEqualTo(1);
    }

    private int claims(ClaimCall call) throws Exception {
        var start = new CountDownLatch(1);
        var results = new ArrayList<Boolean>();
        try (var executor = Executors.newFixedThreadPool(4)) {
            var tasks = new ArrayList<java.util.concurrent.Future<Boolean>>();
            for (int i = 0; i < 4; i++) {
                tasks.add(executor.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return call.claim();
                }));
            }
            start.countDown();
            for (var task : tasks) {
                results.add(task.get(30, TimeUnit.SECONDS));
            }
        }
        return (int) results.stream().filter(Boolean::booleanValue).count();
    }

    @FunctionalInterface
    private interface ClaimCall {
        boolean claim();
    }
}
