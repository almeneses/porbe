package com.porbe.app.auth;

import org.springframework.http.HttpStatus;

/**
 * Error de negocio que ya conoce su estado HTTP y el cuerpo JSON que recibe el cliente.
 * Sustituye a las excepciones específicas por recurso; {@link ApiExceptionHandler} la traduce.
 */
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final transient Object body;

    public ApiException(HttpStatus status, String code, String message) {
        this(status, message, new ApiErrorResponse(code, message));
    }

    /** Usa un cuerpo propio, por ejemplo el resultado de una importación con errores por fila. */
    public ApiException(HttpStatus status, String message, Object body) {
        super(message);
        this.status = status;
        this.body = body;
    }

    public static ApiException notFound(String code, String message) {
        return new ApiException(HttpStatus.NOT_FOUND, code, message);
    }

    public HttpStatus status() {
        return status;
    }

    public Object body() {
        return body;
    }

    /** Contrato uniforme para comunicar errores consumibles por el frontend. */
    public record ApiErrorResponse(String code, String message) {
    }
}
