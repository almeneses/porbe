package com.porbe.app.report;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;

/** Procesa la plantilla editable de Thymeleaf con un modelo listo para presentación. */
@Component
public class PortfolioReportHtmlRenderer {

    private static final Locale SPANISH_COLOMBIA = Locale.forLanguageTag("es-CO");
    private static final ClassPathResource REPORT_STYLES =
            new ClassPathResource("static/reports/portfolio-report.css");

    private final SpringTemplateEngine templateEngine;
    private final PortfolioReportTemplateModelFactory modelFactory;

    public PortfolioReportHtmlRenderer(
            SpringTemplateEngine templateEngine,
            PortfolioReportTemplateModelFactory modelFactory) {
        this.templateEngine = templateEngine;
        this.modelFactory = modelFactory;
    }

    public String render(PortfolioReportData data) {
        return render(data, null);
    }

    /** Renderiza una nota opcional, útil para vistas previas y futuros resúmenes automáticos. */
    public String render(PortfolioReportData data, PortfolioReportTemplateModel.Note note) {
        var context = new Context(SPANISH_COLOMBIA);
        var model = modelFactory.create(data, note);
        context.setVariable("report", model);
        context.setVariable("assetWithPockets", assetWithPockets(data, model));
        context.setVariable("reportStyles", reportStyles());
        return templateEngine.process("reports/portfolio-report", context);
    }

    /**
     * Asigna el 100 % del gráfico entre las acciones y cada bolsillo, que entra como un activo más.
     * Sin bolsillos devuelve la composición original sin recomputar.
     */
    private List<PortfolioReportTemplateModel.Breakdown> assetWithPockets(
            PortfolioReportData data, PortfolioReportTemplateModel model) {
        var pocketRows = data.pocketAllocations();
        if (pocketRows == null || pocketRows.isEmpty()) {
            return model.assetAllocation();
        }
        // Las tasas de los bolsillos ya vienen como parte del total acciones + bolsillos.
        var pocketShare = pocketRows.stream()
                .map(PortfolioReportAllocation::rate)
                .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
        var shares = new java.util.ArrayList<PortfolioReportAllocation>();
        for (var allocation : data.assetAllocation()) {
            shares.add(new PortfolioReportAllocation(
                    allocation.key(),
                    allocation.name(),
                    allocation.rate().multiply(java.math.BigDecimal.ONE.subtract(pocketShare))
                            .setScale(8, java.math.RoundingMode.HALF_UP),
                    allocation.icon()));
        }
        for (var pocket : pocketRows) {
            shares.add(new PortfolioReportAllocation(
                    pocket.key(), pocket.name(),
                    pocket.rate().setScale(8, java.math.RoundingMode.HALF_UP),
                    pocket.icon()));
        }
        shares.sort(java.util.Comparator.comparing(PortfolioReportAllocation::rate).reversed());
        return modelFactory.breakdowns(shares);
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
