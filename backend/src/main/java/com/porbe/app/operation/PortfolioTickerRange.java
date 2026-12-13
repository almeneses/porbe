package com.porbe.app.operation;

import java.time.LocalDate;

/** Primera operación de cada ticker: define desde cuándo hacen falta sus precios. */
public record PortfolioTickerRange(String ticker, LocalDate firstOperationDate) {
}
