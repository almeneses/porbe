package com.porbe.app.operation;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/** Centraliza las reglas usadas tanto por Excel como por el formulario manual. */
@Component
public class OperationRules {

    private static final ZoneId BUSINESS_ZONE = ZoneId.of("America/Bogota");
    private static final BigDecimal TOTAL_TOLERANCE = new BigDecimal("0.01");
    private static final Pattern TICKER_PATTERN = Pattern.compile("[A-Z0-9^][A-Z0-9.^=\\-]{0,29}");

    private final Clock clock;

    public OperationRules(Clock clock) {
        this.clock = clock;
    }

    /** Limpia texto y traduce el tipo enviado por la UI antes de validarlo. */
    public OperationData normalize(OperationRequest request) {
        if (request == null) {
            return new OperationData(null, null, null, null, null, null, BigDecimal.ZERO, null, null, "COP");
        }
        return new OperationData(
                request.date(),
                OperationType.fromSpreadsheet(request.type()).orElse(null),
                uppercaseOrNull(request.ticker()),
                nullIfBlank(request.name()),
                request.quantity(),
                request.unitPrice(),
                request.commission() == null ? BigDecimal.ZERO : request.commission(),
                request.totalAmount(),
                nullIfBlank(request.notes()),
                request.currency() == null || request.currency().isBlank() ? "COP" : request.currency().trim().toUpperCase(Locale.ROOT));
    }

    /** Devuelve todos los problemas para corregir el formulario en un solo intento. */
    public List<FieldError> validate(OperationData data) {
        var errors = new ArrayList<FieldError>();
        var type = data.type();
        if (!"COP".equals(data.currency()) && !"USD".equals(data.currency())) {
            errors.add(new FieldError("currency", "Selecciona COP o USD."));
        }
        if (type != null && (type.isExchange() || type == OperationType.DEPOSITO || type == OperationType.RETIRO)
                && !"COP".equals(data.currency())) {
            errors.add(new FieldError("currency", "Los cambios de moneda, depósitos y retiros se registran en COP."));
        }
        if (type != null && type.isExchange()
                && ((data.quantity() != null && data.quantity().signum() <= 0)
                || (data.unitPrice() != null && data.unitPrice().signum() <= 0))) {
            errors.add(new FieldError("quantity", "La cantidad USD y la tasa COP/USD deben ser mayores que cero."));
        }
        if (type != null && type.isExchange() && data.ticker() != null) {
            errors.add(new FieldError("ticker", "El cambio de moneda no lleva ticker."));
        }
        if ("COP=X".equals(data.ticker())) {
            errors.add(new FieldError("ticker", "COP=X es la cotización del dólar. Usa compra USD o venta USD."));
        }
        if (data.date() == null) {
            errors.add(new FieldError("date", "La fecha es obligatoria."));
        } else if (data.date().isAfter(LocalDate.now(clock.withZone(BUSINESS_ZONE)))) {
            errors.add(new FieldError("date", "La fecha no puede estar en el futuro."));
        }
        if (type == null) {
            errors.add(new FieldError("type", "Selecciona compra, venta, dividendo, depósito, retiro, compra USD o venta USD."));
        }
        if (data.ticker() != null && !TICKER_PATTERN.matcher(data.ticker()).matches()) {
            errors.add(new FieldError("ticker", "El ticker no tiene un formato Yahoo Finance válido."));
        }
        if (data.name() != null && data.name().length() > 160) {
            errors.add(new FieldError("name", "El nombre no puede superar 160 caracteres."));
        }
        if (data.notes() != null && data.notes().length() > 1000) {
            errors.add(new FieldError("notes", "Las notas no pueden superar 1.000 caracteres."));
        }
        validatePositiveDecimal(data.quantity(), "quantity", "La cantidad", errors);
        validatePositiveDecimal(data.unitPrice(), "unitPrice", "El precio", errors);
        validateMoney(data.commission(), "commission", "La comisión", errors);
        validateMoney(data.totalAmount(), "totalAmount", "El total", errors);
        if (type != null) {
            validateByType(data, errors);
        }
        return errors;
    }

    private void validateByType(OperationData data, List<FieldError> errors) {
        var type = data.type();
        var stockOperation = type == OperationType.COMPRA || type == OperationType.VENTA || type == OperationType.DIVIDENDO;
        if (stockOperation && data.ticker() == null) {
            errors.add(new FieldError("ticker", "El ticker es obligatorio para esta operación."));
        }
        if (stockOperation && data.name() == null) {
            errors.add(new FieldError("name", "El nombre es obligatorio para esta operación."));
        }

        if (type == OperationType.COMPRA || type == OperationType.VENTA || type.isExchange()) {
            if (data.quantity() == null) {
                errors.add(new FieldError("quantity", "La cantidad es obligatoria para compras y ventas."));
            }
            if (data.unitPrice() == null) {
                errors.add(new FieldError("unitPrice", "El precio es obligatorio para compras y ventas."));
            }
            if (data.quantity() != null && data.unitPrice() != null && data.totalAmount() != null) {
                var gross = data.quantity().multiply(data.unitPrice());
                var expected = type == OperationType.COMPRA || type == OperationType.COMPRA_USD
                        ? gross.add(data.commission())
                        : gross.subtract(data.commission());
                validateExpectedTotal(expected, data.totalAmount(), errors);
            }
        }

        if (type == OperationType.DIVIDENDO) {
            if ((data.quantity() == null) != (data.unitPrice() == null)) {
                errors.add(new FieldError(
                        "quantity",
                        "Para dividendos, completa cantidad y precio unitario juntos o deja ambos vacíos."));
            } else if (data.quantity() != null && data.totalAmount() != null) {
                validateExpectedTotal(
                        data.quantity().multiply(data.unitPrice()).subtract(data.commission()),
                        data.totalAmount(),
                        errors);
            }
        }

        if ((type == OperationType.DEPOSITO || type == OperationType.RETIRO) && data.commission().signum() != 0) {
            errors.add(new FieldError("commission", "Depósitos y retiros deben tener comisión igual a 0."));
        }
    }

    private void validateExpectedTotal(BigDecimal expected, BigDecimal actual, List<FieldError> errors) {
        if (expected.signum() < 0) {
            errors.add(new FieldError("totalAmount", "El cálculo de la operación debe producir un total positivo."));
        } else if (expected.subtract(actual).abs().compareTo(TOTAL_TOLERANCE) > 0) {
            errors.add(new FieldError("totalAmount", "El total no coincide con cantidad × precio y la comisión."));
        }
    }

    private void validatePositiveDecimal(BigDecimal value, String field, String label, List<FieldError> errors) {
        if (value != null && (value.signum() < 0 || decimalScale(value) > 8)) {
            errors.add(new FieldError(field, label + " debe ser mayor que 0 y tener máximo 8 decimales."));
        }
    }

    /** Importes en pesos: obligatorios, no negativos y con máximo dos decimales. */
    private void validateMoney(BigDecimal value, String field, String label, List<FieldError> errors) {
        if (value == null || value.signum() < 0) {
            errors.add(new FieldError(field, label + " no puede ser negativa."));
        } else if (decimalScale(value) > 2) {
            errors.add(new FieldError(field, label + " debe tener máximo 2 decimales."));
        }
    }

    private int decimalScale(BigDecimal value) {
        return Math.max(0, value.stripTrailingZeros().scale());
    }

    private String uppercaseOrNull(String value) {
        var clean = nullIfBlank(value);
        return clean == null ? null : clean.toUpperCase(Locale.ROOT);
    }

    private String nullIfBlank(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    /** Error de una regla financiera asociado a un campo editable. */
    public record FieldError(String field, String message) {
    }
}
