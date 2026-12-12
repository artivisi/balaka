package com.artivisi.accountingfinance.controller.api;

import com.artivisi.accountingfinance.entity.DecisionRequest;
import com.artivisi.accountingfinance.enums.DecisionRequestStatus;
import com.artivisi.accountingfinance.enums.DecisionRequestType;
import com.artivisi.accountingfinance.enums.DecisionSubjectType;
import com.artivisi.accountingfinance.service.DecisionRequestService;
import com.artivisi.accountingfinance.service.DecisionRequestService.Actor;
import com.artivisi.accountingfinance.service.DecisionRequestService.CreateInput;
import com.artivisi.accountingfinance.service.DecisionRequestService.EventView;
import com.artivisi.accountingfinance.service.DecisionRequestService.LinkView;
import com.artivisi.accountingfinance.service.DecisionRequestService.OptionView;
import com.artivisi.accountingfinance.service.DecisionRequestService.RequestView;
import com.artivisi.accountingfinance.service.DecisionRequestService.ReviseInput;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Consultant decision requests (issue #69): the preparer's side. The consultant answers in the web app. */
@RestController
@RequestMapping("/api/decisions")
@Tag(name = "Decision Requests", description = "Questions for the tax consultant raised against a transaction, account, "
        + "tax-check line, fiscal adjustment or tax filing, with options that execute as draft journals")
@RequiredArgsConstructor
public class DecisionRequestApiController {

    private static final int MAX_PAGE_SIZE = 100;

    private final DecisionRequestService decisionRequestService;

    public record TextRequest(String text) {}

    public record LinkRequest(UUID transactionId) {}

    public record SubjectResponse(DecisionSubjectType type, UUID id, String ref, String label, String url,
                                  boolean changed) {}

    public record AnswerResponse(String kind, String option, String value, String text, String answeredBy,
                                 LocalDateTime answeredAt) {}

    public record DecisionResponse(UUID id, DecisionRequestType type, DecisionRequestStatus status, SubjectResponse subject,
                                   String title, String context, List<Map<String, String>> contextLinks,
                                   String recommendation, String recommendationNote, String visibility,
                                   boolean allowTypedValue, List<OptionView> options, AnswerResponse answer,
                                   boolean pendingDraft, String executedBy, LocalDateTime executedAt,
                                   List<LinkView> transactions, List<EventView> events, String createdBy,
                                   LocalDateTime createdAt) {

        static DecisionResponse from(RequestView view) {
            DecisionRequest r = view.request();
            AnswerResponse answer = r.getAnswerKind() == null ? null : new AnswerResponse(r.getAnswerKind().name(),
                    r.getAnswerOption(), r.getAnswerValue(), r.getAnswerText(), r.getAnsweredBy(), r.getAnsweredAt());
            return new DecisionResponse(r.getId(), r.getRequestType(), r.getStatus(),
                    new SubjectResponse(r.getSubjectType(), r.getSubjectId(), r.getSubjectRef(), r.getSubjectLabel(),
                            view.subjectUrl(), view.subjectChanged()),
                    r.getTitle(), r.getContext(), r.getContextLinks(), r.getRecommendation(), r.getRecommendationNote(),
                    r.getVisibility().name(), r.isAllowTypedValue(), view.options(), answer, view.pendingDraft(),
                    r.getExecutedBy(), r.getExecutedAt(), view.transactions(), view.events(), r.getCreatedBy(),
                    r.getCreatedAt());
        }
    }

    public record DecisionSummary(UUID id, DecisionRequestType type, DecisionRequestStatus status,
                                  DecisionSubjectType subjectType, UUID subjectId, String subjectRef,
                                  String subjectLabel, String title, String visibility, String answerKind,
                                  String answerOption, String answerValue, LocalDateTime createdAt) {

        static DecisionSummary from(DecisionRequest r) {
            return new DecisionSummary(r.getId(), r.getRequestType(), r.getStatus(), r.getSubjectType(),
                    r.getSubjectId(), r.getSubjectRef(), r.getSubjectLabel(), r.getTitle(), r.getVisibility().name(),
                    r.getAnswerKind() == null ? null : r.getAnswerKind().name(), r.getAnswerOption(),
                    r.getAnswerValue(), r.getCreatedAt());
        }
    }

    public record DecisionPage(List<DecisionSummary> items, long totalElements, int totalPages, int page, int size) {}

    @PostMapping
    @PreAuthorize("hasAuthority('SCOPE_decisions:write')")
    @Operation(summary = "Raise a decision request",
            description = "type JOURNAL_OPTIONS (2+ options, each a journal), PROPOSAL_REVIEW (1 option: a journal or "
                    + "data), VALUE_CHOICE (options with value; allowTypedValue required), FREE_TEXT (no options). "
                    + "subjectType TRANSACTION, ACCOUNT, FISCAL_ADJUSTMENT, TAX_FILING with subjectId, or TAX_CHECK_LINE "
                    + "with subjectRef YYYY-MM/LINE_CODE. visibility CONSULTANT or INTERNAL. Options get keys A, B, ... "
                    + "in order; recommendation names one. Journals: transactionDate (not future, open fiscal period), "
                    + "description, lines [{accountId, debit, credit}] balanced on leaf active accounts. contextLinks: "
                    + "[{label, url}] with url an application path starting with /.")
    @ApiResponse(responseCode = "201", description = "Created")
    @ApiResponse(responseCode = "400", description = "Validation error")
    @ApiResponse(responseCode = "404", description = "Subject not found")
    public ResponseEntity<DecisionResponse> create(@RequestBody CreateInput request, Authentication authentication) {
        Actor actor = Actor.of(authentication);
        DecisionRequest created = decisionRequestService.create(request, actor);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(DecisionResponse.from(decisionRequestService.view(created.getId(), actor)));
    }

    @GetMapping
    @PreAuthorize("hasAuthority('SCOPE_decisions:read')")
    @Operation(summary = "List decision requests", description = "Newest first; filters are optional and combine.")
    public ResponseEntity<DecisionPage> list(@RequestParam(required = false) DecisionRequestStatus status,
                                             @RequestParam(required = false) DecisionRequestType type,
                                             @RequestParam(required = false) DecisionSubjectType subjectType,
                                             @RequestParam(required = false) UUID subjectId,
                                             @RequestParam(required = false) String subjectRef,
                                             @RequestParam int page, @RequestParam int size,
                                             Authentication authentication) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("page >= 0 dan size 1.." + MAX_PAGE_SIZE);
        }
        Page<DecisionRequest> result = decisionRequestService.search(Actor.of(authentication), status, type,
                subjectType, subjectId, subjectRef, PageRequest.of(page, size));
        return ResponseEntity.ok(new DecisionPage(result.getContent().stream().map(DecisionSummary::from).toList(),
                result.getTotalElements(), result.getTotalPages(), page, size));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('SCOPE_decisions:read')")
    @Operation(summary = "Read a decision request with options, answer, resulting transactions and history")
    @ApiResponse(responseCode = "404", description = "Not found")
    public ResponseEntity<DecisionResponse> get(@PathVariable UUID id, Authentication authentication) {
        return ResponseEntity.ok(DecisionResponse.from(decisionRequestService.view(id, Actor.of(authentication))));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('SCOPE_decisions:write')")
    @Operation(summary = "Revise title, context and options",
            description = "Allowed while open, after a rejection, or after an answer that created no draft. Re-reads "
                    + "the subject; an answered or rejected request becomes REOPENED. comment is optional.")
    @ApiResponse(responseCode = "409", description = "Status does not allow a revision, or the answer created a draft")
    public ResponseEntity<DecisionResponse> revise(@PathVariable UUID id, @RequestBody ReviseInput request,
                                                   Authentication authentication) {
        Actor actor = Actor.of(authentication);
        decisionRequestService.revise(id, request, actor);
        return ResponseEntity.ok(DecisionResponse.from(decisionRequestService.view(id, actor)));
    }

    @PostMapping("/{id}/challenge")
    @PreAuthorize("hasAuthority('SCOPE_decisions:write')")
    @Operation(summary = "Dispute the answer; the request is REOPENED for the consultant",
            description = "Refused while a draft from the answer exists: delete the draft first.")
    public ResponseEntity<DecisionResponse> challenge(@PathVariable UUID id, @RequestBody TextRequest request,
                                                      Authentication authentication) {
        Actor actor = Actor.of(authentication);
        decisionRequestService.challenge(id, request.text(), actor);
        return ResponseEntity.ok(DecisionResponse.from(decisionRequestService.view(id, actor)));
    }

    @PostMapping("/{id}/comments")
    @PreAuthorize("hasAuthority('SCOPE_decisions:write')")
    @Operation(summary = "Add a comment to the history")
    public ResponseEntity<DecisionResponse> comment(@PathVariable UUID id, @RequestBody TextRequest request,
                                                    Authentication authentication) {
        Actor actor = Actor.of(authentication);
        decisionRequestService.comment(id, request.text(), actor);
        return ResponseEntity.ok(DecisionResponse.from(decisionRequestService.view(id, actor)));
    }

    @PostMapping("/{id}/withdraw")
    @PreAuthorize("hasAuthority('SCOPE_decisions:write')")
    @Operation(summary = "Withdraw the request (reason required)")
    public ResponseEntity<DecisionResponse> withdraw(@PathVariable UUID id, @RequestBody TextRequest request,
                                                     Authentication authentication) {
        Actor actor = Actor.of(authentication);
        decisionRequestService.withdraw(id, request.text(), actor);
        return ResponseEntity.ok(DecisionResponse.from(decisionRequestService.view(id, actor)));
    }

    @PostMapping("/{id}/transactions")
    @PreAuthorize("hasAuthority('SCOPE_decisions:write')")
    @Operation(summary = "Link a transaction that carried out the answer")
    public ResponseEntity<DecisionResponse> link(@PathVariable UUID id, @RequestBody LinkRequest request,
                                                 Authentication authentication) {
        Actor actor = Actor.of(authentication);
        decisionRequestService.linkResult(id, request.transactionId(), actor);
        return ResponseEntity.ok(DecisionResponse.from(decisionRequestService.view(id, actor)));
    }

    @PostMapping("/{id}/complete")
    @PreAuthorize("hasAuthority('SCOPE_decisions:write')")
    @Operation(summary = "Mark an answer without a draft as carried out (note required); status EXECUTED",
            description = "An answer that created a draft is completed by posting the draft.")
    public ResponseEntity<DecisionResponse> complete(@PathVariable UUID id, @RequestBody TextRequest request,
                                                     Authentication authentication) {
        Actor actor = Actor.of(authentication);
        decisionRequestService.complete(id, request.text(), actor);
        return ResponseEntity.ok(DecisionResponse.from(decisionRequestService.view(id, actor)));
    }
}
