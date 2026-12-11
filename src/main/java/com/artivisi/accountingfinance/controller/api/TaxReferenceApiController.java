package com.artivisi.accountingfinance.controller.api;

import com.artivisi.accountingfinance.entity.TaxReferenceImport;
import com.artivisi.accountingfinance.enums.TaxReferenceType;
import com.artivisi.accountingfinance.service.TaxFilingCheckService;
import com.artivisi.accountingfinance.service.TaxFilingCheckService.LineCode;
import com.artivisi.accountingfinance.service.TaxFilingCheckService.PeriodCheck;
import com.artivisi.accountingfinance.service.TaxReferenceService;
import com.artivisi.accountingfinance.service.TaxReferenceService.ImportInput;
import com.artivisi.accountingfinance.service.TaxReferenceService.ImportResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Monthly tax check (issue #67): Coretax lists per masa, and the check of the ledger against the filing register
 * and those lists.
 */
@RestController
@RequestMapping("/api")
@Tag(name = "Monthly Tax Check", description = "Coretax exports per masa (faktur keluaran/masukan, bupot received, "
        + "taxpayer ledger) and the monthly check of the ledger against SPT Masa figures and Coretax data")
@RequiredArgsConstructor
public class TaxReferenceApiController {

    private final TaxReferenceService taxReferenceService;
    private final TaxFilingCheckService taxFilingCheckService;

    // ==================== Coretax lists ====================

    @PutMapping(path = "/tax-reference/{type}", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasAuthority('SCOPE_tax-filings:write')")
    @Operation(summary = "Replace a Coretax list for a masa",
            description = "type: faktur-keluaran, faktur-masukan, bupot-diterima, buku-besar. Replaces the rows of "
                    + "the type and masa; rows: [] records that DJP holds nothing. Each row carries the fields the "
                    + "check reads plus an optional raw object stored untouched. Required fields per type: "
                    + "faktur-*: nomorFaktur, tanggalFaktur, kodeTransaksi, dpp, ppn, status (referensi optional); "
                    + "bupot-diterima: nomorBupot, tanggalBupot, npwpPemotong, jenisPajak, dpp, pph, status "
                    + "(referensiJenis, referensiNomor, referensiTanggal optional; masaPajak YYYY-MM optional, when present it must "
                    + "equal period and replaces the tanggalBupot month check); buku-besar: transactionDate, "
                    + "accountingTypeCode, amount (credit +, debit -), periodCode (MMMMYYYY), revenueCode, paymentCode. "
                    + "The row date must fall in the masa. documentId links an uploaded export file.")
    @ApiResponse(responseCode = "200", description = "Imported")
    @ApiResponse(responseCode = "400", description = "Unknown type, bad period, missing field, date outside the masa")
    @ApiResponse(responseCode = "404", description = "documentId not found")
    public ResponseEntity<ImportResponse> replace(@PathVariable String type, @RequestParam String period,
                                                  @RequestBody ImportRequest request) {
        return ResponseEntity.ok(ImportResponse.from(taxReferenceService.replace(TaxReferenceType.fromSlug(type),
                parsePeriod(period), request.toInput(), null, request.documentId(), username())));
    }

    @PutMapping(path = "/tax-reference/{type}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority('SCOPE_tax-filings:write')")
    @Operation(summary = "Replace a Coretax list for a masa, with the original export file",
            description = "Part data: the JSON body of the JSON variant (documentId not allowed). Part file: the "
                    + "export as downloaded from Coretax; stored as a document, its SHA-256 recorded on the import.")
    @ApiResponse(responseCode = "200", description = "Imported")
    @ApiResponse(responseCode = "400", description = "Validation error")
    public ResponseEntity<ImportResponse> replaceWithFile(@PathVariable String type, @RequestParam String period,
                                                          @RequestPart("data") ImportRequest request,
                                                          @RequestPart("file") MultipartFile file) {
        return ResponseEntity.ok(ImportResponse.from(taxReferenceService.replace(TaxReferenceType.fromSlug(type),
                parsePeriod(period), request.toInput(), file, request.documentId(), username())));
    }

    @GetMapping("/tax-reference/{type}")
    @PreAuthorize("hasAuthority('SCOPE_tax-filings:read')")
    @Operation(summary = "Read the imported Coretax list of a masa")
    @ApiResponse(responseCode = "404", description = "Nothing imported for the type and masa")
    public ResponseEntity<ImportDetailResponse> get(@PathVariable String type, @RequestParam String period) {
        TaxReferenceType refType = TaxReferenceType.fromSlug(type);
        YearMonth masa = parsePeriod(period);
        TaxReferenceImport batch = taxReferenceService.find(refType, masa)
                .orElseThrow(() -> new EntityNotFoundException("Belum ada " + refType.getLabel() + " masa " + masa));
        return ResponseEntity.ok(ImportDetailResponse.from(batch));
    }

    // ==================== Check ====================

    @GetMapping("/close-checks/tax-filings")
    @PreAuthorize("hasAuthority('SCOPE_close-checks:read')")
    @Operation(summary = "Monthly tax check",
            description = "period=YYYY-MM for one masa or year=YYYY for twelve. Lines PPN_DPP, PPN_FP03, PPN_PAYABLE, "
                    + "PPH21, PPH23_CREDIT, PPH25, PPH4A2_SEWA with status MATCHED, DIFFERENCE, NOT_FILED, NOT_IMPORTED or "
                    + "NOT_CONFIGURED; bookAmount, reportedAmount, djpAmount, difference, basis, explanation, items. "
                    + "A line is open when not MATCHED and without explanation. Differences within "
                    + "app.tax-check.tolerance count as matched.")
    @ApiResponse(responseCode = "400", description = "Neither or both of period and year")
    public ResponseEntity<CheckResponse> check(@RequestParam(required = false) String period,
                                               @RequestParam(required = false) Integer year) {
        List<PeriodCheck> periods;
        if (period != null && year == null) {
            periods = List.of(taxFilingCheckService.check(parsePeriod(period)));
        } else if (period == null && year != null) {
            periods = taxFilingCheckService.checkYear(year);
        } else {
            throw new IllegalArgumentException("Isi period (YYYY-MM) atau year (YYYY), salah satu");
        }
        return ResponseEntity.ok(new CheckResponse(taxFilingCheckService.tolerance(),
                periods.stream().mapToLong(PeriodCheck::openCount).sum(), periods));
    }

    @PutMapping("/close-checks/tax-filings/{line}/explanation")
    @PreAuthorize("hasAuthority('SCOPE_tax-filings:write')")
    @Operation(summary = "Explain a difference of a check line for a masa",
            description = "An empty explanation removes it. The line stays DIFFERENCE but is no longer open.")
    @ApiResponse(responseCode = "400", description = "Unknown line or bad period")
    public ResponseEntity<Map<String, Object>> explain(@PathVariable String line, @RequestParam String period,
                                                       @RequestBody ExplanationRequest request) {
        LineCode code;
        try {
            code = LineCode.valueOf(line);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Baris pemeriksaan tidak dikenal: " + line, e);
        }
        YearMonth masa = parsePeriod(period);
        var saved = taxFilingCheckService.explain(masa, code, request.explanation(), username());
        return ResponseEntity.ok(Map.of("line", code, "period", masa.toString(),
                "explanation", saved == null ? "" : saved.getExplanation()));
    }

    // ==================== Helpers ====================

    private static YearMonth parsePeriod(String period) {
        if (period == null) {
            throw new IllegalArgumentException("period wajib diisi (YYYY-MM)");
        }
        try {
            return YearMonth.parse(period);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("period harus YYYY-MM: " + period, e);
        }
    }

    private static String username() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null) {
            throw new IllegalStateException("No authenticated user for a Coretax import");
        }
        return authentication.getName();
    }

    // ==================== DTOs ====================

    public record ImportRequest(
            @Schema(description = "Where the rows come from, e.g. coretax") String source,
            @Schema(description = "When the list was exported from Coretax") LocalDateTime exportedAt,
            @Schema(description = "Rows; [] when DJP holds nothing for the masa") List<Map<String, Object>> rows,
            @Schema(description = "Export file uploaded earlier as a document (JSON variant only)") UUID documentId) {

        ImportInput toInput() {
            return new ImportInput(source, exportedAt, rows);
        }
    }

    public record ImportResponse(String type, String period, int rowCount, int replacedRowCount,
                                 LocalDateTime importedAt, UUID documentId, String fileSha256) {
        static ImportResponse from(ImportResult result) {
            return new ImportResponse(result.type().getSlug(), result.period().toString(), result.rowCount(),
                    result.replacedRowCount(), result.importedAt(),
                    result.document() == null ? null : result.document().getId(), result.fileSha256());
        }
    }

    public record RowResponse(int rowNo, Map<String, Object> data, Map<String, Object> raw) {}

    public record ImportDetailResponse(String type, String period, String source, LocalDateTime exportedAt,
                                       LocalDateTime importedAt, String importedBy, int rowCount, UUID documentId,
                                       String fileSha256, List<RowResponse> rows) {
        static ImportDetailResponse from(TaxReferenceImport batch) {
            return new ImportDetailResponse(batch.getRefType().getSlug(),
                    YearMonth.of(batch.getPeriodYear(), batch.getPeriodMonth()).toString(), batch.getSource(),
                    batch.getExportedAt(), batch.getImportedAt(), batch.getImportedBy(), batch.getRowCount(),
                    batch.getDocument() == null ? null : batch.getDocument().getId(), batch.getFileSha256(),
                    batch.getRows().stream().map(r -> new RowResponse(r.getRowNo(), r.getData(), r.getRaw())).toList());
        }
    }

    public record CheckResponse(BigDecimal tolerance, long openCount, List<PeriodCheck> periods) {}

    public record ExplanationRequest(String explanation) {}
}
