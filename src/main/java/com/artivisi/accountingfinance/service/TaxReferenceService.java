package com.artivisi.accountingfinance.service;

import com.artivisi.accountingfinance.entity.Document;
import com.artivisi.accountingfinance.entity.TaxReferenceImport;
import com.artivisi.accountingfinance.entity.TaxReferenceRow;
import com.artivisi.accountingfinance.enums.TaxReferenceType;
import com.artivisi.accountingfinance.repository.TaxReferenceImportRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.ZoneId;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Lists exported from Coretax per masa (issue #67): faktur keluaran, faktur masukan, bupot received and the
 * taxpayer ledger (buku besar). A re-import of a type and masa replaces the earlier one. Each row keeps the
 * normalized fields the check reads and, untouched, the "raw" object the caller sent.
 */
@Service
@Slf4j
@Transactional
public class TaxReferenceService {

    private static final Pattern PERIOD_CODE = Pattern.compile("^(\\d{2})(\\d{2})(\\d{4})$");
    private static final String RAW = "raw";
    /** Optional on bupot-diterima rows: the masa the bupot belongs to (YYYY-MM), which may precede tanggalBupot. */
    public static final String MASA_PAJAK = "masaPajak";

    private final TaxReferenceImportRepository importRepository;
    private final DocumentService documentService;
    private final List<String> allowedFileTypes;

    public TaxReferenceService(TaxReferenceImportRepository importRepository, DocumentService documentService,
                               @org.springframework.beans.factory.annotation.Value("${app.tax-reference.allowed-types}")
                               List<String> allowedFileTypes) {
        this.importRepository = importRepository;
        this.documentService = documentService;
        this.allowedFileTypes = List.copyOf(allowedFileTypes);
    }

    public record ImportInput(String source, LocalDateTime exportedAt, List<Map<String, Object>> rows) {}

    public record ImportResult(TaxReferenceType type, YearMonth period, int rowCount, int replacedRowCount,
                               LocalDateTime importedAt, Document document, String fileSha256) {}

    @jakarta.annotation.PostConstruct
    void validateAllowedTypes() {
        if (allowedFileTypes.isEmpty()) {
            throw new IllegalStateException("app.tax-reference.allowed-types kosong");
        }
    }

    @Transactional(readOnly = true)
    public Optional<TaxReferenceImport> find(TaxReferenceType type, YearMonth period) {
        return importRepository.findWithRows(type, period.getYear(), period.getMonthValue());
    }

    /**
     * Replaces the type's rows of the masa. An empty row list is a valid import: DJP holds nothing for the masa,
     * which the check reads differently from "not imported".
     *
     * The original export file is optional evidence: either uploaded with the rows (file) or uploaded earlier
     * (documentId), never both. Rows are validated before the file is stored.
     */
    public ImportResult replace(TaxReferenceType type, YearMonth period, ImportInput input,
                                org.springframework.web.multipart.MultipartFile file, java.util.UUID documentId,
                                String username) {
        if (file != null && documentId != null) {
            throw new IllegalArgumentException("Kirim file atau documentId, tidak keduanya");
        }
        if (input.source() == null || input.source().isBlank()) {
            throw new IllegalArgumentException("source wajib diisi (misalnya coretax)");
        }
        if (input.rows() == null) {
            throw new IllegalArgumentException("rows wajib diisi; kirim [] bila tidak ada data pada masa ini");
        }
        TaxReferenceImport batch = newBatch(type, period, input, username);
        Document document = exportDocument(file, documentId, username);
        batch.setDocument(document);
        batch.setFileSha256(document == null ? null : document.getChecksumSha256());

        int replaced = 0;
        Optional<TaxReferenceImport> existing = importRepository.findWithRows(type, period.getYear(), period.getMonthValue());
        if (existing.isPresent()) {
            replaced = existing.get().getRowCount();
            importRepository.delete(existing.get());
            importRepository.flush();
        }
        TaxReferenceImport saved = importRepository.save(batch);
        log.info("Coretax {} {} imported: {} rows, replaced {}", type, period, saved.getRowCount(), replaced);
        return new ImportResult(type, period, saved.getRowCount(), replaced, saved.getImportedAt(), document,
                saved.getFileSha256());
    }

    private static TaxReferenceImport newBatch(TaxReferenceType type, YearMonth period, ImportInput input, String username) {
        TaxReferenceImport batch = new TaxReferenceImport();
        batch.setRefType(type);
        batch.setPeriodYear(period.getYear());
        batch.setPeriodMonth(period.getMonthValue());
        batch.setSource(input.source().trim());
        batch.setExportedAt(input.exportedAt());
        batch.setImportedAt(LocalDateTime.now(ZoneId.systemDefault()));
        batch.setImportedBy(username);
        int rowNo = 0;
        for (Map<String, Object> input1 : input.rows()) {
            rowNo++;
            TaxReferenceRow row = new TaxReferenceRow();
            row.setTaxReferenceImport(batch);
            row.setRowNo(rowNo);
            row.setData(normalize(type, period, rowNo, input1));
            row.setRaw(raw(input1, rowNo));
            batch.getRows().add(row);
        }
        batch.setRowCount(rowNo);
        return batch;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> raw(Map<String, Object> input, int rowNo) {
        Object raw = input.get(RAW);
        if (raw != null && !(raw instanceof Map)) {
            throw new IllegalArgumentException("Baris " + rowNo + ": raw harus berupa objek");
        }
        return (Map<String, Object>) raw;
    }

    /** The optional Coretax export file: uploaded now (file), uploaded earlier (documentId), or none. */
    private Document exportDocument(org.springframework.web.multipart.MultipartFile file, java.util.UUID documentId,
                                    String username) {
        Document document = null;
        if (file != null) {
            if (file.isEmpty()) {
                throw new IllegalArgumentException("File ekspor Coretax kosong");
            }
            String filename = file.getOriginalFilename();
            if (filename == null || filename.isBlank() || filename.contains("..")) {
                throw new IllegalArgumentException("Nama file ekspor Coretax tidak valid: " + filename);
            }
            try {
                document = documentService.saveFromBytes(file.getBytes(), filename, file.getContentType(), username,
                        allowedFileTypes);
            } catch (java.io.IOException e) {
                throw new IllegalStateException("Gagal menyimpan file ekspor Coretax: " + e.getMessage(), e);
            }
        } else if (documentId != null) {
            document = documentService.findById(documentId);
        }
        return document;
    }

    private static Map<String, Object> normalize(TaxReferenceType type, YearMonth period, int rowNo, Map<String, Object> row) {
        if (row == null) {
            throw new IllegalArgumentException("Baris " + rowNo + " kosong");
        }
        Map<String, Object> data = new LinkedHashMap<>();
        row.forEach((key, value) -> {
            if (!RAW.equals(key) && value != null) {
                data.put(key, value);
            }
        });
        requireFields(type, data, rowNo);
        for (String field : type.getNumericFields()) {
            if (data.containsKey(field)) {
                data.put(field, number(data.get(field), rowNo, field));
            }
        }
        LocalDate date = date(data.get(type.getDateField()), rowNo, type.getDateField());
        data.put(type.getDateField(), date.toString());
        if (type == TaxReferenceType.BUPOT_DITERIMA && data.containsKey(MASA_PAJAK)) {
            // Bupot issued after its masa (issue #68): the masa pajak decides the import period, not the bupot date
            YearMonth masa = masaPajak(data.get(MASA_PAJAK), rowNo);
            if (!masa.equals(period)) {
                throw new IllegalArgumentException("Baris " + rowNo + ": " + MASA_PAJAK + " " + masa
                        + " di luar masa " + period);
            }
            data.put(MASA_PAJAK, masa.toString());
        } else if (!YearMonth.from(date).equals(period)) {
            throw new IllegalArgumentException("Baris " + rowNo + ": " + type.getDateField() + " " + date
                    + " di luar masa " + period);
        }
        if (type == TaxReferenceType.BUKU_BESAR) {
            putPeriodRange(data, rowNo);
        }
        return data;
    }

    private static void requireFields(TaxReferenceType type, Map<String, Object> data, int rowNo) {
        for (String field : type.getRequiredFields()) {
            Object value = data.get(field);
            if (value == null || (value instanceof String text && text.isBlank())) {
                throw new IllegalArgumentException("Baris " + rowNo + ": " + field + " wajib diisi");
            }
        }
    }

    /** Buku besar periodCode MMMMYYYY (start month, end month, year) to periodStart and periodEnd. */
    private static void putPeriodRange(Map<String, Object> data, int rowNo) {
        String code = String.valueOf(data.get("periodCode"));
        var matcher = PERIOD_CODE.matcher(code);
        if (!matcher.matches()) {
            throw new IllegalArgumentException("Baris " + rowNo + ": periodCode harus MMMMYYYY, diterima " + code);
        }
        int year = Integer.parseInt(matcher.group(3));
        int startMonth = Integer.parseInt(matcher.group(1));
        int endMonth = Integer.parseInt(matcher.group(2));
        if (startMonth < 1 || startMonth > 12 || endMonth < startMonth || endMonth > 12) {
            throw new IllegalArgumentException("Baris " + rowNo + ": periodCode " + code + " bukan rentang bulan");
        }
        data.put("periodCode", code);
        data.put("periodStart", YearMonth.of(year, startMonth).atDay(1).toString());
        data.put("periodEnd", YearMonth.of(year, endMonth).atEndOfMonth().toString());
    }

    private static BigDecimal number(Object value, int rowNo, String field) {
        if (value instanceof Number n) {
            return new BigDecimal(n.toString());
        }
        try {
            return new BigDecimal(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Baris " + rowNo + ": " + field + " bukan angka: " + value, e);
        }
    }

    private static YearMonth masaPajak(Object value, int rowNo) {
        String text = String.valueOf(value).trim();
        try {
            return YearMonth.parse(text);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("Baris " + rowNo + ": " + MASA_PAJAK + " bukan YYYY-MM: " + value, e);
        }
    }

    private static LocalDate date(Object value, int rowNo, String field) {
        String text = String.valueOf(value).trim();
        try {
            return LocalDate.parse(text.length() > 10 ? text.substring(0, 10) : text);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("Baris " + rowNo + ": " + field + " bukan tanggal YYYY-MM-DD: " + value, e);
        }
    }
}
