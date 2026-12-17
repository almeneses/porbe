package com.porbe.app.report;

import static org.assertj.core.api.Assertions.assertThat;

import com.porbe.app.pocket.PortfolioPocketPerformance;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/** Verifica que Thymeleaf resuelva la plantilla sin dejar expresiones en el HTML final. */
@SpringBootTest
class PortfolioReportHtmlRendererTest {

    @Autowired private PortfolioReportHtmlRenderer renderer;

    @Test
    void rendersSelfContainedSpanishHtml() {
        var point = new PortfolioReportData.ChartPoint(
                LocalDate.of(2026, 1, 16), new BigDecimal("2200"), new BigDecimal("2000"));
        var data = new PortfolioReportData(
                "Portafolio de prueba",
                LocalDate.of(2026, 1, 5),
                LocalDate.of(2026, 1, 16),
                LocalDate.of(2026, 1, 2),
                LocalDate.of(2026, 1, 16),
                "COP",
                new BigDecimal("200"),
                new BigDecimal("0.10"),
                highlight("ECOPETROL.CL", "Ecopetrol", "180"),
                highlight("PFBCOLOM.CL", "Bancolombia preferencial", "-20"),
                new BigDecimal("20"),
                new BigDecimal("220"),
                new BigDecimal("0.09"),
                new BigDecimal("2000"),
                new BigDecimal("1000"),
                new BigDecimal("2200"),
                1,
                List.of(new PortfolioReportData.Movement(
                        LocalDate.of(2026, 1, 5), "compra", "ECOPETROL.CL", "Ecopetrol",
                        BigDecimal.TEN, new BigDecimal("1000"), null)),
                List.of(point),
                List.of(new PortfolioReportData.AssetValue("ECOPETROL.CL", "Ecopetrol", new BigDecimal("200"))),
                List.of(new PortfolioReportData.AssetValue("ECOPETROL.CL", "Ecopetrol", new BigDecimal("20"))),
                List.of(new PortfolioReportData.Allocation(
                        "ECOPETROL.CL", "Ecopetrol", new BigDecimal("0.75"), null)),
                true,
                0,
                0, null, List.of());

        var html = renderer.render(data);

        assertThat(html)
                .contains("<article class=\"report\" id=\"portfolio-report\">")
                .contains("PORTAFOLIO DE PRUEBA")
                .contains("Cómo va tu portafolio")
                .contains("La Mejor")
                .contains("La Peor")
                .doesNotContain("Ganancias por activo", "<h3>Dividendos y rendimientos</h3>")
                .contains("Desde el inicio:")
                .contains("Dividendos acumulados")
                .contains("Composición del Portafolio")
                .contains("aria-label=\"Composición por activo\"")
                .contains("unified-bar")
                .contains("unified-seg")
                .contains("class=\"chart-end-label portfolio\"")
                .contains("Ecopetrol")
                .contains(".report-header")
                .contains("<svg")
                .doesNotContain("Por tipo de empresa")
                .doesNotContain("class=\"impact-ticker\"")
                .doesNotContain("TWR", "últimos 6 meses")
                .doesNotContain("COMENTARIO DE PRUEBA")
                .doesNotContain("th:text", "th:if", "th:utext", "${report");
    }

    @Test
    void rendersAnOptionalPlainLanguageNote() {
        var point = new PortfolioReportData.ChartPoint(
                LocalDate.of(2026, 1, 16), new BigDecimal("2200"), new BigDecimal("2000"));
        var data = new PortfolioReportData(
                "Portafolio de prueba", LocalDate.of(2026, 1, 5), LocalDate.of(2026, 1, 16),
                LocalDate.of(2026, 1, 2), LocalDate.of(2026, 1, 16), "COP",
                new BigDecimal("200"), new BigDecimal("0.10"),
                highlight("ECOPETROL.CL", "Ecopetrol", "180"), null,
                new BigDecimal("20"), new BigDecimal("220"),
                new BigDecimal("0.09"), new BigDecimal("2000"), new BigDecimal("1000"), new BigDecimal("2200"),
                0, List.of(), List.of(point), List.of(), List.of(), List.of(), true, 0, 0, null, List.of());

        var html = renderer.render(data, new PortfolioReportTemplateModel.Note(
                "Lo más importante de este periodo",
                "Tu portafolio creció y recibió dividendos.",
                List.of(
                        "Mantener una mezcla de empresas ayuda a repartir el riesgo.",
                        "Revisar la concentración antes del próximo aporte."),
                List.of(new PortfolioReportTemplateModel.Source(
                        "Banco de la República",
                        "https://www.banrep.gov.co/es/estadisticas/indicadores-economicos"))));

        assertThat(html)
                .contains("EN RESUMEN")
                .contains("Lo más importante de este periodo")
                .contains("Tu portafolio creció y recibió dividendos.")
                .contains("Mantener una mezcla de empresas ayuda a repartir el riesgo.")
                .contains("Revisar la concentración antes del próximo aporte.")
                .doesNotContain("th:text", "th:if", "${report");
    }

    /**
     * Los bolsillos se agrupan por moneda con su cadena de renovaciones, y la barra reparte el 100 %
     * del valor del portafolio entre acciones y bolsillos ya escalados.
     */
    @Test
    void rendersPocketGroupsAsAssetsOfTheDonut() {
        var usd = new PortfolioPocketPerformance.Group("USD", "Dólares", new BigDecimal("4000000"),
                new BigDecimal("4400000"), BigDecimal.ONE, new BigDecimal("400000"), new BigDecimal("150000"),
                new BigDecimal("0.0412"), new BigDecimal("0.10"), new BigDecimal("0.0587"), List.of(
                        pocketRow(LocalDate.of(2025, 9, 3), LocalDate.of(2025, 12, 7), "0.08"),
                        pocketRow(LocalDate.of(2025, 12, 7), LocalDate.of(2026, 6, 7), "0.0725")));
        var cop = new PortfolioPocketPerformance.Group("COP", "Ahorros en pesos", new BigDecimal("1000000"),
                new BigDecimal("990000"), BigDecimal.ONE, new BigDecimal("-10000"), new BigDecimal("-10000"),
                new BigDecimal("-0.01"), new BigDecimal("-0.01"), null,
                List.of(pocketRow(LocalDate.of(2026, 1, 10), LocalDate.of(2026, 7, 10), "-0.01")));
        var data = new PortfolioReportData(
                "Portafolio de prueba", LocalDate.of(2026, 1, 5), LocalDate.of(2026, 1, 16),
                LocalDate.of(2026, 1, 2), LocalDate.of(2026, 1, 16), "COP",
                new BigDecimal("200"), new BigDecimal("0.10"), null, null,
                new BigDecimal("20"), new BigDecimal("220"), new BigDecimal("0.09"),
                new BigDecimal("2000"), new BigDecimal("1000"), new BigDecimal("2200"),
                0, List.of(), List.of(), List.of(), List.of(),
                List.of(allocation("A.CL", "Alfa", "0.48"), allocation("B.CL", "Beta", "0.32")),
                true, 0, 0,
                new PortfolioReportData.PocketYield(new BigDecimal("390000"), new BigDecimal("0.0812"), List.of(usd, cop)),
                List.of(allocation("POCKET-USD", "Dólares", "0.15"), allocation("POCKET-COP", "Ahorros en pesos", "0.05")));

        var html = renderer.render(data);

        assertThat(html)
                .contains("¿Dónde está tu dinero?")
                .contains("Bolsillos y CDT")
                .contains("+$ 390.000 (8,12%)")
                .contains("Incluye el efecto de cambio del dólar")
                .containsSubsequence(">48%<", ">32%<", ">15%<", ">5%<")
                .containsSubsequence("Alfa", "Beta", "Dólares", "Ahorros en pesos");
    }

    /** Un ahorro solo en la moneda base no debe anunciar efecto cambiario, aunque el grupo traiga cero. */
    @Test
    void omitsCurrencyEffectPhraseForBaseCurrencyPockets() {
        var cop = new PortfolioPocketPerformance.Group("COP", "Ahorros en pesos", new BigDecimal("1000000"),
                new BigDecimal("1010000"), new BigDecimal("10000"), new BigDecimal("10000"),
                new BigDecimal("10000"), new BigDecimal("0.01"), new BigDecimal("0.01"), BigDecimal.ZERO,
                List.of(pocketRow(LocalDate.of(2026, 1, 10), LocalDate.of(2026, 7, 10), "0.01")));
        var data = new PortfolioReportData(
                "Portafolio de prueba", LocalDate.of(2026, 1, 5), LocalDate.of(2026, 1, 16),
                LocalDate.of(2026, 1, 2), LocalDate.of(2026, 1, 16), "COP",
                new BigDecimal("200"), new BigDecimal("0.10"), null, null,
                new BigDecimal("20"), new BigDecimal("220"), new BigDecimal("0.09"),
                new BigDecimal("2000"), new BigDecimal("1000"), new BigDecimal("2200"),
                0, List.of(), List.of(), List.of(), List.of(),
                List.of(allocation("A.CL", "Alfa", "0.6"), allocation("B.CL", "Beta", "0.4")),
                true, 0, 0,
                new PortfolioReportData.PocketYield(new BigDecimal("10000"), new BigDecimal("0.01"), List.of(cop)),
                List.of(allocation("POCKET-COP", "Ahorros en pesos", "0.05")));

        assertThat(renderer.render(data))
                .contains("+$ 10.000 (1,00%)")
                .doesNotContain("Incluye el efecto de cambio del dólar");
    }

    @Test
    void compositionBarShowsAtMostSixSegments() {
        var data = new PortfolioReportData(
                "Portafolio de prueba", LocalDate.of(2026, 1, 5), LocalDate.of(2026, 1, 16),
                LocalDate.of(2026, 1, 2), LocalDate.of(2026, 1, 16), "COP",
                new BigDecimal("200"), new BigDecimal("0.10"), null, null,
                new BigDecimal("20"), new BigDecimal("220"), new BigDecimal("0.09"),
                new BigDecimal("2000"), new BigDecimal("1000"), new BigDecimal("2200"),
                0, List.of(), List.of(), List.of(), List.of(),
                List.of(allocation("A.CL", "Alfa", "0.30"), allocation("B.CL", "Beta", "0.20"),
                        allocation("C.CL", "Gamma", "0.15"), allocation("D.CL", "Delta", "0.10"),
                        allocation("E.CL", "Epsilon", "0.08"), allocation("Z.CL", "Zeta", "0.07"),
                        allocation("CASH", "Efectivo", "0.05")),
                true, 0, 0, null,
                List.of(allocation("POCKET-USD", "Dólares", "0.05")));

        var html = renderer.render(data);

        assertThat(html.split("class=\"unified-seg\"").length - 1).isEqualTo(6);
        assertThat(html).contains("background-color:#95a5a6").contains(">Otros<");
    }

    private PortfolioPocketPerformance.Row pocketRow(LocalDate start, LocalDate end, String localReturn) {
        return new PortfolioPocketPerformance.Row("Bolsillo", "USD", start, end, BigDecimal.ONE, BigDecimal.ONE,
                BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, new BigDecimal(localReturn), BigDecimal.ONE,
                BigDecimal.ONE, BigDecimal.ONE, true);
    }

    private PortfolioReportData.Allocation allocation(String key, String name, String rate) {
        return new PortfolioReportData.Allocation(key, name, new BigDecimal(rate), null);
    }

    private PortfolioReportData.AssetHighlight highlight(String ticker, String name, String amount) {
        return new PortfolioReportData.AssetHighlight(ticker, name, new BigDecimal(amount), null);
    }
}
