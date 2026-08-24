package com.example.whatsapp.service;

import com.example.whatsapp.dto.CustomerUpsertRequest;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayOutputStream;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ExcelCustomerListParserTest {

    private final ExcelCustomerListParser parser = new ExcelCustomerListParser();

    @Test
    void readsNameAndMobileFromExcelHeader() throws Exception {
        try (XSSFWorkbook wb = new XSSFWorkbook()) {
            var sheet = wb.createSheet("Customers");
            var header = sheet.createRow(0);
            header.createCell(0).setCellValue("Name");
            header.createCell(1).setCellValue("Mobile");
            var row = sheet.createRow(1);
            row.createCell(0).setCellValue("Harish");
            row.createCell(1).setCellValue("7506426501");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            wb.write(out);
            MockMultipartFile file = new MockMultipartFile(
                    "file", "customers.xlsx",
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                    out.toByteArray());
            List<CustomerUpsertRequest> rows = parser.parse(file);
            assertThat(rows).hasSize(1);
            assertThat(rows.get(0).getName()).isEqualTo("Harish");
            assertThat(rows.get(0).getMobile()).isEqualTo("7506426501");
            assertThat(rows.get(0).getMarketingOptInSource()).isEqualTo("excel-import");
        }
    }

    @Test
    void readsSingleColumnOfNumbers() throws Exception {
        try (XSSFWorkbook wb = new XSSFWorkbook()) {
            var sheet = wb.createSheet();
            sheet.createRow(0).createCell(0).setCellValue("917718986249");
            sheet.createRow(1).createCell(0).setCellValue("7718884343");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            wb.write(out);
            MockMultipartFile file = new MockMultipartFile(
                    "file", "numbers.xlsx",
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                    out.toByteArray());
            List<CustomerUpsertRequest> rows = parser.parse(file);
            assertThat(rows).hasSize(2);
            assertThat(rows.get(0).getMobile()).isEqualTo("917718986249");
            assertThat(rows.get(1).getMobile()).isEqualTo("7718884343");
        }
    }
}
