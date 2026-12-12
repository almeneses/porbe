package com.porbe.app.pocket;

import com.porbe.app.portfolio.Portfolio;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/** Acceso a los bolsillos y CDTs de un portafolio. */
public interface PortfolioPocketRepository extends JpaRepository<PortfolioPocket, Long> {

    List<PortfolioPocket> findAllByPortfolioOrderByStartDateAscIdAsc(Portfolio portfolio);

    List<PortfolioPocket> findAllByPortfolioIdOrderByStartDateAscIdAsc(Long portfolioId);
}
