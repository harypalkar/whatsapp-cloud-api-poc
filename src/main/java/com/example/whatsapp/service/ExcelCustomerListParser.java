package com.example.whatsapp.service;

import com.example.whatsapp.dto.CustomerUpsertRequest;
import com.example.whatsapp.exception.BusinessException;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Reads customer numbers from Excel or CSV and maps them into portal create/update requests.
 * Headers are optional. A single column of phone numbers is enough.
 */
@Component
public class ExcelCustomerListParser {

    public List<CustomerUpsertRequest> parse(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException("Upload an Excel or CSV file with customer numbers.", HttpStatus.BAD_REQUEST);
        }
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase(Locale.ROOT);
        try {
            if (name.endsWith(".csv") || name.endsWith(".txt")) {
                return parseCsv(file);
            }
            return parseExcel(file);
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new BusinessException("Could not read customer list: " + ex.getMessage(), HttpStatus.BAD_REQUEST);
        }
    }

    private List<CustomerUpsertRequest> parseExcel(MultipartFile file) throws Exception {
        DataFormatter formatter = new DataFormatter();
        try (Workbook workbook = WorkbookFactory.create(file.getInputStream())) {
            Sheet sheet = workbook.getSheetAt(0);
            if (sheet == null) {
                return List.of();
            }
            List<String[]> rows = new ArrayList<>();
            for (Row row : sheet) {
                if (row == null) {
                    continue;
                }
                int last = Math.max(row.getLastCellNum(), 2);
                String[] cols = new String[last];
                for (int i = 0; i < last; i++) {
                    Cell cell = row.getCell(i);
                    cols[i] = cell == null ? "" : formatter.formatCellValue(cell).trim();
                }
                if (!isBlank(cols)) {
                    rows.add(cols);
                }
            }
            return mapRows(rows);
        }
    }

    private List<CustomerUpsertRequest> parseCsv(MultipartFile file) throws Exception {
        List<String[]> rows = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank()) {
                    continue;
                }
                rows.add(line.split("[,;\\t]", -1));
            }
        }
        return mapRows(rows);
    }

    private List<CustomerUpsertRequest> mapRows(List<String[]> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        int nameIdx = 0;
        int mobileIdx = 1;
        int emailIdx = 2;
        boolean header = looksLikeHeader(rows.get(0));
        if (header) {
            String[] heads = rows.get(0);
            nameIdx = indexOf(heads, "name", "customer", "full name");
            mobileIdx = indexOf(heads, "mobile", "phone", "number", "whatsapp", "mobile no", "phone number");
            emailIdx = indexOf(heads, "email", "mail");
            if (mobileIdx < 0) {
                mobileIdx = firstPhoneColumn(rows, 1);
            }
            if (nameIdx < 0) {
                nameIdx = mobileIdx == 0 ? 1 : 0;
            }
        } else if (columnLooksLikePhone(rows, 0)) {
            mobileIdx = 0;
            nameIdx = rows.get(0).length > 1 ? 1 : -1;
        }
        List<CustomerUpsertRequest> out = new ArrayList<>();
        int start = header ? 1 : 0;
        for (int i = start; i < rows.size(); i++) {
            String[] cols = rows.get(i);
            String mobile = cell(cols, mobileIdx);
            if (!StringUtils.hasText(mobile)) {
                continue;
            }
            CustomerUpsertRequest req = new CustomerUpsertRequest();
            String name = cell(cols, nameIdx);
            req.setName(StringUtils.hasText(name) && !looksLikePhone(name) ? name : "Customer");
            req.setMobile(mobile);
            req.setEmail(cell(cols, emailIdx));
            req.setMarketingOptIn(true);
            req.setMarketingOptInSource("excel-import");
            out.add(req);
        }
        return out;
    }

    private static boolean looksLikeHeader(String[] row) {
        for (String col : row) {
            String v = col == null ? "" : col.toLowerCase(Locale.ROOT);
            if (v.contains("name") || v.contains("mobile") || v.contains("phone") || v.contains("number")
                    || v.contains("whatsapp") || v.contains("email")) {
                return true;
            }
        }
        return false;
    }

    private static int firstPhoneColumn(List<String[]> rows, int fromRow) {
        if (rows.size() <= fromRow) {
            return 0;
        }
        String[] sample = rows.get(fromRow);
        for (int i = 0; i < sample.length; i++) {
            if (looksLikePhone(sample[i])) {
                return i;
            }
        }
        return 0;
    }

    private static boolean columnLooksLikePhone(List<String[]> rows, int col) {
        int phones = 0;
        int checked = 0;
        for (String[] row : rows) {
            String v = cell(row, col);
            if (!StringUtils.hasText(v)) {
                continue;
            }
            checked++;
            if (looksLikePhone(v)) {
                phones++;
            }
        }
        return checked > 0 && phones >= Math.max(1, checked - 1);
    }

    private static boolean looksLikePhone(String value) {
        if (!StringUtils.hasText(value)) {
            return false;
        }
        String digits = value.replaceAll("\\D", "");
        return digits.length() >= 10 && digits.length() <= 15;
    }

    private static int indexOf(String[] heads, String... aliases) {
        for (int i = 0; i < heads.length; i++) {
            String h = heads[i] == null ? "" : heads[i].toLowerCase(Locale.ROOT).replace(".", "").trim();
            for (String alias : aliases) {
                if (h.equals(alias) || h.contains(alias)) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static String cell(String[] cols, int idx) {
        if (idx < 0 || cols == null || idx >= cols.length || cols[idx] == null) {
            return null;
        }
        return cols[idx].trim();
    }

    private static boolean isBlank(String[] cols) {
        for (String col : cols) {
            if (StringUtils.hasText(col)) {
                return false;
            }
        }
        return true;
    }
}
