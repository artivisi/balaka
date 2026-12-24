package com.artivisi.accountingfinance.controller;

import com.artivisi.accountingfinance.entity.PayrollDetail;
import com.artivisi.accountingfinance.entity.PayrollAdditionType;
import com.artivisi.accountingfinance.entity.PayrollRun;
import com.artivisi.accountingfinance.entity.PayrollStatus;
import com.artivisi.accountingfinance.security.Permission;
import com.artivisi.accountingfinance.service.PayrollReportService;
import com.artivisi.accountingfinance.service.EmployeeService;
import com.artivisi.accountingfinance.service.PayrollReconciliationService;
import com.artivisi.accountingfinance.service.PayrollService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.time.ZoneId;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

@Controller
@RequestMapping("/payroll")
@org.springframework.security.access.prepost.PreAuthorize("hasAuthority('" + com.artivisi.accountingfinance.security.Permission.PAYROLL_VIEW + "')")
public class PayrollController {

    private static final String ATTR_CURRENT_PAGE = "currentPage";
    private static final String ATTR_SUCCESS_MESSAGE = "successMessage";
    private static final String ATTR_ERROR_MESSAGE = "errorMessage";
    private static final String ATTR_PAYROLL_RUN = "payrollRun";
    private static final String PAYROLL_NOT_FOUND = "Payroll tidak ditemukan";
    private static final String PAGE_PAYROLL = "payroll";
    private static final String REDIRECT_PAYROLL = "redirect:/payroll";
    private static final String CONTENT_TYPE_XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private static final String ATTACHMENT_FILENAME = "attachment; filename=\"";
    private static final String EXT_XLSX = ".xlsx";
    private static final String VIEW_FORM = "payroll/form";
    private static final String ATTR_RISK_CLASSES = "riskClasses";
    private static final String MSG_PAYROLL_PERIODE = "Payroll periode ";

    private final PayrollService payrollService;
    private final PayrollReportService payrollReportService;
    private final PayrollReconciliationService payrollReconciliationService;
    private final EmployeeService employeeService;
    private final com.artivisi.accountingfinance.service.PayrollPaymentService payrollPaymentService;
    private final com.artivisi.accountingfinance.repository.ChartOfAccountRepository chartOfAccountRepository;

    public PayrollController(PayrollService payrollService, PayrollReportService payrollReportService,
                             PayrollReconciliationService payrollReconciliationService,
                             EmployeeService employeeService,
                             com.artivisi.accountingfinance.service.PayrollPaymentService payrollPaymentService,
                             com.artivisi.accountingfinance.repository.ChartOfAccountRepository chartOfAccountRepository) {
        this.payrollPaymentService = payrollPaymentService;
        this.chartOfAccountRepository = chartOfAccountRepository;
        this.payrollService = payrollService;
        this.payrollReportService = payrollReportService;
        this.payrollReconciliationService = payrollReconciliationService;
        this.employeeService = employeeService;
    }

    @GetMapping
    public String list(
            @RequestParam(required = false) PayrollStatus status,
            @RequestParam(required = false) Boolean outstandingNetPay,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            Model model
    ) {
        Pageable pageable = PageRequest.of(page, size);
        Page<PayrollRun> payrollRuns;
        if (Boolean.TRUE.equals(outstandingNetPay)) {
            List<PayrollRun> runs = payrollPaymentService.runsWithOutstandingNetPay();
            int from = (int) Math.min(pageable.getOffset(), runs.size());
            int to = (int) Math.min((long) from + size, runs.size());
            payrollRuns = new org.springframework.data.domain.PageImpl<>(runs.subList(from, to), pageable, runs.size());
        } else {
            payrollRuns = payrollService.findByStatus(status, pageable);
        }
        model.addAttribute("outstandingNetPay", Boolean.TRUE.equals(outstandingNetPay));

        model.addAttribute("payrollRuns", payrollRuns);
        model.addAttribute("statuses", List.of(PayrollStatus.values()));
        model.addAttribute("selectedStatus", status);
        model.addAttribute(ATTR_CURRENT_PAGE, PAGE_PAYROLL);

        return "payroll/list";
    }

    @GetMapping("/new")
    @PreAuthorize("hasAuthority('" + Permission.PAYROLL_CREATE + "')")
    public String newPayrollForm(Model model) {
        model.addAttribute("payrollForm", new PayrollForm());
        model.addAttribute(ATTR_CURRENT_PAGE, PAGE_PAYROLL);
        model.addAttribute(ATTR_RISK_CLASSES, getRiskClasses());

        // Suggest next period
        YearMonth suggestedPeriod = YearMonth.now(ZoneId.systemDefault());
        model.addAttribute("suggestedPeriod", suggestedPeriod.toString());

        return VIEW_FORM;
    }

    @PostMapping("/create")
    @PreAuthorize("hasAuthority('" + Permission.PAYROLL_CREATE + "')")
    public String createPayroll(
            @Valid @ModelAttribute PayrollForm form,
            BindingResult bindingResult,
            RedirectAttributes redirectAttributes,
            Model model
    ) {
        if (bindingResult.hasErrors()) {
            model.addAttribute(ATTR_RISK_CLASSES, getRiskClasses());
            model.addAttribute(ATTR_CURRENT_PAGE, PAGE_PAYROLL);
            return VIEW_FORM;
        }

        try {
            YearMonth period = YearMonth.parse(form.getPeriod());

            if (payrollService.existsByPeriod(period.toString())) {
                bindingResult.rejectValue("period", "duplicate", "Payroll untuk periode ini sudah ada");
                model.addAttribute(ATTR_RISK_CLASSES, getRiskClasses());
                model.addAttribute(ATTR_CURRENT_PAGE, PAGE_PAYROLL);
                return VIEW_FORM;
            }

            // Create and calculate payroll
            PayrollRun payrollRun = payrollService.createAndCalculatePayroll(period, form.getJkkRiskClass());

            redirectAttributes.addFlashAttribute(ATTR_SUCCESS_MESSAGE,
                "Payroll untuk periode " + period.toString() + " berhasil dibuat dan dikalkulasi");

            return REDIRECT_PAYROLL + "/" + payrollRun.getId();

        } catch (Exception e) {
            redirectAttributes.addFlashAttribute(ATTR_ERROR_MESSAGE, e.getMessage());
            return REDIRECT_PAYROLL + "/new";
        }
    }

    @GetMapping("/{id}")
    public String detail(@PathVariable UUID id, Model model) {
        PayrollRun payrollRun = payrollService.findById(id)
            .orElseThrow(() -> new IllegalArgumentException(PAYROLL_NOT_FOUND));

        var details = payrollService.getPayrollDetails(id);

        model.addAttribute(ATTR_PAYROLL_RUN, payrollRun);
        model.addAttribute("details", details);
        model.addAttribute("additions", payrollService.getAdditions(id));
        model.addAttribute("additionEmployees", employeeService.findActiveEmployees());
        model.addAttribute("additionTypes", PayrollAdditionType.values());
        model.addAttribute("salaryWarnings", payrollReconciliationService.warningsForRun(id));
        model.addAttribute("salaryBookedOutside", payrollRun.canPost()
                ? payrollReconciliationService.salaryBookedOutsideRun(id) : List.of());
        model.addAttribute("runPayments", payrollPaymentService.summarize(payrollRun));
        if (payrollRun.isPosted()) {
            model.addAttribute("cashBankAccounts", chartOfAccountRepository.findCashBankAccounts());
            model.addAttribute("expenseAccounts", chartOfAccountRepository.findExpenseAccounts());
        }
        model.addAttribute(ATTR_CURRENT_PAGE, PAGE_PAYROLL);

        return "payroll/detail";
    }

    @PostMapping("/{id}/additions")
    @PreAuthorize("hasAuthority('" + Permission.PAYROLL_CREATE + "')")
    public String addAddition(
            @PathVariable UUID id,
            @RequestParam UUID employeeId,
            @RequestParam PayrollAdditionType additionType,
            @RequestParam BigDecimal amount,
            @RequestParam(required = false) String description,
            RedirectAttributes redirectAttributes
    ) {
        try {
            payrollService.addAddition(id, employeeId, additionType, amount, description);
            redirectAttributes.addFlashAttribute(ATTR_SUCCESS_MESSAGE, additionType.getDisplayName() + " berhasil ditambahkan");
        } catch (IllegalArgumentException | IllegalStateException e) {
            redirectAttributes.addFlashAttribute(ATTR_ERROR_MESSAGE, e.getMessage());
        }
        return REDIRECT_PAYROLL + "/" + id;
    }

    @PostMapping("/{id}/additions/{additionId}/delete")
    @PreAuthorize("hasAuthority('" + Permission.PAYROLL_CREATE + "')")
    public String removeAddition(
            @PathVariable UUID id,
            @PathVariable UUID additionId,
            RedirectAttributes redirectAttributes
    ) {
        try {
            payrollService.removeAddition(id, additionId);
            redirectAttributes.addFlashAttribute(ATTR_SUCCESS_MESSAGE, "Baris bonus/THR berhasil dihapus");
        } catch (IllegalArgumentException | IllegalStateException e) {
            redirectAttributes.addFlashAttribute(ATTR_ERROR_MESSAGE, e.getMessage());
        }
        return REDIRECT_PAYROLL + "/" + id;
    }

    @GetMapping("/reconciliation")
    public String reconciliation(@RequestParam(required = false) Integer year, Model model) {
        int selectedYear = year != null ? year : java.time.Year.now(ZoneId.systemDefault()).getValue();
        model.addAttribute("reconciliation", payrollReconciliationService.reconcileYear(selectedYear));
        model.addAttribute("selectedYear", selectedYear);
        model.addAttribute(ATTR_CURRENT_PAGE, PAGE_PAYROLL);
        return "payroll/reconciliation";
    }

    @PostMapping("/{id}/approve")
    @PreAuthorize("hasAuthority('" + Permission.PAYROLL_APPROVE + "')")
    public String approve(
            @PathVariable UUID id,
            RedirectAttributes redirectAttributes
    ) {
        try {
            PayrollRun payrollRun = payrollService.approvePayroll(id);
            redirectAttributes.addFlashAttribute(ATTR_SUCCESS_MESSAGE,
                MSG_PAYROLL_PERIODE + payrollRun.getPayrollPeriod() + " berhasil di-approve");
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute(ATTR_ERROR_MESSAGE, e.getMessage());
        }

        return REDIRECT_PAYROLL + "/" + id;
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAuthority('" + Permission.PAYROLL_CANCEL + "')")
    public String cancel(
            @PathVariable UUID id,
            @RequestParam(required = false) String reason,
            RedirectAttributes redirectAttributes
    ) {
        try {
            PayrollRun payrollRun = payrollService.cancelPayroll(id, reason);
            redirectAttributes.addFlashAttribute(ATTR_SUCCESS_MESSAGE,
                MSG_PAYROLL_PERIODE + payrollRun.getPayrollPeriod() + " berhasil dibatalkan");
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute(ATTR_ERROR_MESSAGE, e.getMessage());
        }

        return REDIRECT_PAYROLL + "/" + id;
    }

    @PostMapping("/{id}/post")
    @PreAuthorize("hasAuthority('" + Permission.PAYROLL_POST + "')")
    public String post(
            @PathVariable UUID id,
            @RequestParam(required = false) Boolean confirmSalaryBookedOutside,
            RedirectAttributes redirectAttributes
    ) {
        try {
            var outside = payrollReconciliationService.salaryBookedOutsideRun(id);
            if (!outside.isEmpty() && !Boolean.TRUE.equals(confirmSalaryBookedOutside)) {
                redirectAttributes.addFlashAttribute(ATTR_ERROR_MESSAGE, "Beban gaji periode ini sudah dibukukan di luar payroll: "
                        + payrollReconciliationService.describeJournals(outside) + ". Centang \"Tetap posting\" untuk melanjutkan.");
                return REDIRECT_PAYROLL + "/" + id;
            }
            PayrollRun payrollRun = payrollService.postPayroll(id);
            redirectAttributes.addFlashAttribute(ATTR_SUCCESS_MESSAGE,
                MSG_PAYROLL_PERIODE + payrollRun.getPayrollPeriod() + " berhasil di-posting ke jurnal");
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute(ATTR_ERROR_MESSAGE, e.getMessage());
        }

        return REDIRECT_PAYROLL + "/" + id;
    }

    @PostMapping("/{id}/recalculate")
    @PreAuthorize("hasAuthority('" + Permission.PAYROLL_CREATE + "')")
    public String recalculate(
            @PathVariable UUID id,
            @RequestParam int jkkRiskClass,
            RedirectAttributes redirectAttributes
    ) {
        try {
            payrollService.calculatePayroll(id, jkkRiskClass);
            redirectAttributes.addFlashAttribute(ATTR_SUCCESS_MESSAGE,
                "Payroll berhasil dikalkulasi ulang");
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute(ATTR_ERROR_MESSAGE, e.getMessage());
        }

        return REDIRECT_PAYROLL + "/" + id;
    }

    @PostMapping("/{id}/delete")
    @PreAuthorize("hasAuthority('" + Permission.PAYROLL_CREATE + "')")
    public String delete(
            @PathVariable UUID id,
            RedirectAttributes redirectAttributes
    ) {
        try {
            payrollService.delete(id);
            redirectAttributes.addFlashAttribute(ATTR_SUCCESS_MESSAGE, "Payroll berhasil dihapus");
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute(ATTR_ERROR_MESSAGE, e.getMessage());
        }

        return REDIRECT_PAYROLL;
    }

    // ==================== REPORT ENDPOINTS ====================

    @GetMapping("/{id}/export/summary/pdf")
    public ResponseEntity<byte[]> exportSummaryPdf(@PathVariable UUID id) {
        PayrollRun payrollRun = payrollService.findById(id)
            .orElseThrow(() -> new IllegalArgumentException(PAYROLL_NOT_FOUND));
        List<PayrollDetail> details = payrollService.getPayrollDetails(id);

        byte[] pdf = payrollReportService.exportPayrollSummaryToPdf(payrollRun, details);
        String filename = "rekap-gaji-" + payrollRun.getPayrollPeriod() + ".pdf";

        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, ATTACHMENT_FILENAME + filename + "\"")
            .contentType(MediaType.APPLICATION_PDF)
            .body(pdf);
    }

    @GetMapping("/{id}/export/summary/excel")
    public ResponseEntity<byte[]> exportSummaryExcel(@PathVariable UUID id) {
        PayrollRun payrollRun = payrollService.findById(id)
            .orElseThrow(() -> new IllegalArgumentException(PAYROLL_NOT_FOUND));
        List<PayrollDetail> details = payrollService.getPayrollDetails(id);

        byte[] excel = payrollReportService.exportPayrollSummaryToExcel(payrollRun, details);
        String filename = "rekap-gaji-" + payrollRun.getPayrollPeriod() + EXT_XLSX;

        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, ATTACHMENT_FILENAME + filename + "\"")
            .contentType(MediaType.parseMediaType(CONTENT_TYPE_XLSX))
            .body(excel);
    }

    @GetMapping("/{id}/export/pph21/pdf")
    public ResponseEntity<byte[]> exportPph21Pdf(@PathVariable UUID id) {
        PayrollRun payrollRun = payrollService.findById(id)
            .orElseThrow(() -> new IllegalArgumentException(PAYROLL_NOT_FOUND));
        List<PayrollDetail> details = payrollService.getPayrollDetails(id);

        byte[] pdf = payrollReportService.exportPph21ReportToPdf(payrollRun, details);
        String filename = "pph21-" + payrollRun.getPayrollPeriod() + ".pdf";

        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, ATTACHMENT_FILENAME + filename + "\"")
            .contentType(MediaType.APPLICATION_PDF)
            .body(pdf);
    }

    @GetMapping("/{id}/export/pph21/excel")
    public ResponseEntity<byte[]> exportPph21Excel(@PathVariable UUID id) {
        PayrollRun payrollRun = payrollService.findById(id)
            .orElseThrow(() -> new IllegalArgumentException(PAYROLL_NOT_FOUND));
        List<PayrollDetail> details = payrollService.getPayrollDetails(id);

        byte[] excel = payrollReportService.exportPph21ReportToExcel(payrollRun, details);
        String filename = "pph21-" + payrollRun.getPayrollPeriod() + EXT_XLSX;

        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, ATTACHMENT_FILENAME + filename + "\"")
            .contentType(MediaType.parseMediaType(CONTENT_TYPE_XLSX))
            .body(excel);
    }

    @GetMapping("/{id}/export/bpjs/pdf")
    public ResponseEntity<byte[]> exportBpjsPdf(@PathVariable UUID id) {
        PayrollRun payrollRun = payrollService.findById(id)
            .orElseThrow(() -> new IllegalArgumentException(PAYROLL_NOT_FOUND));
        List<PayrollDetail> details = payrollService.getPayrollDetails(id);

        byte[] pdf = payrollReportService.exportBpjsReportToPdf(payrollRun, details);
        String filename = "bpjs-" + payrollRun.getPayrollPeriod() + ".pdf";

        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, ATTACHMENT_FILENAME + filename + "\"")
            .contentType(MediaType.APPLICATION_PDF)
            .body(pdf);
    }

    @GetMapping("/{id}/export/bpjs/excel")
    public ResponseEntity<byte[]> exportBpjsExcel(@PathVariable UUID id) {
        PayrollRun payrollRun = payrollService.findById(id)
            .orElseThrow(() -> new IllegalArgumentException(PAYROLL_NOT_FOUND));
        List<PayrollDetail> details = payrollService.getPayrollDetails(id);

        byte[] excel = payrollReportService.exportBpjsReportToExcel(payrollRun, details);
        String filename = "bpjs-" + payrollRun.getPayrollPeriod() + EXT_XLSX;

        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, ATTACHMENT_FILENAME + filename + "\"")
            .contentType(MediaType.parseMediaType(CONTENT_TYPE_XLSX))
            .body(excel);
    }

    @GetMapping("/{id}/payslip/{employeeId}/pdf")
    public ResponseEntity<byte[]> exportPayslipPdf(@PathVariable UUID id, @PathVariable UUID employeeId) {
        PayrollRun payrollRun = payrollService.findById(id)
            .orElseThrow(() -> new IllegalArgumentException(PAYROLL_NOT_FOUND));
        List<PayrollDetail> details = payrollService.getPayrollDetails(id);

        PayrollDetail detail = details.stream()
            .filter(d -> d.getEmployee().getId().equals(employeeId))
            .findFirst()
            .orElseThrow(() -> new IllegalArgumentException("Data karyawan tidak ditemukan dalam payroll ini"));

        byte[] pdf = payrollReportService.generatePayslipPdf(payrollRun, detail);
        String filename = "slip-gaji-" + detail.getEmployeeId() + "-" + payrollRun.getPayrollPeriod() + ".pdf";

        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, ATTACHMENT_FILENAME + filename + "\"")
            .contentType(MediaType.APPLICATION_PDF)
            .body(pdf);
    }

    // ==================== BUKTI POTONG 1721-A1 ====================

    @GetMapping("/bukti-potong")
    public String buktiPotongPage(
            @RequestParam(required = false) Integer year,
            Model model
    ) {
        int selectedYear = year != null ? year : java.time.Year.now(ZoneId.systemDefault()).getValue();
        List<UUID> employeeIds = payrollService.getEmployeesWithPayrollInYear(selectedYear);

        List<PayrollService.YearlyPayrollSummary> summaries = employeeIds.stream()
            .map(empId -> {
                try {
                    return payrollService.getYearlyPayrollSummary(empId, selectedYear);
                } catch (IllegalArgumentException _) {
                    return null;
                }
            })
            .filter(s -> s != null)
            .toList();

        // Generate year options (current year and 2 previous years)
        int currentYear = java.time.Year.now(ZoneId.systemDefault()).getValue();
        List<Integer> yearOptions = java.util.List.of(currentYear, currentYear - 1, currentYear - 2);

        model.addAttribute("summaries", summaries);
        model.addAttribute("selectedYear", selectedYear);
        model.addAttribute("yearOptions", yearOptions);
        model.addAttribute(ATTR_CURRENT_PAGE, PAGE_PAYROLL);

        return "payroll/bukti-potong";
    }

    @GetMapping("/bukti-potong/{employeeId}/{year}/pdf")
    public ResponseEntity<byte[]> exportBuktiPotongPdf(
            @PathVariable UUID employeeId,
            @PathVariable int year
    ) {
        var summary = payrollService.getYearlyPayrollSummary(employeeId, year);
        byte[] pdf = payrollReportService.generateBuktiPotong1721A1(summary);
        String filename = "1721-A1-" + summary.employee().getEmployeeId() + "-" + year + ".pdf";

        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, ATTACHMENT_FILENAME + filename + "\"")
            .contentType(MediaType.APPLICATION_PDF)
            .body(pdf);
    }

    private java.util.List<RiskClassOption> getRiskClasses() {
        return java.util.List.of(
            new RiskClassOption(1, "Kelas 1 - Sangat Rendah (0.24%) - IT, Jasa"),
            new RiskClassOption(2, "Kelas 2 - Rendah (0.54%) - Retail, Perdagangan"),
            new RiskClassOption(3, "Kelas 3 - Sedang (0.89%) - Manufaktur Ringan"),
            new RiskClassOption(4, "Kelas 4 - Tinggi (1.27%) - Konstruksi"),
            new RiskClassOption(5, "Kelas 5 - Sangat Tinggi (1.74%) - Pertambangan")
        );
    }

    public record RiskClassOption(int value, String label) {}

    public static class PayrollForm {
        @NotBlank(message = "Periode wajib diisi")
        private String period;

        private int jkkRiskClass = 1;

        public String getPeriod() {
            return period;
        }

        public void setPeriod(String period) {
            this.period = period;
        }

        public int getJkkRiskClass() {
            return jkkRiskClass;
        }

        public void setJkkRiskClass(int jkkRiskClass) {
            this.jkkRiskClass = jkkRiskClass;
        }
    }
}
