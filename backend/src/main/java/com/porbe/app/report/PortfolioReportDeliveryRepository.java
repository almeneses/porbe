package com.porbe.app.report;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Entregas por destinatario, fuente de verdad de los reintentos. */
public interface PortfolioReportDeliveryRepository extends JpaRepository<PortfolioReportDelivery, Long> {

    Optional<PortfolioReportDelivery> findByReportIdAndPhoneNumber(Long reportId, String phoneNumber);

    List<PortfolioReportDelivery> findByReportId(Long reportId);

    List<PortfolioReportDelivery> findByStatus(String status);
}
