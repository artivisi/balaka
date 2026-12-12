package com.artivisi.accountingfinance.controller;

import com.artivisi.accountingfinance.entity.DecisionRequest;
import com.artivisi.accountingfinance.enums.DecisionAnswerKind;
import com.artivisi.accountingfinance.enums.DecisionRequestStatus;
import com.artivisi.accountingfinance.enums.DecisionRequestType;
import com.artivisi.accountingfinance.enums.DecisionSubjectType;
import com.artivisi.accountingfinance.enums.DecisionVisibility;
import com.artivisi.accountingfinance.repository.ChartOfAccountRepository;
import com.artivisi.accountingfinance.repository.TransactionRepository;
import com.artivisi.accountingfinance.security.Permission;
import com.artivisi.accountingfinance.service.DecisionRequestService;
import com.artivisi.accountingfinance.service.DecisionRequestService.Actor;
import com.artivisi.accountingfinance.service.DecisionRequestService.AnswerInput;
import com.artivisi.accountingfinance.service.DecisionRequestService.CreateInput;
import com.artivisi.accountingfinance.service.DecisionRequestService.ReviseInput;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static com.artivisi.accountingfinance.controller.ViewConstants.ATTR_CURRENT_PAGE;

/**
 * Decision requests in the web app (issue #69): the consultant reads and answers; the preparer raises, revises,
 * challenges, withdraws and completes. The create and revise forms post the Alpine form state as one JSON field,
 * parsed into the same input the API takes.
 */
@Controller
@RequestMapping("/decisions")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('" + Permission.DECISION_VIEW + "')")
public class DecisionRequestController {

    static final String PAGE_DECISIONS = "decisions";
    private static final String REDIRECT_DETAIL = "redirect:/decisions/";
    private static final String SUCCESS = "successMessage";
    private static final String ERROR = "errorMessage";
    private static final String FORM_VIEW = "decisions/form";

    private final DecisionRequestService decisionRequestService;
    private final ChartOfAccountRepository chartOfAccountRepository;
    private final TransactionRepository transactionRepository;
    private final JsonMapper objectMapper;

    @GetMapping
    public String list(@RequestParam(required = false) DecisionRequestStatus status,
                       @RequestParam(required = false) DecisionRequestType type,
                       @RequestParam(required = false) Integer page,
                       Authentication authentication, Model model) {
        int pageNo = page == null ? 0 : page;
        model.addAttribute(ATTR_CURRENT_PAGE, PAGE_DECISIONS);
        model.addAttribute("status", status);
        model.addAttribute("type", type);
        model.addAttribute("statuses", DecisionRequestStatus.values());
        model.addAttribute("types", DecisionRequestType.values());
        model.addAttribute("requests", decisionRequestService.search(Actor.of(authentication), status, type, null,
                null, null, PageRequest.of(pageNo, 50)));
        return "decisions/list";
    }

    @GetMapping("/new")
    @PreAuthorize("hasAuthority('" + Permission.DECISION_MANAGE + "')")
    public String newForm(@RequestParam(required = false) DecisionSubjectType subjectType,
                          @RequestParam(required = false) UUID subjectId,
                          @RequestParam(required = false) String subjectRef, Model model) {
        Map<String, Object> initial = new LinkedHashMap<>();
        initial.put("subjectType", subjectType == null ? null : subjectType.name());
        initial.put("subjectId", subjectId == null ? null : subjectId.toString());
        initial.put("subjectRef", subjectRef);
        return form(model, null, toJson(initial));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('" + Permission.DECISION_MANAGE + "')")
    public String create(@RequestParam String payload, Authentication authentication, Model model,
                         RedirectAttributes redirectAttributes) {
        try {
            CreateInput input = objectMapper.readValue(payload, CreateInput.class);
            DecisionRequest created = decisionRequestService.create(input, Actor.of(authentication));
            redirectAttributes.addFlashAttribute(SUCCESS, "Permintaan keputusan dibuat: " + created.getTitle());
            return REDIRECT_DETAIL + created.getId();
        } catch (JacksonException e) {
            model.addAttribute(ERROR, "Isian formulir tidak terbaca: " + e.getOriginalMessage());
        } catch (IllegalArgumentException | IllegalStateException | jakarta.persistence.EntityNotFoundException e) {
            model.addAttribute(ERROR, e.getMessage());
        }
        return form(model, null, payload);
    }

    @GetMapping("/{id}")
    public String detail(@PathVariable UUID id, Authentication authentication, Model model) {
        model.addAttribute(ATTR_CURRENT_PAGE, PAGE_DECISIONS);
        model.addAttribute("view", decisionRequestService.view(id, Actor.of(authentication)));
        return "decisions/detail";
    }

    @GetMapping("/{id}/edit")
    @PreAuthorize("hasAuthority('" + Permission.DECISION_MANAGE + "')")
    public String editForm(@PathVariable UUID id, Authentication authentication, Model model) {
        var view = decisionRequestService.view(id, Actor.of(authentication));
        DecisionRequest r = view.request();
        Map<String, Object> initial = new LinkedHashMap<>();
        initial.put("type", r.getRequestType().name());
        initial.put("subjectType", r.getSubjectType().name());
        initial.put("subjectId", r.getSubjectId() == null ? null : r.getSubjectId().toString());
        initial.put("subjectRef", r.getSubjectRef());
        initial.put("visibility", r.getVisibility().name());
        initial.put("title", r.getTitle());
        initial.put("context", r.getContext());
        initial.put("contextLinks", r.getContextLinks());
        initial.put("recommendation", r.getRecommendation());
        initial.put("recommendationNote", r.getRecommendationNote());
        initial.put("allowTypedValue", r.isAllowTypedValue());
        initial.put("options", view.options().stream().map(o -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("label", o.label());
            m.put("description", o.description());
            m.put("value", o.value());
            m.put("data", o.data());
            if (o.journal() != null) {
                m.put("journal", Map.of("transactionDate", o.journal().transactionDate().toString(),
                        "description", o.journal().description(),
                        "lines", o.journal().lines().stream().map(l -> Map.of("accountId", l.accountId().toString(),
                                "debit", l.debit().toPlainString(), "credit", l.credit().toPlainString())).toList()));
            }
            return m;
        }).toList());
        return form(model, r, toJson(initial));
    }

    @PostMapping("/{id}")
    @PreAuthorize("hasAuthority('" + Permission.DECISION_MANAGE + "')")
    public String revise(@PathVariable UUID id, @RequestParam String payload, Authentication authentication,
                         Model model, RedirectAttributes redirectAttributes) {
        Actor actor = Actor.of(authentication);
        ReviseInput input;
        try {
            input = objectMapper.readValue(payload, ReviseInput.class);
        } catch (JacksonException e) {
            redirectAttributes.addFlashAttribute(ERROR, "Isian formulir tidak terbaca: " + e.getOriginalMessage());
            return REDIRECT_DETAIL + id + "/edit";
        }
        try {
            decisionRequestService.revise(id, input, actor);
            redirectAttributes.addFlashAttribute(SUCCESS, "Permintaan direvisi");
            return REDIRECT_DETAIL + id;
        } catch (IllegalArgumentException | IllegalStateException e) {
            model.addAttribute(ERROR, e.getMessage());
        }
        DecisionRequest existing = decisionRequestService.view(id, actor).request();
        return form(model, existing, withFixedFields(payload, existing));
    }

    /** A revise payload has no type, subject or visibility; the form needs them to show the right fields. */
    @SuppressWarnings("unchecked")
    private String withFixedFields(String payload, DecisionRequest existing) {
        Map<String, Object> state = objectMapper.readValue(payload, LinkedHashMap.class);
        state.put("type", existing.getRequestType().name());
        state.put("subjectType", existing.getSubjectType().name());
        state.put("subjectId", existing.getSubjectId() == null ? null : existing.getSubjectId().toString());
        state.put("subjectRef", existing.getSubjectRef());
        state.put("visibility", existing.getVisibility().name());
        return toJson(state);
    }

    @PostMapping("/{id}/answer")
    @PreAuthorize("hasAnyAuthority('" + Permission.DECISION_ANSWER + "', '" + Permission.DECISION_MANAGE + "')")
    public String answer(@PathVariable UUID id, @RequestParam DecisionAnswerKind kind,
                         @RequestParam(required = false) String option, @RequestParam(required = false) String value,
                         @RequestParam(required = false) String text, Authentication authentication,
                         RedirectAttributes redirectAttributes) {
        return act(id, redirectAttributes, "Jawaban disimpan", () -> decisionRequestService.answer(id,
                new AnswerInput(kind, option, value, text), Actor.of(authentication)));
    }

    @PostMapping("/{id}/comment")
    @PreAuthorize("hasAnyAuthority('" + Permission.DECISION_ANSWER + "', '" + Permission.DECISION_MANAGE + "')")
    public String comment(@PathVariable UUID id, @RequestParam String text, Authentication authentication,
                          RedirectAttributes redirectAttributes) {
        return act(id, redirectAttributes, "Komentar disimpan",
                () -> decisionRequestService.comment(id, text, Actor.of(authentication)));
    }

    @PostMapping("/{id}/challenge")
    @PreAuthorize("hasAuthority('" + Permission.DECISION_MANAGE + "')")
    public String challenge(@PathVariable UUID id, @RequestParam String text, Authentication authentication,
                            RedirectAttributes redirectAttributes) {
        return act(id, redirectAttributes, "Permintaan dibuka kembali untuk konsultan",
                () -> decisionRequestService.challenge(id, text, Actor.of(authentication)));
    }

    @PostMapping("/{id}/withdraw")
    @PreAuthorize("hasAuthority('" + Permission.DECISION_MANAGE + "')")
    public String withdraw(@PathVariable UUID id, @RequestParam String text, Authentication authentication,
                           RedirectAttributes redirectAttributes) {
        return act(id, redirectAttributes, "Permintaan ditarik",
                () -> decisionRequestService.withdraw(id, text, Actor.of(authentication)));
    }

    @PostMapping("/{id}/complete")
    @PreAuthorize("hasAuthority('" + Permission.DECISION_MANAGE + "')")
    public String complete(@PathVariable UUID id, @RequestParam String text, Authentication authentication,
                           RedirectAttributes redirectAttributes) {
        return act(id, redirectAttributes, "Permintaan ditandai dilaksanakan",
                () -> decisionRequestService.complete(id, text, Actor.of(authentication)));
    }

    @PostMapping("/{id}/transactions")
    @PreAuthorize("hasAuthority('" + Permission.DECISION_MANAGE + "')")
    public String link(@PathVariable UUID id, @RequestParam String transactionNumber, Authentication authentication,
                       RedirectAttributes redirectAttributes) {
        return act(id, redirectAttributes, "Transaksi hasil ditautkan", () -> decisionRequestService.linkResult(id,
                transactionRepository.findByTransactionNumber(transactionNumber.trim())
                        .orElseThrow(() -> new IllegalArgumentException("Nomor transaksi tidak ditemukan: " + transactionNumber))
                        .getId(), Actor.of(authentication)));
    }

    private String act(UUID id, RedirectAttributes redirectAttributes, String success, Runnable action) {
        try {
            action.run();
            redirectAttributes.addFlashAttribute(SUCCESS, success);
        } catch (IllegalArgumentException | IllegalStateException | jakarta.persistence.EntityNotFoundException e) {
            redirectAttributes.addFlashAttribute(ERROR, e.getMessage());
        }
        return REDIRECT_DETAIL + id;
    }

    private String form(Model model, DecisionRequest existing, String initialJson) {
        model.addAttribute(ATTR_CURRENT_PAGE, PAGE_DECISIONS);
        model.addAttribute("existing", existing);
        model.addAttribute("initialJson", initialJson);
        model.addAttribute("types", DecisionRequestType.values());
        model.addAttribute("subjectTypes", DecisionSubjectType.values());
        model.addAttribute("visibilities", DecisionVisibility.values());
        model.addAttribute("accounts", chartOfAccountRepository.findAllTransactableAccounts());
        return FORM_VIEW;
    }

    private String toJson(Object value) {
        return objectMapper.writeValueAsString(value);
    }
}
