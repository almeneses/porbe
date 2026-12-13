package com.porbe.app.pocket;

import java.util.Arrays;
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

    /** Acepta el nombre del tipo sin importar mayúsculas ni espacios externos. */
    public static Optional<PocketType> from(String value) {
        return value == null ? Optional.empty() : Arrays.stream(values())
                .filter(type -> type.name().equals(value.trim().toUpperCase(Locale.ROOT)))
                .findFirst();
    }
}
