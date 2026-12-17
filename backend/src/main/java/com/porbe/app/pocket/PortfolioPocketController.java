package com.porbe.app.pocket;

import com.porbe.app.pocket.PortfolioPocketService.PocketRequest;
import com.porbe.app.pocket.PortfolioPocketService.PocketResponse;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Expone el seguimiento de bolsillos y CDTs del portafolio. */
@RestController
@RequestMapping("/api/pockets")
public class PortfolioPocketController {

    private final PortfolioPocketService service;

    public PortfolioPocketController(PortfolioPocketService service) {
        this.service = service;
    }

    @GetMapping
    List<PocketResponse> list(@RequestParam(required = false) Long portfolioId) {
        return service.list(portfolioId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    PocketResponse create(@RequestParam(required = false) Long portfolioId, @RequestBody PocketRequest request) {
        return service.create(portfolioId, request);
    }

    @PutMapping("/{id}")
    PocketResponse update(
            @RequestParam(required = false) Long portfolioId,
            @PathVariable Long id,
            @RequestBody PocketRequest request) {
        return service.update(portfolioId, id, request);
    }

    @PostMapping("/{id}/close")
    PocketResponse close(@RequestParam(required = false) Long portfolioId, @PathVariable Long id) {
        return service.close(portfolioId, id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@RequestParam(required = false) Long portfolioId, @PathVariable Long id) {
        service.delete(portfolioId, id);
    }
}
