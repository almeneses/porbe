package com.porbe.app.pocket;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Datos editables de un bolsillo o CDT. */
public record PocketRequest(
        String name,
        String type,
        String currency,
        BigDecimal principal,
        BigDecimal annualRate,
        LocalDate startDate,
        Integer termDays) {
}
