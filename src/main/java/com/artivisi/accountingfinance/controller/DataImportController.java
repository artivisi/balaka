package com.artivisi.accountingfinance.controller;

import com.artivisi.accountingfinance.entity.DataImportWindow;
import com.artivisi.accountingfinance.enums.AuditEventType;
import com.artivisi.accountingfinance.security.Permission;
import com.artivisi.accountingfinance.service.DataImportService;
import com.artivisi.accountingfinance.service.DataImportWindowService;
import com.artivisi.accountingfinance.service.SecurityAuditService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.io.IOException;
import java.time.format.DateTimeFormatter;

@Controller
@RequestMapping("/settings/import")
@RequiredArgsConstructor
@Slf4j
@PreAuthorize("hasAuthority('" + Permission.DATA_IMPORT + "')")
public class DataImportController {

    private static final String ATTR_ERROR_MESSAGE = "errorMessage";
    private static final String ATTR_SUCCESS_MESSAGE = "successMessage";
    private static final String ATTR_CURRENT_PAGE = "currentPage";
    private static final String REDIRECT_IMPORT = "redirect:/settings/import";
    private static final String WINDOW_CLOSED_MESSAGE =
            "Import ditutup. Buka jendela import terlebih dahulu.";
    private static final DateTimeFormatter WINDOW_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    private final DataImportService dataImportService;
    private final DataImportWindowService dataImportWindowService;
    private final SecurityAuditService securityAuditService;

    @GetMapping
    public String index(Model model) {
        model.addAttribute(ATTR_CURRENT_PAGE, "settings");
        model.addAttribute("importWindow", dataImportWindowService.findOpen().orElse(null));
        model.addAttribute("windowMinMinutes", DataImportWindowService.MIN_MINUTES);
        model.addAttribute("windowMaxMinutes", DataImportWindowService.MAX_MINUTES);
        return "import/index";
    }

    @PostMapping("/window")
    public String openWindow(
            @RequestParam("minutes") int minutes,
            Authentication authentication,
            RedirectAttributes redirectAttributes) {
        try {
            DataImportWindow window = dataImportWindowService.open(minutes, authentication.getName());
            securityAuditService.log(AuditEventType.SETTINGS_CHANGE,
                    "Data import window opened for " + minutes + " minutes, until " + window.getExpiresAt());
            redirectAttributes.addFlashAttribute(ATTR_SUCCESS_MESSAGE,
                    "Jendela import dibuka sampai " + window.getExpiresAt().format(WINDOW_TIME));
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute(ATTR_ERROR_MESSAGE,
                    "Durasi jendela import harus " + DataImportWindowService.MIN_MINUTES + " sampai "
                            + DataImportWindowService.MAX_MINUTES + " menit");
        }
        return REDIRECT_IMPORT;
    }

    @PostMapping("/window/close")
    public String closeWindow(Authentication authentication, RedirectAttributes redirectAttributes) {
        try {
            dataImportWindowService.close(authentication.getName());
            securityAuditService.log(AuditEventType.SETTINGS_CHANGE, "Data import window closed");
            redirectAttributes.addFlashAttribute(ATTR_SUCCESS_MESSAGE, "Jendela import ditutup");
        } catch (IllegalStateException e) {
            redirectAttributes.addFlashAttribute(ATTR_ERROR_MESSAGE, "Tidak ada jendela import yang terbuka");
        }
        return REDIRECT_IMPORT;
    }

    @PostMapping
    public String importData(
            @RequestParam("file") MultipartFile file,
            Authentication authentication,
            RedirectAttributes redirectAttributes) {

        if (dataImportWindowService.findOpen().isEmpty()) {
            securityAuditService.log(AuditEventType.DATA_IMPORT,
                    "Data import refused: no import window is open", false);
            redirectAttributes.addFlashAttribute(ATTR_ERROR_MESSAGE, WINDOW_CLOSED_MESSAGE);
            return REDIRECT_IMPORT;
        }

        if (file.isEmpty()) {
            redirectAttributes.addFlashAttribute(ATTR_ERROR_MESSAGE, "File tidak boleh kosong");
            return REDIRECT_IMPORT;
        }

        String filename = file.getOriginalFilename();
        if (filename == null || !filename.toLowerCase().endsWith(".zip")) {
            redirectAttributes.addFlashAttribute(ATTR_ERROR_MESSAGE, "Format file tidak didukung. Gunakan file ZIP hasil ekspor.");
            return REDIRECT_IMPORT;
        }

        boolean accountFilesAllowed = authentication.getAuthorities().stream()
                .anyMatch(a -> Permission.USER_EDIT.equals(a.getAuthority()));

        try {
            byte[] zipData = file.getBytes();
            DataImportService.ImportResult result = dataImportService.importUploadedData(
                    zipData, accountFilesAllowed, authentication.getName());

            String message = String.format(
                "Import berhasil: %d record data, %d dokumen dalam %d ms",
                result.totalRecords(),
                result.documentCount(),
                result.durationMs()
            );
            securityAuditService.log(AuditEventType.DATA_IMPORT,
                    "Data import completed: " + result.totalRecords() + " records, "
                            + result.documentCount() + " documents");
            for (DataImportService.RoleGrant grant : result.roleGrants()) {
                securityAuditService.log(AuditEventType.USER_ROLE_CHANGE,
                        "Data import granted role " + grant.role() + " to user " + grant.username());
            }
            redirectAttributes.addFlashAttribute(ATTR_SUCCESS_MESSAGE, message);
            log.info("Data import completed: {}", message);

            return REDIRECT_IMPORT;
        } catch (IOException e) {
            log.warn("Error importing data: {}", e.getMessage(), e);
            securityAuditService.log(AuditEventType.DATA_IMPORT, "Data import failed: " + e.getMessage(), false);
            redirectAttributes.addFlashAttribute(ATTR_ERROR_MESSAGE, "Error import: " + e.getMessage());
            return REDIRECT_IMPORT;
        } catch (Exception e) {
            log.warn("Unexpected error during import: {}", e.getMessage(), e);
            securityAuditService.log(AuditEventType.DATA_IMPORT, "Data import failed: " + e.getMessage(), false);
            redirectAttributes.addFlashAttribute(ATTR_ERROR_MESSAGE, "Error: " + e.getMessage());
            return REDIRECT_IMPORT;
        }
    }
}
