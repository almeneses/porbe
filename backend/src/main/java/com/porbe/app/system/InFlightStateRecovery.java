package com.porbe.app.system;

import com.porbe.app.market.MarketDataSchedule;
import com.porbe.app.market.MarketDataScheduleRepository;
import com.porbe.app.report.PortfolioReport;
import com.porbe.app.report.PortfolioReportRepository;
import com.porbe.app.report.PortfolioReportSchedule;
import com.porbe.app.report.PortfolioReportScheduleRepository;
import com.porbe.app.scheduling.WeeklySchedule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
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
    private final MarketDataScheduleRepository marketScheduleRepository;
    private final PortfolioReportScheduleRepository reportScheduleRepository;

    public InFlightStateRecovery(
            PortfolioReportRepository reportRepository,
            MarketDataScheduleRepository marketScheduleRepository,
            PortfolioReportScheduleRepository reportScheduleRepository) {
        this.reportRepository = reportRepository;
        this.marketScheduleRepository = marketScheduleRepository;
        this.reportScheduleRepository = reportScheduleRepository;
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

        for (var schedule : marketScheduleRepository.findAll()) {
            if (WeeklySchedule.RUNNING.equals(schedule.getLastRunStatus())) {
                schedule.markFinished(
                        WeeklySchedule.FAILED,
                        "La actualización de precios se interrumpió cuando se reinició el servicio.");
                marketScheduleRepository.save(schedule);
                recovered++;
            }
        }

        for (var schedule : reportScheduleRepository.findAll()) {
            if (WeeklySchedule.RUNNING.equals(schedule.getLastRunStatus())) {
                schedule.markFinished(
                        WeeklySchedule.FAILED,
                        "La generación del informe se interrumpió cuando se reinició el servicio.");
                reportScheduleRepository.save(schedule);
                recovered++;
            }
        }

        return recovered;
    }
}
