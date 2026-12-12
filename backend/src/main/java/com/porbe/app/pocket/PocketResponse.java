package com.porbe.app.pocket;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

/** Vista calculada de un bolsillo para la interfaz. */
public record PocketResponse(
        Long id,
        String name,
        String type,
        String typeLabel,
        String currency,
        BigDecimal principal,
        BigDecimal annualRate,
        LocalDate startDate,
        int termDays,
        LocalDate maturityDate,
        String status,
        int daysAccrued,
        int daysRemaining,
        BigDecimal accruedYield,
        BigDecimal accruedYieldBase,
        BigDecimal balance,
        BigDecimal balanceBase,
        BigDecimal dailyYield,
        BigDecimal dailyYieldBase,
        OffsetDateTime closedAt,
        boolean deletable) {
}
