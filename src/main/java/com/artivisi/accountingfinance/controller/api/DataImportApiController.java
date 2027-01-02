package com.artivisi.accountingfinance.controller.api;

import com.artivisi.accountingfinance.enums.AuditEventType;
import com.artivisi.accountingfinance.service.DataImportService;
import com.artivisi.accountingfinance.service.DataImportWindowService;
import com.artivisi.accountingfinance.service.SecurityAuditService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;

@RestController
@RequestMapping("/api/data-import")
@Tag(name = "Data Import", description = "Bulk data import via ZIP file (CSV-based)")
@PreAuthorize("hasAuthority('SCOPE_data:import')")
@RequiredArgsConstructor
@Slf4j
public class DataImportApiController {

    private final DataImportService dataImportService;
    private final DataImportWindowService dataImportWindowService;
    private final SecurityAuditService securityAuditService;

    /**
     * Runs only while an import window is open (opened by an administrator at /settings/import);
     * otherwise 409. An archive with rows for users, roles, Telegram links or the audit log is
     * refused with 400: account data is imported through the web page only.
     */
    @PostMapping
    public ResponseEntity<ImportResultDto> importData(@RequestParam("file") MultipartFile file,
                                                      Authentication authentication) throws IOException {
        try {
            dataImportWindowService.requireOpen();
        } catch (IllegalStateException e) {
            securityAuditService.log(AuditEventType.DATA_IMPORT,
                    "API: Data import refused: no import window is open", false);
            throw e;
        }

        if (file.isEmpty()) {
            throw new IllegalArgumentException("File must not be empty");
        }

        String filename = file.getOriginalFilename();
        if (filename == null || !filename.toLowerCase().endsWith(".zip")) {
            throw new IllegalArgumentException("Only ZIP files are supported");
        }

        DataImportService.ImportResult result;
        try {
            result = dataImportService.importUploadedData(file.getBytes(), false, authentication.getName());
        } catch (IllegalArgumentException e) {
            securityAuditService.log(AuditEventType.DATA_IMPORT,
                    "API: Data import refused: " + e.getMessage(), false);
            throw e;
        }

        securityAuditService.log(AuditEventType.DATA_IMPORT,
                "API: Data import completed: " + result.totalRecords() + " records, "
                        + result.documentCount() + " documents in " + result.durationMs() + "ms");

        log.info("API data import completed: {} records, {} documents in {}ms",
                result.totalRecords(), result.documentCount(), result.durationMs());

        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new ImportResultDto(result.totalRecords(), result.documentCount(), result.durationMs()));
    }

    record ImportResultDto(int totalRecords, int documentCount, long durationMs) {}
}
