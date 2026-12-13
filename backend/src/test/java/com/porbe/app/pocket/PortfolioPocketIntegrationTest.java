package com.porbe.app.pocket;

import static org.hamcrest.Matchers.greaterThan;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.porbe.app.PorbeApplication;
import com.porbe.app.importer.ImportBatch;
import com.porbe.app.importer.ImportBatchRepository;
import com.porbe.app.importer.ImportSourceType;
import com.porbe.app.operation.OperationType;
import com.porbe.app.operation.PortfolioOperation;
import com.porbe.app.operation.PortfolioOperationRepository;
import com.porbe.app.portfolio.PortfolioService;
import java.math.BigDecimal;
import java.util.UUID;
import java.time.LocalDate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/** CRUD y reglas de un bolsillo a través de la API. */
@SpringBootTest(classes = PorbeApplication.class)
@AutoConfigureMockMvc
class PortfolioPocketIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private PortfolioPocketRepository repository;
    @Autowired private PortfolioService portfolioService;
    @Autowired private PortfolioOperationRepository operationRepository;
    @Autowired private ImportBatchRepository importBatchRepository;

    private Long portfolioId;

    @BeforeEach
    void setUp() {
        repository.deleteAll();
        operationRepository.deleteAll();
        importBatchRepository.deleteAll();
        var portfolio = portfolioService.getOrCreateDefaultPortfolio();
        portfolioId = portfolio.getId();
        var batch = importBatchRepository.save(new ImportBatch(
                portfolio, "pocket-funding.xlsx", "pocket-funding-" + UUID.randomUUID(), 1, "test",
                ImportSourceType.MANUAL));
        operationRepository.save(new PortfolioOperation(
                portfolio, batch, LocalDate.now().minusDays(100), OperationType.DEPOSITO,
                null, null, null, null, BigDecimal.ZERO, new BigDecimal("10000000"), null));
        operationRepository.save(new PortfolioOperation(
                portfolio, batch, LocalDate.now().minusDays(140), OperationType.COMPRA_USD,
                null, null, new BigDecimal("1500"), new BigDecimal("4000"), BigDecimal.ZERO,
                new BigDecimal("6000000"), null));
    }

    @AfterEach
    void cleanDatabase() {
        repository.deleteAll();
        operationRepository.deleteAll();
        importBatchRepository.deleteAll();
    }

    @Test
    void createsListsAccruesAndClosesAPocket() throws Exception {
        var response = mockMvc.perform(post("/api/pockets?portfolioId=" + portfolioId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(pocket(LocalDate.now().minusDays(30), "1000000", "10", 90))
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf().asHeader()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.accruedYield", greaterThan(0.0)))
                .andExpect(jsonPath("$.balance", greaterThan(1000000.0)))
                .andReturn().getResponse().getContentAsString();

        var id = tools.jackson.databind.json.JsonMapper.builder().build()
                .readTree(response).get("id").asLong();

        mockMvc.perform(get("/api/pockets?portfolioId=" + portfolioId)
                        .with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].name").value("Bolsillo de viaje"));

        mockMvc.perform(post("/api/pockets/" + id + "/close?portfolioId=" + portfolioId)
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf().asHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED"))
                .andExpect(jsonPath("$.closedAt").isNotEmpty())
                .andExpect(jsonPath("$.deletable").value(false));
    }

    @Test
    void rejectsAFutureStartAndAnUnboundedRate() throws Exception {
        mockMvc.perform(post("/api/pockets?portfolioId=" + portfolioId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(pocket(LocalDate.now().plusDays(1), "1000000", "10", 90))
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf().asHeader()))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/pockets?portfolioId=" + portfolioId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(pocket(LocalDate.now().minusDays(1), "1000000", "2000", 90))
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf().asHeader()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsAPrincipalLargerThanTheAvailableCash() throws Exception {
        mockMvc.perform(post("/api/pockets?portfolioId=" + portfolioId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(pocket(LocalDate.now().minusDays(1), "6000000", "10", 90))
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf().asHeader()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void refusesToDeleteAPocketThatAlreadyEarned() throws Exception {
        var response = mockMvc.perform(post("/api/pockets?portfolioId=" + portfolioId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(pocket(LocalDate.now().minusDays(30), "1000000", "10", 90))
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf().asHeader()))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        var id = tools.jackson.databind.json.JsonMapper.builder().build()
                .readTree(response).get("id").asLong();

        mockMvc.perform(delete("/api/pockets/" + id + "?portfolioId=" + portfolioId)
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf().asHeader()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void refusesToDeleteAClosedPocketThatEarnedSoTheHistorySurvives() throws Exception {
        var id = createPocket("Bolsillo cerrado", "COP", "1000000", "10", LocalDate.now().minusDays(30), 90);
        mockMvc.perform(post("/api/pockets/" + id + "/close?portfolioId=" + portfolioId)
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf().asHeader()))
                .andExpect(status().isOk());

        mockMvc.perform(delete("/api/pockets/" + id + "?portfolioId=" + portfolioId)
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf().asHeader()))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/pockets?portfolioId=" + portfolioId)
                        .with(user("admin").roles("ADMIN")))
                .andExpect(jsonPath("$[0].status").value("CLOSED"))
                .andExpect(jsonPath("$[0].deletable").value(false));
    }

    @Test
    void deletesAPocketThatDidNotEarnYet() throws Exception {
        var today = LocalDate.now(java.time.ZoneId.of("America/Bogota"));
        var id = createPocket("Bolsillo del día", "COP", "1000000", "10", today, 90);
        mockMvc.perform(delete("/api/pockets/" + id + "?portfolioId=" + portfolioId)
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf().asHeader()))
                .andExpect(status().isNoContent());
    }

    @Test
    void reopensAUsdPocketWithItsYieldAfterClosing() throws Exception {
        var today = LocalDate.now(java.time.ZoneId.of("America/Bogota"));
        var first = createPocket("Bolsillo de junio", "USD", "873.10", "4", today.minusDays(130), 130);
        mockMvc.perform(post("/api/pockets/" + first + "/close?portfolioId=" + portfolioId)
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf().asHeader()))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/pockets?portfolioId=" + portfolioId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(pocketJson("Bolsillo renovado", "USD", "1505", "4", today, 130))
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf().asHeader()))
                .andExpect(status().isCreated());
    }

    private Long createPocket(
            String name, String currency, String principal, String rate, LocalDate start, int termDays) throws Exception {
        var response = mockMvc.perform(post("/api/pockets?portfolioId=" + portfolioId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(pocketJson(name, currency, principal, rate, start, termDays))
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf().asHeader()))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return tools.jackson.databind.json.JsonMapper.builder().build()
                .readTree(response).get("id").asLong();
    }

    private String pocket(LocalDate start, String principal, String rate, int termDays) {
        return pocketJson("Bolsillo de viaje", "COP", principal, rate, start, termDays);
    }

    private String pocketJson(
            String name, String currency, String principal, String rate, LocalDate start, int termDays) {
        return """
                {
                  "name": "%s",
                  "type": "BOLSILLO",
                  "currency": "%s",
                  "principal": %s,
                  "annualRate": %s,
                  "startDate": "%s",
                  "termDays": %d
                }
                """.formatted(name, currency, principal, rate, start, termDays);
    }
}
