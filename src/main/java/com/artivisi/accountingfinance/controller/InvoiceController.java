package com.artivisi.accountingfinance.controller;

import com.artivisi.accountingfinance.entity.Client;
import com.artivisi.accountingfinance.entity.CompanyBankAccount;
import com.artivisi.accountingfinance.entity.CompanyConfig;
import com.artivisi.accountingfinance.entity.Invoice;
import com.artivisi.accountingfinance.entity.InvoiceLine;
import com.artivisi.accountingfinance.entity.InvoicePayment;
import com.artivisi.accountingfinance.entity.Project;
import com.artivisi.accountingfinance.enums.InvoiceStatus;
import com.artivisi.accountingfinance.enums.PaymentMethod;
import com.artivisi.accountingfinance.enums.TaxObjectCode;
import com.artivisi.accountingfinance.enums.TaxType;
import com.artivisi.accountingfinance.security.CurrentUser;
import com.artivisi.accountingfinance.security.Permission;
import com.artivisi.accountingfinance.service.ClientService;
import com.artivisi.accountingfinance.service.CompanyBankAccountService;
import com.artivisi.accountingfinance.service.CompanyConfigService;
import com.artivisi.accountingfinance.service.InvoiceService;
import com.artivisi.accountingfinance.service.JournalTemplateService;
import com.artivisi.accountingfinance.service.RequiredTemplates;
import com.artivisi.accountingfinance.exception.MissingConfigurationException;
import com.artivisi.accountingfinance.entity.JournalTemplate;
import com.artivisi.accountingfinance.service.InvoiceTaxLinkService;
import com.artivisi.accountingfinance.service.SalesTaxChainService;
import com.artivisi.accountingfinance.service.ProductService;
import com.artivisi.accountingfinance.service.ProjectService;
import com.artivisi.accountingfinance.util.AmountToWordsUtil;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import org.springframework.beans.BeanUtils;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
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
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static com.artivisi.accountingfinance.controller.ViewConstants.*;

@Controller
@RequestMapping("/invoices")
@RequiredArgsConstructor
@org.springframework.security.access.prepost.PreAuthorize("hasAuthority('" + com.artivisi.accountingfinance.security.Permission.INVOICE_VIEW + "')")
public class InvoiceController {

    private static final String ATTR_SUCCESS_MESSAGE = "successMessage";
    private static final String ATTR_ERROR_MESSAGE = "errorMessage";
    private static final String ATTR_INVOICE = "invoice";
    private static final String ATTR_PROJECTS = "projects";
    private static final String ATTR_LINES = "lines";
    private static final String REDIRECT_INVOICES_PREFIX = "redirect:/invoices/";
    private static final String VIEW_FORM = "invoices/form";

    private final InvoiceService invoiceService;
    private final JournalTemplateService journalTemplateService;
    private final InvoiceTaxLinkService invoiceTaxLinkService;
    private final SalesTaxChainService salesTaxChainService;
    private final ClientService clientService;
    private final ProjectService projectService;
    private final ProductService productService;
    private final CompanyConfigService companyConfigService;
    private final CompanyBankAccountService bankAccountService;

    @Getter
    @Setter
    static class EntityRef {
        private UUID id;
    }

    @Getter
    @Setter
    static class InvoiceForm {
        private UUID id;

        @Size(max = 50, message = "Nomor invoice maksimal 50 karakter")
        private String invoiceNumber;

        private EntityRef client = new EntityRef();
        // Carries the human label across POST validation re-renders so the combobox
        // can re-display the selected client without re-fetching.
        private String clientLabel;

        private EntityRef project = new EntityRef();

        @NotNull(message = "Tanggal invoice wajib diisi")
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
        private LocalDate invoiceDate;

        @NotNull(message = "Tanggal jatuh tempo wajib diisi")
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
        private LocalDate dueDate;

        // Required only when the invoice has no line items; lines determine the amount otherwise.
        private BigDecimal amount;

        private String notes;
    }

    private Invoice toEntity(InvoiceForm form) {
        Invoice entity = new Invoice();
        BeanUtils.copyProperties(form, entity, "id", "client", "project");
        if (form.getClient() != null && form.getClient().getId() != null) {
            Client c = new Client();
            c.setId(form.getClient().getId());
            entity.setClient(c);
        }
        if (form.getProject() != null && form.getProject().getId() != null) {
            Project p = new Project();
            p.setId(form.getProject().getId());
            entity.setProject(p);
        }
        return entity;
    }

    @GetMapping
    public String list(
            @RequestParam(required = false) InvoiceStatus status,
            @RequestParam(required = false) UUID clientId,
            @RequestParam(required = false) UUID projectId,
            @PageableDefault(size = 20) Pageable pageable,
            Model model) {

        Page<Invoice> invoices = invoiceService.findByFilters(status, clientId, projectId, pageable);

        model.addAttribute("invoices", invoices);
        model.addAttribute("statuses", InvoiceStatus.values());
        // Project filter still uses <select>; clients are picker-driven now.
        model.addAttribute(ATTR_PROJECTS, projectService.findActiveProjects());
        model.addAttribute("selectedStatus", status);
        model.addAttribute("selectedClientId", clientId);
        model.addAttribute("selectedClientLabel", clientId == null ? "" : clientLabel(clientId));
        model.addAttribute("selectedProjectId", projectId);
        model.addAttribute(ATTR_CURRENT_PAGE, PAGE_INVOICES);

        // Summary counts
        model.addAttribute("draftCount", invoiceService.countByStatus(InvoiceStatus.DRAFT));
        model.addAttribute("sentCount", invoiceService.countByStatus(InvoiceStatus.SENT));
        model.addAttribute("overdueCount", invoiceService.countByStatus(InvoiceStatus.OVERDUE));
        model.addAttribute("paidCount", invoiceService.countByStatus(InvoiceStatus.PAID));

        return "invoices/list";
    }

    @GetMapping("/new")
    @PreAuthorize("hasAuthority('" + Permission.INVOICE_CREATE + "')")
    public String newForm(
            @RequestParam(required = false) UUID clientId,
            @RequestParam(required = false) UUID projectId,
            Model model) {

        Invoice invoice = new Invoice();

        // Pre-select client/project if provided
        if (clientId != null) {
            invoice.setClient(clientService.findById(clientId));
        }
        if (projectId != null) {
            invoice.setProject(projectService.findById(projectId));
        }

        model.addAttribute(ATTR_INVOICE, invoice);
        populateFormModel(model);
        return VIEW_FORM;
    }

    @PostMapping("/new")
    @PreAuthorize("hasAuthority('" + Permission.INVOICE_CREATE + "')")
    public String create(
            @Valid @ModelAttribute(ATTR_INVOICE) InvoiceForm form,
            BindingResult bindingResult,
            @RequestParam(value = "lineDescription", required = false) List<String> descriptions,
            @RequestParam(value = "lineQuantity", required = false) List<BigDecimal> quantities,
            @RequestParam(value = "lineUnitPrice", required = false) List<BigDecimal> unitPrices,
            @RequestParam(value = "lineTaxRate", required = false) List<BigDecimal> taxRates,
            @RequestParam(value = "lineProductId", required = false) List<String> productIds,
            Model model,
            RedirectAttributes redirectAttributes) {

        List<InvoiceLine> lines = buildInvoiceLines(descriptions, quantities, unitPrices, taxRates, productIds);
        validateClientAndAmount(form, lines, bindingResult);

        if (bindingResult.hasErrors()) {
            populateFormModel(model, lines);
            return VIEW_FORM;
        }

        try {
            Invoice invoice = toEntity(form);
            Invoice saved = invoiceService.create(invoice, lines);
            redirectAttributes.addFlashAttribute(ATTR_SUCCESS_MESSAGE, "Invoice berhasil dibuat");
            return REDIRECT_INVOICES_PREFIX + saved.getInvoiceNumber();
        } catch (IllegalArgumentException e) {
            bindingResult.rejectValue("invoiceNumber", "duplicate", e.getMessage());
            populateFormModel(model, lines);
            return VIEW_FORM;
        }
    }

    @GetMapping("/{invoiceNumber}")
    public String detail(@PathVariable String invoiceNumber, Model model) {
        Invoice invoice = invoiceService.findByInvoiceNumber(invoiceNumber);

        model.addAttribute(ATTR_INVOICE, invoice);
        model.addAttribute("payments", invoiceService.findPaymentsByInvoiceId(invoice.getId()));
        model.addAttribute("paymentMethods", PaymentMethod.values());
        model.addAttribute("chain", salesTaxChainService.getChain(invoice.getId()));
        model.addAttribute("pph23ObjectCodes", TaxObjectCode.getByTaxType(TaxType.PPH_23));
        model.addAttribute(ATTR_CURRENT_PAGE, PAGE_INVOICES);
        return "invoices/detail";
    }

    @GetMapping("/{invoiceNumber}/edit")
    @PreAuthorize("hasAuthority('" + Permission.INVOICE_EDIT + "')")
    public String editForm(@PathVariable String invoiceNumber, Model model) {
        Invoice invoice = invoiceService.findByInvoiceNumber(invoiceNumber);

        if (invoice.getStatus() != InvoiceStatus.DRAFT) {
            return REDIRECT_INVOICES_PREFIX + invoiceNumber;
        }

        model.addAttribute(ATTR_INVOICE, invoice);
        populateFormModel(model, invoice.getLines());
        return VIEW_FORM;
    }

    @PostMapping("/{invoiceNumber}")
    @PreAuthorize("hasAuthority('" + Permission.INVOICE_EDIT + "')")
    public String update(
            @PathVariable String invoiceNumber,
            @Valid @ModelAttribute(ATTR_INVOICE) InvoiceForm form,
            BindingResult bindingResult,
            @RequestParam(value = "lineDescription", required = false) List<String> descriptions,
            @RequestParam(value = "lineQuantity", required = false) List<BigDecimal> quantities,
            @RequestParam(value = "lineUnitPrice", required = false) List<BigDecimal> unitPrices,
            @RequestParam(value = "lineTaxRate", required = false) List<BigDecimal> taxRates,
            @RequestParam(value = "lineProductId", required = false) List<String> productIds,
            Model model,
            RedirectAttributes redirectAttributes) {

        List<InvoiceLine> lines = buildInvoiceLines(descriptions, quantities, unitPrices, taxRates, productIds);
        validateClientAndAmount(form, lines, bindingResult);

        if (bindingResult.hasErrors()) {
            Invoice existing = invoiceService.findByInvoiceNumber(invoiceNumber);
            form.setId(existing.getId());
            populateFormModel(model, lines);
            return VIEW_FORM;
        }

        try {
            Invoice existing = invoiceService.findByInvoiceNumber(invoiceNumber);
            Invoice invoice = toEntity(form);
            invoiceService.update(existing.getId(), invoice, lines);
            redirectAttributes.addFlashAttribute(ATTR_SUCCESS_MESSAGE, "Invoice berhasil diperbarui");
            return REDIRECT_INVOICES_PREFIX + form.getInvoiceNumber();
        } catch (IllegalArgumentException | IllegalStateException e) {
            if (e.getMessage().contains("already exists")) {
                bindingResult.rejectValue("invoiceNumber", "duplicate", e.getMessage());
            } else {
                bindingResult.reject("error", e.getMessage());
            }
            Invoice existing = invoiceService.findByInvoiceNumber(invoiceNumber);
            form.setId(existing.getId());
            populateFormModel(model, lines);
            return VIEW_FORM;
        }
    }

    @PostMapping("/{invoiceNumber}/send")
    @PreAuthorize("hasAuthority('" + Permission.INVOICE_SEND + "')")
    public String send(@PathVariable String invoiceNumber, RedirectAttributes redirectAttributes) {
        try {
            Invoice invoice = invoiceService.findByInvoiceNumber(invoiceNumber);
            invoiceService.send(invoice.getId());
            redirectAttributes.addFlashAttribute(ATTR_SUCCESS_MESSAGE, "Invoice berhasil dikirim");
        } catch (IllegalStateException e) {
            redirectAttributes.addFlashAttribute(ATTR_ERROR_MESSAGE, e.getMessage());
        }
        return REDIRECT_INVOICES_PREFIX + invoiceNumber;
    }

    @GetMapping("/{invoiceNumber}/pay")
    @PreAuthorize("hasAuthority('" + Permission.INVOICE_MARK_PAID + "')")
    public String payForm(@PathVariable String invoiceNumber, RedirectAttributes redirectAttributes) {
        Invoice invoice = invoiceService.findByInvoiceNumber(invoiceNumber);

        if (invoice.getStatus() != InvoiceStatus.SENT && invoice.getStatus() != InvoiceStatus.OVERDUE
                && invoice.getStatus() != InvoiceStatus.PARTIAL) {
            redirectAttributes.addFlashAttribute(ATTR_ERROR_MESSAGE, "Hanya invoice terkirim, jatuh tempo, atau sebagian yang dapat dibayar");
            return REDIRECT_INVOICES_PREFIX + invoiceNumber;
        }

        // Redirect to transaction form with invoice id and receipt template
        JournalTemplate receiptTemplate;
        try {
            receiptTemplate = journalTemplateService.requireByName(RequiredTemplates.INVOICE_RECEIPT);
        } catch (MissingConfigurationException e) {
            redirectAttributes.addFlashAttribute(ATTR_ERROR_MESSAGE, e.getMessage());
            return REDIRECT_INVOICES_PREFIX + invoiceNumber;
        }
        return "redirect:/transactions/new?invoiceId=" + invoice.getId() + "&templateId=" + receiptTemplate.getId();
    }

    @PostMapping("/{invoiceNumber}/mark-paid")
    @PreAuthorize("hasAuthority('" + Permission.INVOICE_MARK_PAID + "')")
    public String markPaid(@PathVariable String invoiceNumber, RedirectAttributes redirectAttributes) {
        try {
            Invoice invoice = invoiceService.findByInvoiceNumber(invoiceNumber);
            invoiceService.markAsPaid(invoice.getId());
            redirectAttributes.addFlashAttribute(ATTR_SUCCESS_MESSAGE, "Invoice ditandai sudah dibayar");
        } catch (IllegalStateException e) {
            redirectAttributes.addFlashAttribute(ATTR_ERROR_MESSAGE, e.getMessage());
        }
        return REDIRECT_INVOICES_PREFIX + invoiceNumber;
    }

    @PostMapping("/{invoiceNumber}/payments")
    @PreAuthorize("hasAuthority('" + Permission.INVOICE_MARK_PAID + "')")
    public String recordPayment(
            @PathVariable String invoiceNumber,
            @RequestParam LocalDate paymentDate,
            @RequestParam BigDecimal amount,
            @RequestParam PaymentMethod paymentMethod,
            @RequestParam(required = false) BigDecimal pph23Withheld,
            @RequestParam(required = false) String referenceNumber,
            @RequestParam(required = false) String paymentNotes,
            RedirectAttributes redirectAttributes) {
        try {
            Invoice invoice = invoiceService.findByInvoiceNumber(invoiceNumber);
            InvoicePayment payment = new InvoicePayment();
            payment.setPaymentDate(paymentDate);
            payment.setAmount(amount);
            if (pph23Withheld != null) {
                payment.setPph23Withheld(pph23Withheld);
            }
            payment.setPaymentMethod(paymentMethod);
            payment.setReferenceNumber(referenceNumber);
            payment.setNotes(paymentNotes);

            invoiceService.recordPayment(invoice.getId(), payment);
            redirectAttributes.addFlashAttribute(ATTR_SUCCESS_MESSAGE, "Pembayaran berhasil dicatat");
        } catch (IllegalStateException | IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute(ATTR_ERROR_MESSAGE, e.getMessage());
        }
        return REDIRECT_INVOICES_PREFIX + invoiceNumber;
    }

    @PostMapping("/{invoiceNumber}/faktur")
    @PreAuthorize("hasAuthority('" + Permission.INVOICE_EDIT + "') and hasAuthority('" + Permission.TAX_EXPORT + "')")
    public String recordFaktur(
            @PathVariable String invoiceNumber,
            @RequestParam(required = false) String fakturNumber,
            @RequestParam(required = false) LocalDate fakturDate,
            @RequestParam(required = false) String transactionCode,
            @RequestParam(required = false) BigDecimal dpp,
            @RequestParam(required = false) BigDecimal ppn,
            RedirectAttributes redirectAttributes) {
        try {
            invoiceTaxLinkService.recordFaktur(InvoiceTaxLinkService.RecordFaktur.builder()
                    .invoiceId(invoiceService.findByInvoiceNumber(invoiceNumber).getId())
                    .fakturNumber(fakturNumber)
                    .fakturDate(fakturDate)
                    .transactionCode(transactionCode)
                    .dpp(dpp)
                    .ppn(ppn)
                    .build());
            redirectAttributes.addFlashAttribute(ATTR_SUCCESS_MESSAGE, "Faktur tersimpan");
        } catch (IllegalStateException | IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute(ATTR_ERROR_MESSAGE, e.getMessage());
        }
        return REDIRECT_INVOICES_PREFIX + invoiceNumber;
    }

    @PostMapping("/{invoiceNumber}/bupot")
    @PreAuthorize("hasAuthority('" + Permission.INVOICE_EDIT + "') and hasAuthority('" + Permission.TAX_EXPORT
            + "') and hasAuthority('" + Permission.TRANSACTION_CREATE + "')")
    public String recordBupot(
            @PathVariable String invoiceNumber,
            @RequestParam(required = false) UUID paymentId,
            @RequestParam(required = false) String bupotNumber,
            @RequestParam(required = false) LocalDate bupotDate,
            @RequestParam(required = false) String taxObjectCode,
            @RequestParam(required = false) BigDecimal grossAmount,
            @RequestParam(required = false) BigDecimal taxRate,
            @RequestParam(required = false) BigDecimal taxAmount,
            RedirectAttributes redirectAttributes) {
        try {
            invoiceTaxLinkService.recordBupot(InvoiceTaxLinkService.RecordBupot.builder()
                    .invoiceId(invoiceService.findByInvoiceNumber(invoiceNumber).getId())
                    .paymentId(paymentId)
                    .bupotNumber(bupotNumber)
                    .bupotDate(bupotDate)
                    .taxObjectCode(taxObjectCode)
                    .grossAmount(grossAmount)
                    .taxRate(taxRate)
                    .taxAmount(taxAmount)
                    .createdBy(CurrentUser.name())
                    .build());
            redirectAttributes.addFlashAttribute(ATTR_SUCCESS_MESSAGE, "Bukti potong tersimpan sebagai draf transaksi. Posting transaksinya agar masuk jurnal.");
        } catch (IllegalStateException | IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute(ATTR_ERROR_MESSAGE, e.getMessage());
        }
        return REDIRECT_INVOICES_PREFIX + invoiceNumber;
    }

    @PostMapping("/{invoiceNumber}/cancel")
    @PreAuthorize("hasAuthority('" + Permission.INVOICE_EDIT + "')")
    public String cancel(@PathVariable String invoiceNumber, RedirectAttributes redirectAttributes) {
        try {
            Invoice invoice = invoiceService.findByInvoiceNumber(invoiceNumber);
            invoiceService.cancel(invoice.getId());
            redirectAttributes.addFlashAttribute(ATTR_SUCCESS_MESSAGE, "Invoice dibatalkan");
        } catch (IllegalStateException e) {
            redirectAttributes.addFlashAttribute(ATTR_ERROR_MESSAGE, e.getMessage());
        }
        return REDIRECT_INVOICES_PREFIX + invoiceNumber;
    }

    @PostMapping("/{invoiceNumber}/delete")
    @PreAuthorize("hasAuthority('" + Permission.INVOICE_EDIT + "')")
    public String delete(@PathVariable String invoiceNumber, RedirectAttributes redirectAttributes) {
        try {
            Invoice invoice = invoiceService.findByInvoiceNumber(invoiceNumber);
            invoiceService.delete(invoice.getId());
            redirectAttributes.addFlashAttribute(ATTR_SUCCESS_MESSAGE, "Invoice berhasil dihapus");
            return "redirect:/invoices";
        } catch (IllegalStateException e) {
            redirectAttributes.addFlashAttribute(ATTR_ERROR_MESSAGE, e.getMessage());
            return REDIRECT_INVOICES_PREFIX + invoiceNumber;
        }
    }

    @GetMapping("/{invoiceNumber}/print")
    public String print(@PathVariable String invoiceNumber, Model model) {
        Invoice invoice = invoiceService.findByInvoiceNumber(invoiceNumber);
        CompanyConfig company = companyConfigService.getConfig();
        CompanyBankAccount bankAccount = bankAccountService.findDefaultAccount().orElse(null);

        model.addAttribute(ATTR_INVOICE, invoice);
        model.addAttribute("company", company);
        model.addAttribute("bankAccount", bankAccount);
        model.addAttribute("amountInWords", AmountToWordsUtil.toWords(invoice.getTotalAmount()));

        return "invoices/print";
    }

    /**
     * Resolve a client id to its "code - name" label for the picker's
     * data-initial-label when a filter is pre-applied (re-rendered after submit).
     * Returns the raw id if the lookup fails so the UI never silently shows
     * nothing for a real filter.
     */
    private String clientLabel(UUID clientId) {
        try {
            Client c = clientService.findById(clientId);
            return c.getCode() + " - " + c.getName();
        } catch (jakarta.persistence.EntityNotFoundException _) {
            return clientId.toString();
        }
    }

    private static void validateClientAndAmount(InvoiceForm form, List<InvoiceLine> lines, BindingResult bindingResult) {
        if (form.getClient() == null || form.getClient().getId() == null) {
            bindingResult.rejectValue("client", "required", "Klien wajib diisi");
        }
        if (lines.isEmpty() && form.getAmount() == null) {
            bindingResult.rejectValue("amount", "required", "Jumlah wajib diisi");
        } else if (lines.isEmpty() && form.getAmount().signum() < 0) {
            bindingResult.rejectValue("amount", "negative", "Jumlah tidak boleh negatif");
        }
    }

    private void populateFormModel(Model model) {
        populateFormModel(model, List.of());
    }

    private void populateFormModel(Model model, List<InvoiceLine> lines) {
        // Client and product pickers fetch options on-demand through their search
        // endpoints, so the form no longer preloads the full lists (dropdowns stay small).
        model.addAttribute(ATTR_PROJECTS, projectService.findActiveProjects());
        model.addAttribute(ATTR_CURRENT_PAGE, PAGE_INVOICES);
        model.addAttribute(ATTR_LINES, lines);
    }

    private List<InvoiceLine> buildInvoiceLines(
            List<String> descriptions,
            List<BigDecimal> quantities,
            List<BigDecimal> unitPrices,
            List<BigDecimal> taxRates,
            List<String> productIds) {

        List<InvoiceLine> lines = new ArrayList<>();
        if (descriptions == null || descriptions.isEmpty()) {
            return lines;
        }

        for (int i = 0; i < descriptions.size(); i++) {
            String desc = descriptions.get(i);
            if (desc == null || desc.isBlank()) {
                continue;
            }
            lines.add(buildInvoiceLine(desc,
                    listValue(quantities, i), listValue(unitPrices, i),
                    listValue(taxRates, i), listValue(productIds, i)));
        }

        return lines;
    }

    private InvoiceLine buildInvoiceLine(String description, BigDecimal quantity,
                                         BigDecimal unitPrice, BigDecimal taxRate, String productId) {
        InvoiceLine line = new InvoiceLine();
        line.setDescription(description);
        line.setQuantity(quantity != null ? quantity : BigDecimal.ONE);
        line.setUnitPrice(unitPrice != null ? unitPrice : BigDecimal.ZERO);
        line.setTaxRate(taxRate);
        if (productId != null && !productId.isBlank()) {
            line.setProduct(productService.findById(UUID.fromString(productId)).orElse(null));
        }
        line.calculateAmounts();
        return line;
    }

    private static <T> T listValue(List<T> list, int index) {
        return list != null && index < list.size() ? list.get(index) : null;
    }
}
