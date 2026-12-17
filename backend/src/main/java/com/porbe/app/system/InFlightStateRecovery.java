package com.porbe.app.system;

import com.porbe.app.market.MarketDataScheduleRepository;
import com.porbe.app.report.PortfolioReport;
import com.porbe.app.report.PortfolioReportDelivery;
import com.porbe.app.report.PortfolioReportDeliveryRepository;
import com.porbe.app.report.PortfolioReportRepository;
import com.porbe.app.report.PortfolioReportScheduleRepository;
import com.porbe.app.scheduling.WeeklySchedule;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Cierra los estados que solo pueden quedar abiertos si el proceso muere a
 * mitad de una ejecución. Sin esta reconciliación un informe quedaría
 * "GENERATING" para siempre y una programación mostraría "RUNNING" hasta la
 * semana siguiente.
 */
@Component
public class InFlightStateRecovery implements ApplicationRunner {

    private static final Logger LOGGER = LoggerFactory.getLogger(InFlightStateRecovery.class);

    private final PortfolioReportRepository reportRepository;
    private final PortfolioReportDeliveryRepository deliveryRepository;
    private final MarketDataScheduleRepository marketScheduleRepository;
    private final PortfolioReportScheduleRepository reportScheduleRepository;
    private final Clock clock;

    public InFlightStateRecovery(
            PortfolioReportRepository reportRepository,
            PortfolioReportDeliveryRepository deliveryRepository,
            MarketDataScheduleRepository marketScheduleRepository,
            PortfolioReportScheduleRepository reportScheduleRepository,
            Clock clock) {
        this.reportRepository = reportRepository;
        this.deliveryRepository = deliveryRepository;
        this.marketScheduleRepository = marketScheduleRepository;
        this.reportScheduleRepository = reportScheduleRepository;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        var recovered = recover();
        if (recovered > 0) {
            LOGGER.warn("Se reconciliaron {} ejecuciones interrumpidas por un reinicio.", recovered);
        }
    }

    @Transactional
    public int recover() {
        var recovered = 0;

        for (var report : reportRepository.findByStatus(PortfolioReport.GENERATING)) {
            report.markFailed("La generación se interrumpió cuando se reinició el servicio; vuelve a generarlo.");
            reportRepository.save(report);
            recovered++;
        }

        for (var report : reportRepository.findByStatusAndDeliveryStatus(
                PortfolioReport.READY, PortfolioReport.DELIVERY_PENDING)) {
            report.markDelivery(
                    PortfolioReport.DELIVERY_FAILED,
                    "El envío se interrumpió cuando se reinició el servicio; vuelve a enviarlo.");
            reportRepository.save(report);
            recovered++;
        }

        for (var delivery : deliveryRepository.findByStatus(PortfolioReportDelivery.PENDING)) {
            delivery.markFailed(
                    "El envío se interrumpió cuando se reinició el servicio; vuelve a enviarlo.",
                    now());
            deliveryRepository.save(delivery);
            recovered++;
        }

        recovered += failRunning(marketScheduleRepository,
                "La actualización de precios se interrumpió cuando se reinició el servicio.");
        recovered += failRunning(reportScheduleRepository,
                "La generación del informe se interrumpió cuando se reinició el servicio.");
        return recovered;
    }

    /** Marca como fallidas las programaciones que quedaron en ejecución. */
    private <T extends WeeklySchedule> int failRunning(JpaRepository<T, ?> repository, String message) {
        var running = repository.findAll().stream()
                .filter(schedule -> WeeklySchedule.RUNNING.equals(schedule.getLastRunStatus()))
                .toList();
        running.forEach(schedule -> schedule.markFinished(WeeklySchedule.FAILED, message));
        repository.saveAll(running);
        return running.size();
    }

    private OffsetDateTime now() {
        return OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    }
}
