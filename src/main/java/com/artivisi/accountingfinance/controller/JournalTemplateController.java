package com.artivisi.accountingfinance.controller;

import com.artivisi.accountingfinance.dto.ExecuteTemplateDto;
import com.artivisi.accountingfinance.dto.FormulaPreviewRequest;
import com.artivisi.accountingfinance.dto.FormulaPreviewResponse;
import com.artivisi.accountingfinance.dto.JournalTemplateDto;
import com.artivisi.accountingfinance.dto.JournalTemplateLineDto;
import com.artivisi.accountingfinance.entity.ChartOfAccount;
import com.artivisi.accountingfinance.entity.JournalTemplate;
import com.artivisi.accountingfinance.entity.JournalTemplateLine;
import com.artivisi.accountingfinance.enums.CashFlowCategory;
import com.artivisi.accountingfinance.enums.TemplateCategory;
import com.artivisi.accountingfinance.enums.TemplateType;
import com.artivisi.accountingfinance.security.Permission;
import com.artivisi.accountingfinance.service.ChartOfAccountService;
import com.artivisi.accountingfinance.service.FormulaEvaluator;
import com.artivisi.accountingfinance.service.JournalTemplateService;
import com.artivisi.accountingfinance.service.TemplateExecutionEngine;
import com.artivisi.accountingfinance.service.UserTemplatePreferenceService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static com.artivisi.accountingfinance.controller.ViewConstants.*;

@io.swagger.v3.oas.annotations.Hidden
@Controller
@RequestMapping("/templates")
@RequiredArgsConstructor
@PreAuthorize(JournalTemplateController.HAS_AUTHORITY + Permission.TEMPLATE_VIEW + "')")
public class JournalTemplateController {

    static final String HAS_AUTHORITY = "hasAuthority('";

    private static final String HAS_CREATE = HAS_AUTHORITY + Permission.TEMPLATE_CREATE + "')";
    private static final String HAS_EDIT = HAS_AUTHORITY + Permission.TEMPLATE_EDIT + "')";
    private static final String HAS_DELETE = HAS_AUTHORITY + Permission.TEMPLATE_DELETE + "')";

    private static final String ATTR_TEMPLATE = "template";
    private static final String ATTR_CATEGORIES = "categories";
    private static final String ATTR_CASH_FLOW_CATEGORIES = "cashFlowCategories";
    private static final String ATTR_TEMPLATE_TYPES = "templateTypes";
    private static final String ATTR_ACCOUNTS = "accounts";
    private static final String ATTR_IS_EDIT = "isEdit";
    private static final String ATTR_IS_DUPLICATE = "isDuplicate";
    private static final String ATTR_TEMPLATE_TAGS = "templateTags";
    private static final String ATTR_ALL_TAGS = "allTags";
    private static final String ATTR_TEMPLATE_ID = "templateId";
    private static final String ATTR_SUCCESS_MESSAGE = "successMessage";
    private static final String ATTR_ERROR_MESSAGE = "errorMessage";
    private static final String REDIRECT_TEMPLATES = "redirect:/templates";
    private static final String VIEW_FORM = "templates/form";

    private final JournalTemplateService journalTemplateService;
    private final ChartOfAccountService chartOfAccountService;
    private final TemplateExecutionEngine templateExecutionEngine;
    private final FormulaEvaluator formulaEvaluator;
    private final UserTemplatePreferenceService userTemplatePreferenceService;

    @GetMapping
    public String list(
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) Boolean favorites,
            @RequestParam(required = false) String tag,
            @RequestHeader(value = "HX-Request", required = false) String hxRequest,
            Authentication authentication,
            Model model) {
        addBaseListAttributes(model, category, search, favorites, tag);

        String username = authentication != null ? authentication.getName() : null;
        List<JournalTemplate> templates = findTemplates(category, search, favorites, tag, username);
        model.addAttribute(ATTR_TEMPLATES, templates);

        addUserPreferenceAttributes(model, username);

        return "true".equals(hxRequest) ? "fragments/template-grid :: grid" : "templates/list";
    }

    private void addBaseListAttributes(Model model, String category, String search, Boolean favorites, String tag) {
        model.addAttribute(ATTR_CURRENT_PAGE, PAGE_TEMPLATES);
        model.addAttribute("selectedCategory", category);
        model.addAttribute("searchQuery", search);
        model.addAttribute("showFavorites", favorites);
        model.addAttribute("selectedTag", tag);
        model.addAttribute(ATTR_CATEGORIES, TemplateCategory.values());
        model.addAttribute(ATTR_ALL_TAGS, journalTemplateService.getDistinctTags());
    }

    private List<JournalTemplate> findTemplates(String category, String search, Boolean favorites, String tag, String username) {
        if (Boolean.TRUE.equals(favorites) && username != null) {
            return userTemplatePreferenceService.getFavorites(username);
        }
        if (tag != null && !tag.isBlank()) {
            return journalTemplateService.findByTag(tag);
        }
        if (search != null && !search.isBlank()) {
            return journalTemplateService.search(search, Pageable.unpaged()).getContent();
        }
        if (category != null && !category.isBlank()) {
            return journalTemplateService.findByCategory(TemplateCategory.valueOf(category.toUpperCase()));
        }
        return journalTemplateService.findAll();
    }

    private void addUserPreferenceAttributes(Model model, String username) {
        Set<UUID> userFavoriteIds = username != null
                ? userTemplatePreferenceService.getFavoriteTemplateIds(username)
                : Set.of();
        model.addAttribute("userFavoriteIds", userFavoriteIds);

        List<JournalTemplate> recentlyUsed = username != null
                ? userTemplatePreferenceService.getRecentlyUsed(username, 5)
                : List.of();
        model.addAttribute("recentlyUsed", recentlyUsed);
    }

    @GetMapping("/{id}")
    public String detail(@PathVariable UUID id, Authentication authentication, Model model) {
        model.addAttribute(ATTR_CURRENT_PAGE, PAGE_TEMPLATES);
        JournalTemplate template = journalTemplateService.findByIdWithLines(id);
        model.addAttribute(ATTR_TEMPLATE, template);
        model.addAttribute(ATTR_TEMPLATE_TAGS, journalTemplateService.getTagsForTemplate(id));
        model.addAttribute(ATTR_ALL_TAGS, journalTemplateService.getDistinctTags());

        // Check if user has this template as favorite
        if (authentication != null) {
            boolean isFavorite = userTemplatePreferenceService.isFavorite(authentication.getName(), id);
            model.addAttribute("userFavorite", isFavorite);
        } else {
            model.addAttribute("userFavorite", false);
        }

        return "templates/detail";
    }

    @GetMapping("/new")
    @PreAuthorize(HAS_CREATE)
    public String create(Model model) {
        addFormAttributes(model, null);
        model.addAttribute(ATTR_IS_DUPLICATE, false);
        return VIEW_FORM;
    }

    @GetMapping("/{id}/edit")
    @PreAuthorize(HAS_EDIT)
    public String edit(@PathVariable UUID id, Model model) {
        addFormAttributes(model, id);
        model.addAttribute(ATTR_IS_DUPLICATE, false);
        model.addAttribute(ATTR_TEMPLATE, journalTemplateService.findByIdWithLines(id));
        return VIEW_FORM;
    }

    @GetMapping("/{id}/duplicate")
    @PreAuthorize(HAS_CREATE)
    public String duplicate(@PathVariable UUID id, Model model) {
        addFormAttributes(model, null);
        model.addAttribute(ATTR_IS_DUPLICATE, true);
        model.addAttribute("sourceTemplate", journalTemplateService.findByIdWithLines(id));
        return VIEW_FORM;
    }

    private void addFormAttributes(Model model, UUID editId) {
        model.addAttribute(ATTR_CURRENT_PAGE, PAGE_TEMPLATES);
        model.addAttribute(ATTR_IS_EDIT, editId != null);
        model.addAttribute(ATTR_TEMPLATE_ID, editId);
        model.addAttribute(ATTR_CATEGORIES, TemplateCategory.values());
        model.addAttribute(ATTR_CASH_FLOW_CATEGORIES, CashFlowCategory.values());
        model.addAttribute(ATTR_TEMPLATE_TYPES, TemplateType.values());
        model.addAttribute(ATTR_ACCOUNTS, chartOfAccountService.findTransactableAccounts());
    }

    private String rejectedForm(Model model, UUID editId, JournalTemplateDto dto, String error) {
        addFormAttributes(model, editId);
        model.addAttribute(ATTR_IS_DUPLICATE, false);
        model.addAttribute(ATTR_TEMPLATE, mapDtoToEntity(dto));
        model.addAttribute(ATTR_ERROR_MESSAGE, error);
        return VIEW_FORM;
    }

    private static String bindingErrors(BindingResult bindingResult) {
        return bindingResult.getAllErrors().stream()
                .map(e -> e instanceof FieldError fe ? fe.getField() + ": " + fe.getDefaultMessage() : e.getDefaultMessage())
                .collect(java.util.stream.Collectors.joining(", "));
    }

    /**
     * Redirect to consolidated transaction form.
     * The template execute functionality has been merged into the transaction form.
     */
    @GetMapping("/{id}/execute")
    public String executePage(@PathVariable UUID id) {
        return "redirect:/transactions/new?templateId=" + id;
    }

    // Form POST Endpoints

    @PostMapping
    @PreAuthorize(HAS_CREATE)
    public String create(@Valid JournalTemplateDto dto, BindingResult bindingResult, Model model,
                         RedirectAttributes redirectAttributes) {
        if (bindingResult.hasErrors()) {
            return rejectedForm(model, null, dto, bindingErrors(bindingResult));
        }
        JournalTemplate saved;
        try {
            saved = journalTemplateService.create(mapDtoToEntity(dto));
        } catch (IllegalArgumentException e) {
            return rejectedForm(model, null, dto, e.getMessage());
        }
        redirectAttributes.addFlashAttribute(ATTR_SUCCESS_MESSAGE, "Template berhasil dibuat");
        return REDIRECT_TEMPLATES + "/" + saved.getId();
    }

    @PostMapping("/{id}")
    @PreAuthorize(HAS_EDIT)
    public String update(@PathVariable UUID id, @Valid JournalTemplateDto dto, BindingResult bindingResult,
                         Model model, RedirectAttributes redirectAttributes) {
        if (bindingResult.hasErrors()) {
            return rejectedForm(model, id, dto, bindingErrors(bindingResult));
        }
        JournalTemplate updated;
        try {
            updated = journalTemplateService.update(id, mapDtoToEntity(dto));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return rejectedForm(model, id, dto, e.getMessage());
        }
        redirectAttributes.addFlashAttribute(ATTR_SUCCESS_MESSAGE, "Template berhasil diperbarui (versi " + updated.getVersion() + ")");
        return REDIRECT_TEMPLATES + "/" + updated.getId();
    }

    @PostMapping("/{id}/delete")
    @PreAuthorize(HAS_DELETE)
    public String delete(@PathVariable UUID id, RedirectAttributes redirectAttributes) {
        try {
            journalTemplateService.delete(id);
        } catch (IllegalStateException e) {
            redirectAttributes.addFlashAttribute(ATTR_ERROR_MESSAGE, e.getMessage());
            return REDIRECT_TEMPLATES + "/" + id;
        } catch (DataIntegrityViolationException _) {
            redirectAttributes.addFlashAttribute(ATTR_ERROR_MESSAGE,
                    "Template tidak dapat dihapus karena sudah digunakan oleh data lain");
            return REDIRECT_TEMPLATES + "/" + id;
        }
        redirectAttributes.addFlashAttribute(ATTR_SUCCESS_MESSAGE, "Template berhasil dihapus");
        return REDIRECT_TEMPLATES;
    }

    // REST API Endpoints

    @GetMapping("/api")
    @ResponseBody
    public ResponseEntity<List<JournalTemplate>> apiList(
            @RequestParam(required = false) TemplateCategory category) {
        return ResponseEntity.ok(journalTemplateService.findByCategory(category));
    }

    @GetMapping("/api/recent")
    @ResponseBody
    public ResponseEntity<List<JournalTemplate>> apiRecent() {
        return ResponseEntity.ok(journalTemplateService.findRecentlyUsed());
    }

    @GetMapping("/api/search")
    @ResponseBody
    public ResponseEntity<Page<JournalTemplate>> apiSearch(
            @RequestParam String q,
            Pageable pageable) {
        return ResponseEntity.ok(journalTemplateService.search(q, pageable));
    }

    @GetMapping("/api/{id}")
    @ResponseBody
    public ResponseEntity<JournalTemplate> apiGet(@PathVariable UUID id) {
        return ResponseEntity.ok(journalTemplateService.findByIdWithLines(id));
    }

    @PostMapping("/api")
    @PreAuthorize(HAS_CREATE)
    @ResponseBody
    public ResponseEntity<JournalTemplate> apiCreate(@Valid @RequestBody JournalTemplateDto dto) {
        JournalTemplate template = mapDtoToEntity(dto);
        return ResponseEntity.ok(journalTemplateService.create(template));
    }

    @PutMapping("/api/{id}")
    @PreAuthorize(HAS_EDIT)
    @ResponseBody
    public ResponseEntity<JournalTemplate> apiUpdate(@PathVariable UUID id, @Valid @RequestBody JournalTemplateDto dto) {
        JournalTemplate template = mapDtoToEntity(dto);
        return ResponseEntity.ok(journalTemplateService.update(id, template));
    }

    @PostMapping("/api/{id}/duplicate")
    @PreAuthorize(HAS_CREATE)
    @ResponseBody
    public ResponseEntity<JournalTemplate> apiDuplicate(@PathVariable UUID id, @RequestParam String newName) {
        return ResponseEntity.ok(journalTemplateService.duplicate(id, newName));
    }

    @PostMapping("/api/{id}/activate")
    @PreAuthorize(HAS_EDIT)
    @ResponseBody
    public ResponseEntity<Void> apiActivate(@PathVariable UUID id) {
        journalTemplateService.activate(id);
        return ResponseEntity.ok().build();
    }

    @PostMapping("/api/{id}/deactivate")
    @PreAuthorize(HAS_EDIT)
    @ResponseBody
    public ResponseEntity<Void> apiDeactivate(@PathVariable UUID id) {
        journalTemplateService.deactivate(id);
        return ResponseEntity.ok().build();
    }

    @DeleteMapping("/api/{id}")
    @PreAuthorize(HAS_DELETE)
    @ResponseBody
    public ResponseEntity<Void> apiDelete(@PathVariable UUID id) {
        journalTemplateService.delete(id);
        return ResponseEntity.ok().build();
    }

    @PostMapping("/api/formula/preview")
    @ResponseBody
    public ResponseEntity<FormulaPreviewResponse> apiFormulaPreview(@RequestBody FormulaPreviewRequest request) {
        java.util.List<String> errors = formulaEvaluator.validate(request.formula());
        if (!errors.isEmpty()) {
            return ResponseEntity.ok(FormulaPreviewResponse.error(errors));
        }

        java.math.BigDecimal result = formulaEvaluator.preview(request.formula(), request.amount());
        if (result == null) {
            return ResponseEntity.ok(FormulaPreviewResponse.error(java.util.List.of("Formula evaluation failed")));
        }

        String formatted = formatCurrency(result);
        return ResponseEntity.ok(FormulaPreviewResponse.success(result, formatted));
    }

    private String formatCurrency(java.math.BigDecimal amount) {
        java.text.NumberFormat formatter = java.text.NumberFormat.getInstance(java.util.Locale.of("id", "ID"));
        return formatter.format(amount.longValue());
    }

    public record DraftPreviewRequest(
            @Valid JournalTemplateDto template,
            @Valid ExecuteTemplateDto execution) {
    }

    @PostMapping("/api/preview")
    @ResponseBody
    public ResponseEntity<TemplateExecutionEngine.PreviewResult> apiPreviewDraft(
            @Valid @RequestBody DraftPreviewRequest request) {
        ExecuteTemplateDto dto = request.execution();
        TemplateExecutionEngine.ExecutionContext context = new TemplateExecutionEngine.ExecutionContext(
                dto.transactionDate(),
                dto.amount() != null ? dto.amount() : java.math.BigDecimal.ZERO,
                dto.description(),
                null,
                dto.safeVariables(),
                dto.safeAccountMappings()
        );
        return ResponseEntity.ok(templateExecutionEngine.preview(mapDtoToEntity(request.template()), context));
    }

    @PostMapping("/api/{id}/preview")
    @ResponseBody
    public ResponseEntity<TemplateExecutionEngine.PreviewResult> apiPreview(
            @PathVariable UUID id,
            @Valid @RequestBody ExecuteTemplateDto dto) {
        JournalTemplate template = journalTemplateService.findByIdWithLines(id);
        TemplateExecutionEngine.ExecutionContext context = new TemplateExecutionEngine.ExecutionContext(
                dto.transactionDate(),
                dto.amount() != null ? dto.amount() : java.math.BigDecimal.ZERO,
                dto.description(),
                null,
                dto.safeVariables(),
                dto.safeAccountMappings()
        );
        return ResponseEntity.ok(templateExecutionEngine.preview(template, context));
    }

    @PostMapping("/api/{id}/execute")
    @PreAuthorize(HAS_AUTHORITY + Permission.TRANSACTION_CREATE + "')")
    @ResponseBody
    public ResponseEntity<TemplateExecutionEngine.ExecutionResult> apiExecute(
            @PathVariable UUID id,
            @Valid @RequestBody ExecuteTemplateDto dto,
            Authentication authentication) {
        JournalTemplate template = journalTemplateService.findByIdWithLines(id);
        TemplateExecutionEngine.ExecutionContext context = new TemplateExecutionEngine.ExecutionContext(
                dto.transactionDate(),
                dto.amount() != null ? dto.amount() : java.math.BigDecimal.ZERO,
                dto.description(),
                null,
                dto.safeVariables(),
                dto.safeAccountMappings()
        );

        // Record user usage
        if (authentication != null) {
            userTemplatePreferenceService.recordUsage(authentication.getName(), id);
        }

        return ResponseEntity.ok(templateExecutionEngine.execute(template, context));
    }

    // HTMX Endpoints for Tags and Favorites (return HTML fragments)

    @PostMapping("/{id}/toggle-favorite")
    public String toggleFavorite(@PathVariable UUID id, Authentication authentication, Model model) {
        if (authentication == null) {
            throw new IllegalStateException("Authentication required");
        }
        boolean isFavorite = userTemplatePreferenceService.toggleFavorite(authentication.getName(), id);
        model.addAttribute(ATTR_TEMPLATE_ID, id);
        model.addAttribute("isFavorite", isFavorite);
        return "fragments/template-favorite-button :: favorite-button";
    }

    @PostMapping("/{id}/tags")
    @PreAuthorize(HAS_EDIT)
    public String addTag(@PathVariable UUID id, @RequestParam String tag, Model model) {
        if (tag == null || tag.isBlank()) {
            throw new IllegalArgumentException("Tag wajib diisi");
        }
        journalTemplateService.addTag(id, tag);
        model.addAttribute(ATTR_TEMPLATE_ID, id);
        model.addAttribute(ATTR_TEMPLATE_TAGS, journalTemplateService.getTagsForTemplate(id));
        model.addAttribute(ATTR_ALL_TAGS, journalTemplateService.getDistinctTags());
        return "fragments/template-tags :: tag-list";
    }

    @PostMapping("/{id}/tags/{tag}/delete")
    @PreAuthorize(HAS_EDIT)
    public String removeTag(@PathVariable UUID id, @PathVariable String tag, Model model) {
        journalTemplateService.removeTag(id, tag);
        model.addAttribute(ATTR_TEMPLATE_ID, id);
        model.addAttribute(ATTR_TEMPLATE_TAGS, journalTemplateService.getTagsForTemplate(id));
        model.addAttribute(ATTR_ALL_TAGS, journalTemplateService.getDistinctTags());
        return "fragments/template-tags :: tag-list";
    }

    private JournalTemplate mapDtoToEntity(JournalTemplateDto dto) {
        JournalTemplate template = new JournalTemplate();
        template.setTemplateName(dto.templateName());
        template.setCategory(dto.category());
        template.setCashFlowCategory(dto.cashFlowCategory());
        template.setTemplateType(dto.templateType());
        template.setDescription(dto.description());
        template.setActive(!Boolean.FALSE.equals(dto.active()));

        // AI semantic metadata
        template.setSemanticDescription(dto.semanticDescription());
        template.setKeywords(parseCommaSeparated(dto.keywordsText()));
        template.setExampleMerchants(parseCommaSeparated(dto.exampleMerchantsText()));
        template.setTypicalAmountMin(dto.typicalAmountMin());
        template.setTypicalAmountMax(dto.typicalAmountMax());
        template.setMerchantPatterns(parseCommaSeparated(dto.merchantPatternsText()));

        if (dto.lines() != null) {
            int order = 1;
            for (JournalTemplateLineDto lineDto : dto.lines()) {
                JournalTemplateLine line = new JournalTemplateLine();
                line.setPosition(lineDto.position());
                line.setFormula(lineDto.formula());
                line.setLineOrder(lineDto.lineOrder() != null ? lineDto.lineOrder() : order++);
                line.setDescription(lineDto.description());
                line.setAccountHint(lineDto.accountHint());

                // Only set account if accountId is provided (nullable for dynamic selection)
                if (lineDto.accountId() != null) {
                    // Load account from database to avoid detached entity with null version
                    ChartOfAccount account = chartOfAccountService.findById(lineDto.accountId());
                    line.setAccount(account);
                }

                template.addLine(line);
            }
        }

        return template;
    }

    private String[] parseCommaSeparated(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String[] parts = text.split(",");
        List<String> result = new java.util.ArrayList<>();
        for (String part : parts) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                result.add(trimmed);
            }
        }
        return result.isEmpty() ? null : result.toArray(new String[0]);
    }
}
