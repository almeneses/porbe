package com.porbe.app.report;

import com.porbe.app.report.PortfolioReportData.Allocation;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;

/** Procesa la plantilla editable de Thymeleaf con los datos del informe y sus funciones de presentación. */
@Component
public class PortfolioReportHtmlRenderer {

    private static final Locale SPANISH_COLOMBIA = Locale.forLanguageTag("es-CO");
    private static final ClassPathResource REPORT_STYLES = new ClassPathResource("static/reports/portfolio-report.css");
    private static final PortfolioReportTemplateModel FORMAT = new PortfolioReportTemplateModel();

    private final SpringTemplateEngine templateEngine;

    public PortfolioReportHtmlRenderer(SpringTemplateEngine templateEngine) {
        this.templateEngine = templateEngine;
    }

    public String render(PortfolioReportData data) {
        return render(data, null);
    }

    /** Renderiza una nota opcional, útil para vistas previas y futuros resúmenes automáticos. */
    public String render(PortfolioReportData data, PortfolioReportTemplateModel.Note note) {
        var context = new Context(SPANISH_COLOMBIA);
        context.setVariable("report", data);
        context.setVariable("note", note);
        context.setVariable("fmt", FORMAT);
        context.setVariable("assetWithPockets", FORMAT.breakdowns(assetWithPockets(data)));
        context.setVariable("reportStyles", reportStyles());
        return templateEngine.process("reports/portfolio-report", context);
    }

    /**
     * Asigna el 100 % del gráfico entre acciones, bolsillos y efectivo. Todas las tasas ya vienen
     * medidas sobre el valor total del portafolio, así que aquí solo se combinan y ordenan.
     */
    private List<Allocation> assetWithPockets(PortfolioReportData data) {
        var sorted = Stream.concat(
                        data.assetAllocation().stream(),
                        data.pocketAllocations() == null ? Stream.empty() : data.pocketAllocations().stream())
                .filter(allocation -> allocation.rate() != null && allocation.rate().signum() > 0)
                .sorted(Comparator.comparing(Allocation::rate).reversed())
                .toList();
        return topFiveWithOther(sorted);
    }

    /**
     * La barra muestra las cinco acciones principales; los bolsillos y el efectivo conservan
     * siempre su segmento propio, y el resto se reúne al final en «Otros».
     */
    private List<Allocation> topFiveWithOther(List<Allocation> sorted) {
        var exempt = sorted.stream().filter(PortfolioReportHtmlRenderer::isExempt).toList();
        var candidates = sorted.stream()
                .filter(allocation -> !isExempt(allocation) && !"OTROS".equals(allocation.key()))
                .toList();
        var result = new ArrayList<>(candidates.stream().limit(5).toList());
        result.addAll(exempt);
        var remainder = Stream.concat(
                        candidates.stream().skip(5),
                        sorted.stream().filter(allocation -> "OTROS".equals(allocation.key())))
                .map(Allocation::rate)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (remainder.signum() > 0) {
            result.add(new Allocation("OTROS", "Otros", remainder.setScale(8, RoundingMode.HALF_UP), null));
        }
        return List.copyOf(result);
    }

    private static boolean isExempt(Allocation allocation) {
        return allocation.key().startsWith("POCKET-") || "CASH".equals(allocation.key());
    }

    /** Lee el CSS en cada render para que los ajustes locales se reflejen sin recompilar. */
    private String reportStyles() {
        try {
            return REPORT_STYLES.getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new IllegalStateException("No fue posible cargar los estilos del informe.", exception);
        }
    }
}
