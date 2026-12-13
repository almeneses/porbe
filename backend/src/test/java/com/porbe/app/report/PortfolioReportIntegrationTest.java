package com.porbe.app.report;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.greaterThan;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import tools.jackson.databind.ObjectMapper;
import com.porbe.app.PorbeApplication;
import com.porbe.app.importer.ImportBatch;
import com.porbe.app.importer.ImportBatchRepository;
import com.porbe.app.market.DailyMarketBar;
import com.porbe.app.market.MarketDataPersistenceService;
import com.porbe.app.market.MarketDataSeries;
import com.porbe.app.market.MarketInstrumentRepository;
import com.porbe.app.market.MarketPriceDailyRepository;
import com.porbe.app.operation.OperationType;
import com.porbe.app.operation.PortfolioOperation;
import com.porbe.app.operation.PortfolioOperationRepository;
import com.porbe.app.portfolio.PortfolioRepository;
import com.porbe.app.portfolio.PortfolioService;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/** Verifica generación, persistencia y descarga real de PNG y PDF. */
@SpringBootTest(classes = PorbeApplication.class)
@AutoConfigureMockMvc
class PortfolioReportIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private PortfolioReportRepository reportRepository;
    @Autowired private PortfolioReportScheduleRepository scheduleRepository;
    @Autowired private WhatsAppRecipientRepository recipientRepository;
    @Autowired private PortfolioReportScheduleService scheduleService;
    @Autowired private PortfolioOperationRepository operationRepository;
    @Autowired private ImportBatchRepository importBatchRepository;
    @Autowired private PortfolioRepository portfolioRepository;
    @Autowired private MarketPriceDailyRepository priceRepository;
    @Autowired private MarketInstrumentRepository instrumentRepository;
    @Autowired private PortfolioService portfolioService;
    @Autowired private MarketDataPersistenceService marketDataPersistenceService;

    @BeforeEach
    void cleanDatabase() {
        reportRepository.deleteAll();
        recipientRepository.deleteAll();
        scheduleRepository.deleteAll();
        priceRepository.deleteAll();
        instrumentRepository.deleteAll();
        operationRepository.deleteAll();
        importBatchRepository.deleteAll();
        portfolioRepository.deleteAll();
    }

    @Test
    void sessionResetRequiresAuthenticationAndCsrfAndRejectsADisabledService() throws Exception {
        mockMvc.perform(delete("/api/reports/whatsapp/session").with(csrf()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/reports/whatsapp/session").with(user("admin").roles("ADMIN")))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/reports/whatsapp/session")
                        .with(user("admin").roles("ADMIN")).with(csrf()))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("message").value("El servicio de WhatsApp Web está desactivado."));
    }

    @Test
    void generatesAndDownloadsBothReportFormats() throws Exception {
        var context = operationContext();
        save(context, LocalDate.of(2026, 1, 2), OperationType.DEPOSITO, null, null, null, "2000");
        save(context, LocalDate.of(2026, 1, 5), OperationType.COMPRA, "ECOPETROL.CL", "10", "100", "1000");
        save(context, LocalDate.of(2026, 1, 12), OperationType.DIVIDENDO, "ECOPETROL.CL", null, null, "20");
        persistPrices();

        var response = mockMvc.perform(post("/api/reports")
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"from\":\"2026-01-05\",\"to\":\"2026-01-16\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("READY"))
                .andExpect(jsonPath("$.portfolioName").value("Portafolio principal"))
                .andExpect(jsonPath("$.triggerType").value("MANUAL"))
                .andExpect(jsonPath("$.deliveryStatus").value("NOT_CONFIGURED"))
                .andExpect(jsonPath("$.imageSize", greaterThan(10000)))
                .andExpect(jsonPath("$.pdfSize", greaterThan(10000)))
                .andReturn().getResponse().getContentAsString();
        var id = objectMapper.readTree(response).get("id").asLong();

        mockMvc.perform(get("/api/reports/{id}/image", id).with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(content().contentType("image/png"))
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.startsWith("inline")))
                .andExpect(result -> {
                    var bytes = result.getResponse().getContentAsByteArray();
                    org.junit.jupiter.api.Assertions.assertArrayEquals(
                            new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47},
                            java.util.Arrays.copyOf(bytes, 4));
                    org.junit.jupiter.api.Assertions.assertEquals(
                            PortfolioReportArtifactRenderer.REPORT_WIDTH
                                    * PortfolioReportArtifactRenderer.IMAGE_SCALE,
                            ImageIO.read(new ByteArrayInputStream(bytes)).getWidth());
                });

        mockMvc.perform(get("/api/reports/{id}/pdf", id).with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/pdf"))
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.startsWith("attachment")))
                .andExpect(result -> org.junit.jupiter.api.Assertions.assertEquals(
                        "%PDF",
                        new String(result.getResponse().getContentAsByteArray(), 0, 4)));

        mockMvc.perform(get("/api/reports").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(id));
    }

    @Test
    void persistsTheWeeklyReportSchedule() throws Exception {
        mockMvc.perform(get("/api/reports/schedule").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.dayOfWeek").value("FRIDAY"))
                .andExpect(jsonPath("$.runTime").value("17:30"))
                .andExpect(jsonPath("$.timezone").value("America/Bogota"))
                .andExpect(jsonPath("$.deliveryConfigured").value(false))
                .andExpect(jsonPath("$.deliveryChannel").value("WHATSAPP_WEB"));

        mockMvc.perform(put("/api/reports/schedule")
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "enabled": false,
                                  "dayOfWeek": "MONDAY",
                                  "runTime": "07:15",
                                  "timezone": "America/Lima"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false))
                .andExpect(jsonPath("$.dayOfWeek").value("MONDAY"))
                .andExpect(jsonPath("$.runTime").value("07:15"))
                .andExpect(jsonPath("$.timezone").value("America/Lima"))
                .andExpect(jsonPath("$.nextRunAt").doesNotExist())
                .andExpect(jsonPath("$.updatedBy").value("admin"));

        mockMvc.perform(get("/api/reports/schedule").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false))
                .andExpect(jsonPath("$.timezone").value("America/Lima"));

        mockMvc.perform(put("/api/reports/ai-info")
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "enabled": true,
                                  "model": "gpt-5.5",
                                  "effort": "medium"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.model").value("gpt-5.5"))
                .andExpect(jsonPath("$.effort").value("medium"));

        mockMvc.perform(get("/api/reports/ai-info").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.model").value("gpt-5.5"))
                .andExpect(jsonPath("$.effort").value("medium"));

        mockMvc.perform(get("/api/reports/ai-info").param("refresh", "true")
                        .with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.model").value("gpt-5.5"))
                .andExpect(jsonPath("$.effort").value("medium"));

        mockMvc.perform(get("/api/reports/whatsapp/status").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("DISABLED"))
                .andExpect(jsonPath("$.ready").value(false));
    }

    @Test
    void claimsDueScheduleOnlyOnce() {
        var zone = ZoneId.of("America/Bogota");
        scheduleService.update(new PortfolioReportScheduleService.Request(
                true,
                DayOfWeek.from(java.time.ZonedDateTime.now(zone)),
                LocalTime.MIDNIGHT,
                zone.getId()), "admin");
        var createdAt = scheduleRepository.findById(PortfolioReportSchedule.WEEKLY_REPORT)
                .orElseThrow().getCreatedAt();
        assertThat(createdAt).isNotNull();

        var firstClaim = scheduleService.claimIfDue();

        assertTrue(firstClaim.isPresent());
        assertEquals(zone, firstClaim.orElseThrow());
        assertTrue(scheduleService.claimIfDue().isEmpty());
        assertThat(scheduleService.current().lastRunMessage()).isEqualTo("Generación automática en curso.");
        scheduleService.finish("SUCCESS", null);
        var saved = scheduleRepository.findById(PortfolioReportSchedule.WEEKLY_REPORT).orElseThrow();
        assertThat(saved.getCreatedAt()).isEqualTo(createdAt);
        assertThat(saved.getUpdatedAt()).isNotNull();
        assertThat(saved.getLastRunStatus()).isEqualTo("SUCCESS");
        assertThat(saved.getLastRunMessage()).isNull();
    }

    @Test
    void managesWhatsAppRecipients() throws Exception {
        var created = mockMvc.perform(post("/api/reports/whatsapp/recipients")
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Alejo",
                                  "phoneNumber": "+57 300 123 4567",
                                  "enabled": true
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Alejo"))
                .andExpect(jsonPath("$.phoneNumber").value("573001234567"))
                .andReturn().getResponse().getContentAsString();
        var id = objectMapper.readTree(created).get("id").asLong();

        mockMvc.perform(post("/api/reports/whatsapp/recipients")
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Duplicado",
                                  "phoneNumber": "573001234567",
                                  "enabled": true
                                }
                                """))
                .andExpect(status().isBadRequest());

        mockMvc.perform(put("/api/reports/whatsapp/recipients/{id}", id)
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Alejo personal",
                                  "phoneNumber": "573001234567",
                                  "enabled": false
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Alejo personal"))
                .andExpect(jsonPath("$.enabled").value(false));

        mockMvc.perform(get("/api/reports/whatsapp/recipients").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(id));

        mockMvc.perform(delete("/api/reports/whatsapp/recipients/{id}", id)
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf()))
                .andExpect(status().isNoContent());

        assertTrue(recipientRepository.findAll().isEmpty());
    }

    private OperationContext operationContext() {
        var portfolio = portfolioService.getOrCreateDefaultPortfolio();
        var batch = importBatchRepository.save(new ImportBatch(
                portfolio,
                "informe-test.xlsx",
                "f298d9f08da45cb89e98eef59f450b4b32bf0eb65bf737181193e236fee815cf",
                3,
                "admin"));
        return new OperationContext(portfolio, batch);
    }

    private void save(
            OperationContext context,
            LocalDate date,
            OperationType type,
            String ticker,
            String quantity,
            String unitPrice,
            String total) {
        operationRepository.save(new PortfolioOperation(
                context.portfolio(), context.batch(), date, type, ticker,
                ticker == null ? null : "Ecopetrol", decimal(quantity), decimal(unitPrice),
                BigDecimal.ZERO, decimal(total), null));
    }

    private void persistPrices() {
        marketDataPersistenceService.save(new MarketDataSeries(
                "ECOPETROL.CL", "Ecopetrol S.A.", "COP", "BVC", "EQUITY", "America/Bogota",
                new BigDecimal("120"),
                List.of(close(LocalDate.of(2026, 1, 2), "100"),
                        close(LocalDate.of(2026, 1, 9), "110"),
                        close(LocalDate.of(2026, 1, 16), "120"))),
                "TEST");
    }

    private DailyMarketBar close(LocalDate date, String amount) {
        var value = new BigDecimal(amount);
        return new DailyMarketBar(date, value, value, value, value, value, 1000L, true);
    }

    private BigDecimal decimal(String value) {
        return value == null ? null : new BigDecimal(value);
    }

    private record OperationContext(
            com.porbe.app.portfolio.Portfolio portfolio,
            ImportBatch batch) {
    }
}
