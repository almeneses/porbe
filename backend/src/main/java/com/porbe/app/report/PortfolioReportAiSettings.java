package com.porbe.app.report;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Selección persistida para redactar el comentario del informe; también es el cuerpo editable de la API. */
public record PortfolioReportAiSettings(
        boolean enabled,
        @NotBlank @Size(max = 120) String model,
        @NotBlank @Pattern(regexp = "low|medium|high|xhigh|max|ultra") String effort) {
}
