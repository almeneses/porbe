package com.porbe.app.market;

import java.util.List;

/** Resultado agregado de una sincronización solicitada por el usuario. */
public record MarketDataSyncResponse(
        int totalTickers,
        int successfulTickers,
        int storedPrices,
        String message,
        List<TickerSyncResult> results) {

    /** Resultado individual de actualizar un ticker contra el proveedor. */
    public record TickerSyncResult(String ticker, boolean success, int storedPrices, String message) {
    }
}
