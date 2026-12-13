package com.porbe.app.importer;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.porbe.app.auth.ApiException;
import com.porbe.app.operation.OperationRules;
import com.porbe.app.operation.PortfolioOperationRepository;
import com.porbe.app.portfolio.Portfolio;
import com.porbe.app.portfolio.PortfolioService;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.mock.web.MockMultipartFile;

/** La carrera entre la comprobación de hash y el INSERT debe terminar en 409, no en 500. */
class PortfolioImportRaceTest {

    @Test
    void mapsAUniqueViolationToTheDuplicateImportError() throws IOException {
        var portfolio = new Portfolio("Portafolio principal", "COP");
        var portfolios = mock(PortfolioService.class);
        when(portfolios.getPortfolio(1L)).thenReturn(portfolio);
        var batches = mock(ImportBatchRepository.class);
        when(batches.existsByPortfolioAndFileHash(any(), anyString())).thenReturn(false);
        when(batches.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("uq_import_batch_portfolio_file_hash"));
        var service = new PortfolioImportService(
                portfolios,
                batches,
                mock(PortfolioOperationRepository.class),
                new OperationRules(Clock.systemDefaultZone()),
                5000);

        assertThatThrownBy(() -> service.importWorkbook(1L, workbook(), "admin"))
                .isInstanceOf(ApiException.class)
                .hasMessage("Este archivo ya fue importado anteriormente.");
    }

    private MockMultipartFile workbook() throws IOException {
        try (var workbook = new XSSFWorkbook(); var output = new ByteArrayOutputStream()) {
            var sheet = workbook.createSheet("Operaciones");
            var headers = List.of("fecha", "operación", "ticker", "nombre", "cantidad",
                    "precio unitario", "comisión", "total del movimiento", "notas");
            var header = sheet.createRow(0);
            for (int column = 0; column < headers.size(); column++) {
                header.createCell(column).setCellValue(headers.get(column));
            }
            var row = sheet.createRow(1);
            row.createCell(0).setCellValue(LocalDate.now().minusDays(1).toString());
            row.createCell(1).setCellValue("compra");
            row.createCell(2).setCellValue("ECOPETROL.CL");
            row.createCell(3).setCellValue("Ecopetrol");
            row.createCell(4).setCellValue(10d);
            row.createCell(5).setCellValue(100d);
            row.createCell(6).setCellValue(0d);
            row.createCell(7).setCellValue(1000d);
            row.createCell(8).setCellValue("prueba");
            workbook.write(output);
            return new MockMultipartFile("file", "carrera.xlsx",
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", output.toByteArray());
        }
    }
}
