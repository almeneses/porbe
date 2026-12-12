package com.porbe.app.pocket;

import java.util.Locale;
import java.util.Optional;

/** Producto de ahorro: bolsillo de liquidez o CDT con plazo. */
public enum PocketType {
    BOLSILLO("Bolsillo"),
    CDT("CDT");

    private final String label;

    PocketType(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public static Optional<PocketType> from(String value) {
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        return switch (value.trim().toUpperCase(Locale.ROOT)) {
            case "BOLSILLO" -> Optional.of(BOLSILLO);
            case "CDT" -> Optional.of(CDT);
            default -> Optional.empty();
        };
    }
}
