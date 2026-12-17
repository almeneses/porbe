package com.porbe.app.auth;

import com.porbe.app.auth.ApiException.ApiErrorResponse;
import com.porbe.app.report.PortfolioReportNotFoundException;
import com.porbe.app.report.WhatsAppDeliveryException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

/** Traduce excepciones conocidas a respuestas HTTP consistentes y seguras. */
@RestControllerAdvice
public class ApiExceptionHandler {

    /** Errores de negocio: recursos inexistentes, archivos duplicados y validaciones con cuerpo propio. */
    @ExceptionHandler(ApiException.class)
    ResponseEntity<Object> api(ApiException exception) {
        return ResponseEntity.status(exception.status()).body(exception.body());
    }

    @ExceptionHandler(BadCredentialsException.class)
    @ResponseStatus(HttpStatus.UNAUTHORIZED)
    ApiErrorResponse badCredentials() {
        return new ApiErrorResponse("CREDENCIALES_INVALIDAS", "El usuario o la contraseña no son correctos.");
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    ApiErrorResponse validation(MethodArgumentNotValidException exception) {
        var message = exception.getBindingResult().getFieldErrors().stream()
                .findFirst()
                .map(error -> error.getDefaultMessage())
                .orElse("Revisa la información enviada.");
        return new ApiErrorResponse("DATOS_INVALIDOS", message);
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    @ResponseStatus(HttpStatus.CONTENT_TOO_LARGE)
    ApiErrorResponse fileTooLarge() {
        return new ApiErrorResponse("ARCHIVO_MUY_GRANDE", "El archivo no puede superar 5 MB.");
    }

    @ExceptionHandler(PortfolioReportNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    ApiErrorResponse reportNotFound(PortfolioReportNotFoundException exception) {
        return new ApiErrorResponse("INFORME_NO_ENCONTRADO", exception.getMessage());
    }

    @ExceptionHandler(WhatsAppDeliveryException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    ApiErrorResponse whatsAppDelivery(WhatsAppDeliveryException exception) {
        return new ApiErrorResponse("WHATSAPP_NO_DISPONIBLE", exception.getMessage());
    }

    /** Dos pestañas o personas editaron la misma operación: la segunda no pisa a la primera. */
    @ExceptionHandler(OptimisticLockingFailureException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    ApiErrorResponse concurrentChange() {
        return new ApiErrorResponse(
                "CAMBIO_CONCURRENTE",
                "Otra edición cambió este registro mientras lo modificabas. Recarga y vuelve a intentarlo.");
    }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    ApiErrorResponse illegalArgument(IllegalArgumentException exception) {
        return new ApiErrorResponse("DATOS_INVALIDOS", exception.getMessage());
    }
}
