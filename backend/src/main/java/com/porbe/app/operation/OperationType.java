package com.porbe.app.operation;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;

/** Tipos de movimiento aceptados por la plantilla de portafolio. */
public enum OperationType {
    COMPRA("compra", -1),
    VENTA("venta", 1),
    DIVIDENDO("dividendo", 1),
    DEPOSITO("depósito", 1),
    RETIRO("retiro", -1),
    COMPRA_USD("compra USD", -1),
    VENTA_USD("venta USD", 1);

    private final String label;
    private final int cashSign;

    OperationType(String label, int cashSign) {
        this.label = label;
        this.cashSign = cashSign;
    }

    public String label() {
        return label;
    }

    public boolean isExchange() {
        return this == COMPRA_USD || this == VENTA_USD;
    }

    public int cashSign() {
        return cashSign;
    }

    /** Reconoce la etiqueta sin importar mayúsculas, tildes ni espacios externos ("Depósito" = "deposito"). */
    public static Optional<OperationType> fromSpreadsheet(String value) {
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        var normalized = normalize(value);
        return Arrays.stream(values()).filter(type -> normalize(type.label).equals(normalized)).findFirst();
    }

    private static String normalize(String value) {
        return Normalizer.normalize(value.trim().toLowerCase(Locale.ROOT), Normalizer.Form.NFD).replaceAll("\\p{M}", "");
    }
}
