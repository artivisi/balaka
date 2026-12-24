package com.artivisi.accountingfinance.service;

import com.artivisi.accountingfinance.dto.JournalEntryRequest;
import com.artivisi.accountingfinance.entity.ChartOfAccount;
import com.artivisi.accountingfinance.entity.DecisionOption;
import com.artivisi.accountingfinance.entity.DecisionRequest;
import com.artivisi.accountingfinance.entity.DecisionRequestEvent;
import com.artivisi.accountingfinance.entity.DecisionRequestTransaction;
import com.artivisi.accountingfinance.entity.FiscalPeriod;
import com.artivisi.accountingfinance.entity.Transaction;
import com.artivisi.accountingfinance.enums.DecisionAnswerKind;
import com.artivisi.accountingfinance.enums.DecisionEventType;
import com.artivisi.accountingfinance.enums.DecisionRequestStatus;
import com.artivisi.accountingfinance.enums.DecisionRequestType;
import com.artivisi.accountingfinance.enums.DecisionSubjectType;
import com.artivisi.accountingfinance.enums.DecisionVisibility;
import com.artivisi.accountingfinance.enums.TransactionStatus;
import com.artivisi.accountingfinance.repository.ChartOfAccountRepository;
import com.artivisi.accountingfinance.repository.DecisionRequestEventRepository;
import com.artivisi.accountingfinance.repository.DecisionRequestRepository;
import com.artivisi.accountingfinance.repository.DecisionRequestTransactionRepository;
import com.artivisi.accountingfinance.repository.TransactionRepository;
import com.artivisi.accountingfinance.security.Permission;
import com.artivisi.accountingfinance.service.event.TransactionPostedEvent;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Consultant decision requests (issue #69). A preparer (DECISION_MANAGE) raises a request against a subject with
 * options; the consultant (DECISION_ANSWER) answers; an answer that carries a journal creates a DRAFT transaction,
 * which an accountant posts as usual. Posting the draft marks the request EXECUTED. Every change appends an event.
 *
 * <p>Rules: options are validated when stored (journals balance, accounts are leaf and active, dates not in the
 * future and in an open fiscal period); an answer is refused when the subject changed since the request was
 * created or revised; a request is answered at most once until the preparer challenges or revises it.
 */
@Service
@Transactional
@RequiredArgsConstructor
@Slf4j
public class DecisionRequestService {

    public static final String SOURCE_DOCUMENT_TYPE = "DECISION_REQUEST";
    private static final String OPTION_KEYS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ";
    private static final String TRANSACTION_DATE = "transactionDate";
    private static final String DESCRIPTION = "description";
    private static final String LINES = "lines";
    private static final String ACCOUNT_ID = "accountId";
    private static final String DEBIT = "debit";
    private static final String CREDIT = "credit";

    private final DecisionRequestRepository requestRepository;
    private final DecisionRequestEventRepository eventRepository;
    private final DecisionRequestTransactionRepository linkRepository;
    private final DecisionSubjectResolver subjectResolver;
    private final TransactionApiService transactionApiService;
    private final TransactionRepository transactionRepository;
    private final ChartOfAccountRepository chartOfAccountRepository;
    private final FiscalPeriodService fiscalPeriodService;

    // ==================== Inputs ====================

    /** Who acts: the username and the decision permissions held. */
    public record Actor(String username, boolean canView, boolean canAnswer, boolean canManage) {
        public static Actor of(Authentication authentication) {
            Set<String> authorities = authentication.getAuthorities().stream().map(GrantedAuthority::getAuthority)
                    .collect(Collectors.toSet());
            return new Actor(authentication.getName(), authorities.contains(Permission.DECISION_VIEW),
                    authorities.contains(Permission.DECISION_ANSWER), authorities.contains(Permission.DECISION_MANAGE));
        }
    }

    public record JournalInput(LocalDate transactionDate, String description,
                               List<JournalEntryRequest.JournalLineRequest> lines) {}

    /** One option: label plus exactly one of journal, value or data, as the request type requires. */
    public record OptionInput(String label, String description, JournalInput journal, String value,
                              Map<String, Object> data) {}

    public record LinkInput(String label, String url) {}

    public record CreateInput(DecisionRequestType type, DecisionSubjectType subjectType, UUID subjectId,
                              String subjectRef, String title, String context, List<LinkInput> contextLinks,
                              String recommendation, String recommendationNote, DecisionVisibility visibility,
                              Boolean allowTypedValue, List<OptionInput> options) {}

    public record ReviseInput(String title, String context, List<LinkInput> contextLinks, String recommendation,
                              String recommendationNote, Boolean allowTypedValue, List<OptionInput> options,
                              String comment) {}

    public record AnswerInput(DecisionAnswerKind kind, String option, String value, String text) {}

    // ==================== Read model ====================

    public record JournalLineView(UUID accountId, String accountCode, String accountName, String fiscalTreatment,
                                  BigDecimal debit, BigDecimal credit) {}

    public record JournalView(LocalDate transactionDate, String description, List<JournalLineView> lines,
                              BigDecimal total) {}

    public record OptionView(String key, String label, String description, JournalView journal, String value,
                             Map<String, Object> data, boolean recommended) {}

    public record LinkView(UUID transactionId, String transactionNumber, String status, String description,
                           LocalDate transactionDate, String linkType) {}

    public record EventView(String type, String typeLabel, String content, Map<String, Object> payload,
                            UUID transactionId, String createdBy, LocalDateTime createdAt) {}

    public record RequestView(DecisionRequest request, List<OptionView> options, List<LinkView> transactions,
                              List<EventView> events, String subjectUrl, boolean subjectChanged,
                              boolean pendingDraft, boolean canAnswer, boolean canManage) {}

    // ==================== Queries ====================

    @Transactional(readOnly = true)
    public Page<DecisionRequest> search(Actor actor, DecisionRequestStatus status, DecisionRequestType type,
                                        DecisionSubjectType subjectType, UUID subjectId, String subjectRef,
                                        Pageable pageable) {
        requireView(actor);
        return requestRepository.search(visibleTo(actor), status, type, subjectType, subjectId,
                subjectRef == null || subjectRef.isBlank() ? null : subjectRef.trim(), pageable);
    }

    @Transactional(readOnly = true)
    public RequestView view(UUID id, Actor actor) {
        DecisionRequest request = load(id, actor);
        DecisionSubjectResolver.Subject subject = subjectResolver.resolve(request.getSubjectType(),
                request.getSubjectId(), request.getSubjectRef());
        List<LinkView> links = linkRepository.findByRequestId(id).stream().map(l -> new LinkView(
                l.getTransaction().getId(), l.getTransaction().getTransactionNumber(),
                l.getTransaction().getStatus().name(), l.getTransaction().getDescription(),
                l.getTransaction().getTransactionDate(), l.getLinkType())).toList();
        List<EventView> events = eventRepository.findByRequestIdOrderByCreatedAtAsc(id).stream()
                .map(e -> new EventView(e.getEventType().name(), e.getEventType().getIndonesianName(), e.getContent(),
                        e.getPayload(), e.getTransactionId(), e.getCreatedBy(), e.getCreatedAt())).toList();
        List<OptionView> options = request.getOptions().stream().map(o -> optionView(o, request)).toList();
        return new RequestView(request, options, links, events, subject.url(),
                request.isAwaitingAnswer() && !subject.fingerprint().equals(request.getSubjectFingerprint()),
                pendingDraft(id).isPresent(), mayAnswer(request, actor), actor.canManage());
    }

    // ==================== Preparer ====================

    public DecisionRequest create(CreateInput input, Actor actor) {
        requireManage(actor);
        if (input.type() == null) {
            throw new IllegalArgumentException("type wajib diisi");
        }
        if (input.visibility() == null) {
            throw new IllegalArgumentException("visibility wajib diisi (CONSULTANT atau INTERNAL)");
        }
        DecisionSubjectResolver.Subject subject = subjectResolver.resolve(input.subjectType(), input.subjectId(),
                blankToNull(input.subjectRef()));
        DecisionRequest request = new DecisionRequest();
        request.setRequestType(input.type());
        request.setSubjectType(input.subjectType());
        request.setSubjectId(input.subjectId());
        request.setSubjectRef(blankToNull(input.subjectRef()) == null ? null : input.subjectRef().trim());
        request.setSubjectLabel(truncate(subject.label(), 255));
        request.setSubjectFingerprint(subject.fingerprint());
        request.setVisibility(input.visibility());
        request.setStatus(DecisionRequestStatus.OPEN);
        request.setCreatedBy(actor.username());
        request.setUpdatedBy(actor.username());
        applyContent(request, input.title(), input.context(), input.contextLinks(), input.recommendation(),
                input.recommendationNote(), input.allowTypedValue(), input.options());
        DecisionRequest saved = requestRepository.save(request);
        appendEvent(saved, DecisionEventType.CREATED, null, Map.of("options", optionsPayload(saved)), null, actor);
        log.info("Decision request {} created: type={}, subject={} {}", saved.getId(), saved.getRequestType(),
                saved.getSubjectType(), saved.getSubjectLabel());
        return saved;
    }

    /**
     * Replaces title, context and options and re-reads the subject. Allowed while waiting for an answer, after a
     * rejection, or after an answer that produced no draft (a correction, a free-text answer, a value).
     */
    public DecisionRequest revise(UUID id, ReviseInput input, Actor actor) {
        requireManage(actor);
        DecisionRequest request = load(id, actor);
        boolean answered = request.getStatus() == DecisionRequestStatus.ANSWERED
                || request.getStatus() == DecisionRequestStatus.REJECTED;
        if (!request.isAwaitingAnswer() && !answered) {
            throw new IllegalStateException("Permintaan berstatus " + request.getStatus().getIndonesianName()
                    + " tidak dapat direvisi");
        }
        refuseWithDraft(request, "direvisi");
        DecisionSubjectResolver.Subject subject = subjectResolver.resolve(request.getSubjectType(),
                request.getSubjectId(), request.getSubjectRef());
        request.setSubjectLabel(truncate(subject.label(), 255));
        request.setSubjectFingerprint(subject.fingerprint());
        request.getOptions().clear();
        requestRepository.flush();
        applyContent(request, input.title(), input.context(), input.contextLinks(), input.recommendation(),
                input.recommendationNote(), input.allowTypedValue(), input.options());
        request.clearAnswer();
        if (answered) {
            request.setStatus(DecisionRequestStatus.REOPENED);
        }
        request.setUpdatedBy(actor.username());
        DecisionRequest saved = requestRepository.save(request);
        appendEvent(saved, DecisionEventType.REVISED, blankToNull(input.comment()),
                Map.of("options", optionsPayload(saved)), null, actor);
        return saved;
    }

    /** Disputes the answer: the request goes back to the consultant with the comment. */
    public DecisionRequest challenge(UUID id, String comment, Actor actor) {
        requireManage(actor);
        DecisionRequest request = load(id, actor);
        if (request.getStatus() != DecisionRequestStatus.ANSWERED && request.getStatus() != DecisionRequestStatus.REJECTED) {
            throw new IllegalStateException("Hanya jawaban berstatus Dijawab atau Ditolak yang dapat dipertanyakan");
        }
        requireText(comment, "Komentar");
        refuseWithDraft(request, "dipertanyakan");
        request.clearAnswer();
        request.setStatus(DecisionRequestStatus.REOPENED);
        request.setUpdatedBy(actor.username());
        appendEvent(request, DecisionEventType.CHALLENGED, comment.trim(), null, null, actor);
        return request;
    }

    public DecisionRequest withdraw(UUID id, String reason, Actor actor) {
        requireManage(actor);
        DecisionRequest request = load(id, actor);
        if (request.getStatus() == DecisionRequestStatus.EXECUTED || request.getStatus() == DecisionRequestStatus.WITHDRAWN) {
            throw new IllegalStateException("Permintaan berstatus " + request.getStatus().getIndonesianName()
                    + " tidak dapat ditarik");
        }
        requireText(reason, "Alasan");
        refuseWithDraft(request, "ditarik");
        request.setStatus(DecisionRequestStatus.WITHDRAWN);
        request.setUpdatedBy(actor.username());
        appendEvent(request, DecisionEventType.WITHDRAWN, reason.trim(), null, null, actor);
        return request;
    }

    public void comment(UUID id, String text, Actor actor) {
        DecisionRequest request = load(id, actor);
        if (!actor.canManage() && !mayAnswer(request, actor)) {
            throw new org.springframework.security.access.AccessDeniedException("Tidak berhak mengomentari permintaan ini");
        }
        requireText(text, "Komentar");
        appendEvent(request, DecisionEventType.COMMENT, text.trim(), null, null, actor);
    }

    /** Records a transaction that carried out the answer (for answers that produce no draft). */
    public DecisionRequest linkResult(UUID id, UUID transactionId, Actor actor) {
        requireManage(actor);
        DecisionRequest request = load(id, actor);
        if (request.getStatus() != DecisionRequestStatus.ANSWERED && request.getStatus() != DecisionRequestStatus.EXECUTED) {
            throw new IllegalStateException("Transaksi hasil hanya dapat ditautkan pada permintaan yang sudah dijawab");
        }
        if (transactionId == null) {
            throw new IllegalArgumentException("transactionId wajib diisi");
        }
        Transaction transaction = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new EntityNotFoundException("Transaksi tidak ditemukan: " + transactionId));
        if (linkRepository.existsByRequestIdAndTransactionId(id, transactionId)) {
            throw new IllegalStateException("Transaksi sudah tertaut pada permintaan ini");
        }
        DecisionRequestTransaction link = new DecisionRequestTransaction();
        link.setRequest(request);
        link.setTransaction(transaction);
        link.setLinkType(DecisionRequestTransaction.LINKED);
        link.setCreatedBy(actor.username());
        linkRepository.save(link);
        appendEvent(request, DecisionEventType.RESULT_LINKED, label(transaction), null, transactionId, actor);
        return request;
    }

    /** Marks an answer without a draft as carried out; the note says what was done. */
    public DecisionRequest complete(UUID id, String note, Actor actor) {
        requireManage(actor);
        DecisionRequest request = load(id, actor);
        if (request.getStatus() != DecisionRequestStatus.ANSWERED) {
            throw new IllegalStateException("Hanya permintaan berstatus Dijawab yang dapat diselesaikan");
        }
        requireText(note, "Catatan pelaksanaan");
        Optional<Transaction> draft = pendingDraft(id);
        if (draft.isPresent()) {
            throw new IllegalStateException("Jawaban ini membuat draft " + label(draft.get())
                    + "; permintaan selesai saat draft diposting");
        }
        markExecuted(request, actor.username(), note.trim(), null);
        return request;
    }

    // ==================== Answer ====================

    /**
     * Answers the request. OPTION on JOURNAL_OPTIONS and ACCEPT of a journal proposal create a DRAFT transaction
     * linked to the request; the request becomes EXECUTED when that draft is posted.
     */
    public DecisionRequest answer(UUID id, AnswerInput input, Actor actor) {
        DecisionRequest request = load(id, actor);
        if (!mayAnswer(request, actor)) {
            throw new org.springframework.security.access.AccessDeniedException(
                    request.getVisibility() == DecisionVisibility.INTERNAL
                            ? "Permintaan internal dijawab oleh pemilik/akuntan"
                            : "Permintaan ini dijawab oleh konsultan");
        }
        if (!request.isAwaitingAnswer()) {
            throw new IllegalStateException("Permintaan sudah " + request.getStatus().getIndonesianName().toLowerCase()
                    + "; jawaban kedua ditolak");
        }
        if (input.kind() == null) {
            throw new IllegalArgumentException("Jenis jawaban wajib diisi");
        }
        DecisionSubjectResolver.Subject subject = subjectResolver.resolve(request.getSubjectType(),
                request.getSubjectId(), request.getSubjectRef());
        if (!subject.fingerprint().equals(request.getSubjectFingerprint())) {
            throw new IllegalStateException("Subjek " + request.getSubjectLabel()
                    + " berubah sejak permintaan dibuat; minta penyusun merevisi permintaan sebelum dijawab");
        }
        DecisionOption executed = validateAnswer(request, input);
        request.setAnswerKind(input.kind());
        request.setAnswerOption(executed == null ? null : executed.getOptionKey());
        request.setAnswerValue(answerValue(input, executed));
        request.setAnswerText(blankToNull(input.text()) == null ? null : input.text().trim());
        request.setAnsweredBy(actor.username());
        request.setAnsweredAt(LocalDateTime.now(ZoneId.systemDefault()));
        request.setStatus(input.kind() == DecisionAnswerKind.REJECT ? DecisionRequestStatus.REJECTED
                : DecisionRequestStatus.ANSWERED);
        request.setUpdatedBy(actor.username());
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("kind", input.kind().name());
        if (executed != null) {
            payload.put("option", executed.getOptionKey());
            payload.put("label", executed.getLabel());
            payload.putAll(executed.getPayload());
        }
        if (request.getAnswerValue() != null) {
            payload.put("value", request.getAnswerValue());
        }
        appendEvent(request, DecisionEventType.ANSWERED, answerSummary(request, executed), payload, null, actor);

        if (executed != null && executed.hasJournal()) {
            createDraft(request, executed, actor);
        }
        return request;
    }

    @EventListener
    public void onTransactionPosted(TransactionPostedEvent event) {
        Transaction transaction = event.transaction();
        linkRepository.findByTransactionId(transaction.getId()).stream()
                .filter(l -> DecisionRequestTransaction.CREATED.equals(l.getLinkType()))
                .map(DecisionRequestTransaction::getRequest)
                .filter(r -> r.getStatus() == DecisionRequestStatus.ANSWERED)
                .forEach(r -> markExecuted(r, transaction.getPostedBy(),
                        "Draft " + transaction.getTransactionNumber() + " diposting", transaction.getId()));
    }

    // ==================== Internals ====================

    private void createDraft(DecisionRequest request, DecisionOption option, Actor actor) {
        JournalInput journal = journalOf(option);
        validateJournal(journal, option.getOptionKey());
        JournalEntryRequest entry = new JournalEntryRequest(journal.transactionDate(), journal.description(), null,
                journal.lines());
        Transaction draft = transactionApiService.createJournalEntryDraft(entry, actor.username(),
                SOURCE_DOCUMENT_TYPE, request.getId());
        DecisionRequestTransaction link = new DecisionRequestTransaction();
        link.setRequest(request);
        link.setTransaction(draft);
        link.setLinkType(DecisionRequestTransaction.CREATED);
        link.setCreatedBy(actor.username());
        linkRepository.save(link);
        appendEvent(request, DecisionEventType.DRAFT_CREATED, "Draft " + journal.transactionDate() + " "
                + journal.description(), null, draft.getId(), actor);
        log.info("Decision request {}: option {} created draft {}", request.getId(), option.getOptionKey(), draft.getId());
    }

    private void markExecuted(DecisionRequest request, String username, String content, UUID transactionId) {
        request.setStatus(DecisionRequestStatus.EXECUTED);
        request.setExecutedBy(username);
        request.setExecutedAt(LocalDateTime.now(ZoneId.systemDefault()));
        request.setUpdatedBy(username);
        DecisionRequestEvent event = new DecisionRequestEvent();
        event.setRequest(request);
        event.setEventType(DecisionEventType.EXECUTED);
        event.setContent(content);
        event.setTransactionId(transactionId);
        event.setCreatedBy(username);
        eventRepository.save(event);
    }

    private DecisionOption validateAnswer(DecisionRequest request, AnswerInput input) {
        DecisionRequestType type = request.getRequestType();
        return switch (input.kind()) {
            case OPTION -> {
                if (type != DecisionRequestType.JOURNAL_OPTIONS && type != DecisionRequestType.VALUE_CHOICE) {
                    throw new IllegalArgumentException("Memilih opsi hanya untuk " + DecisionRequestType.JOURNAL_OPTIONS
                            + " dan " + DecisionRequestType.VALUE_CHOICE);
                }
                if (blankToNull(input.option()) == null) {
                    throw new IllegalArgumentException("Opsi wajib dipilih");
                }
                yield request.option(input.option().trim())
                        .orElseThrow(() -> new IllegalArgumentException("Opsi tidak dikenal: " + input.option()));
            }
            case VALUE -> {
                if (type != DecisionRequestType.VALUE_CHOICE || !request.isAllowTypedValue()) {
                    throw new IllegalArgumentException("Permintaan ini tidak menerima nilai isian");
                }
                requireText(input.value(), "Nilai");
                yield null;
            }
            case ACCEPT -> {
                if (type != DecisionRequestType.PROPOSAL_REVIEW) {
                    throw new IllegalArgumentException("Menerima usulan hanya untuk " + DecisionRequestType.PROPOSAL_REVIEW);
                }
                yield request.getOptions().getFirst();
            }
            case CORRECTION -> {
                if (type != DecisionRequestType.PROPOSAL_REVIEW) {
                    throw new IllegalArgumentException("Koreksi usulan hanya untuk " + DecisionRequestType.PROPOSAL_REVIEW);
                }
                requireText(input.text(), "Koreksi");
                yield null;
            }
            case TEXT -> {
                requireText(input.text(), "Jawaban");
                yield null;
            }
            case REJECT -> {
                requireText(input.text(), "Alasan penolakan");
                yield null;
            }
        };
    }

    private static String answerValue(AnswerInput input, DecisionOption option) {
        if (input.kind() == DecisionAnswerKind.VALUE) {
            return input.value().trim();
        }
        return option != null && option.value() != null ? option.value() : null;
    }

    private static String answerSummary(DecisionRequest request, DecisionOption option) {
        StringBuilder text = new StringBuilder(request.getAnswerKind().getIndonesianName());
        if (option != null) {
            text.append(": ").append(option.getOptionKey()).append(". ").append(option.getLabel());
        } else if (request.getAnswerValue() != null) {
            text.append(": ").append(request.getAnswerValue());
        }
        if (request.getAnswerText() != null) {
            text.append("\n").append(request.getAnswerText());
        }
        return text.toString();
    }

    private void applyContent(DecisionRequest request, String title, String context, List<LinkInput> links,
                              String recommendation, String recommendationNote, Boolean allowTypedValue,
                              List<OptionInput> options) {
        requireText(title, "Judul");
        requireText(context, "Konteks");
        if (title.trim().length() > 255) {
            throw new IllegalArgumentException("Judul maksimal 255 karakter");
        }
        request.setTitle(title.trim());
        request.setContext(context.trim());
        request.setContextLinks(contextLinks(links));
        request.setAllowTypedValue(validateAllowTyped(request.getRequestType(), allowTypedValue));
        List<OptionInput> optionInputs = options == null ? List.of() : options;
        validateOptionCount(request.getRequestType(), request.isAllowTypedValue(), optionInputs.size());
        Set<String> values = new HashSet<>();
        for (int i = 0; i < optionInputs.size(); i++) {
            String key = String.valueOf(OPTION_KEYS.charAt(i));
            DecisionOption option = buildOption(request.getRequestType(), optionInputs.get(i), key);
            if (option.value() != null && !values.add(option.value())) {
                throw new IllegalArgumentException("Opsi " + key + ": nilai " + option.value() + " sudah ada di opsi lain");
            }
            option.setOptionOrder(i + 1);
            option.setRequest(request);
            request.getOptions().add(option);
        }
        String recommended = blankToNull(recommendation) == null ? null : recommendation.trim();
        if (recommended != null && request.option(recommended).isEmpty()) {
            throw new IllegalArgumentException("Rekomendasi " + recommended + " bukan kunci opsi (A, B, ...)");
        }
        request.setRecommendation(recommended);
        request.setRecommendationNote(blankToNull(recommendationNote) == null ? null : recommendationNote.trim());
    }

    private static boolean validateAllowTyped(DecisionRequestType type, Boolean allowTypedValue) {
        if (type == DecisionRequestType.VALUE_CHOICE) {
            if (allowTypedValue == null) {
                throw new IllegalArgumentException("allowTypedValue wajib diisi untuk " + type);
            }
            return allowTypedValue;
        }
        if (Boolean.TRUE.equals(allowTypedValue)) {
            throw new IllegalArgumentException("allowTypedValue hanya untuk " + DecisionRequestType.VALUE_CHOICE);
        }
        return false;
    }

    private static void validateOptionCount(DecisionRequestType type, boolean allowTypedValue, int count) {
        if (count > OPTION_KEYS.length()) {
            throw new IllegalArgumentException("Maksimal " + OPTION_KEYS.length() + " opsi");
        }
        switch (type) {
            case JOURNAL_OPTIONS -> {
                if (count < 2) {
                    throw new IllegalArgumentException(type + " memerlukan minimal 2 opsi; satu usulan menggunakan "
                            + DecisionRequestType.PROPOSAL_REVIEW);
                }
            }
            case PROPOSAL_REVIEW -> {
                if (count != 1) {
                    throw new IllegalArgumentException(type + " memerlukan tepat 1 usulan");
                }
            }
            case VALUE_CHOICE -> {
                if (count == 0 && !allowTypedValue) {
                    throw new IllegalArgumentException(type + " tanpa opsi memerlukan allowTypedValue=true");
                }
            }
            case FREE_TEXT -> {
                if (count != 0) {
                    throw new IllegalArgumentException(type + " tidak memiliki opsi");
                }
            }
        }
    }

    private DecisionOption buildOption(DecisionRequestType type, OptionInput input, String key) {
        if (input == null) {
            throw new IllegalArgumentException("Opsi " + key + " kosong");
        }
        requireText(input.label(), "Opsi " + key + ": label");
        boolean hasJournal = input.journal() != null;
        boolean hasValue = blankToNull(input.value()) != null;
        boolean hasData = input.data() != null && !input.data().isEmpty();
        Map<String, Object> payload = new LinkedHashMap<>();
        switch (type) {
            case JOURNAL_OPTIONS -> {
                if (!hasJournal || hasValue || hasData) {
                    throw new IllegalArgumentException("Opsi " + key + ": " + type + " memerlukan journal saja");
                }
                payload.put(DecisionOption.JOURNAL, journalPayload(input.journal(), key));
            }
            case PROPOSAL_REVIEW -> {
                if (hasJournal == hasData || hasValue) {
                    throw new IllegalArgumentException("Usulan memerlukan journal atau data, salah satu");
                }
                if (hasJournal) {
                    payload.put(DecisionOption.JOURNAL, journalPayload(input.journal(), key));
                } else {
                    payload.put(DecisionOption.DATA, input.data());
                }
            }
            case VALUE_CHOICE -> {
                if (!hasValue || hasJournal || hasData) {
                    throw new IllegalArgumentException("Opsi " + key + ": " + type + " memerlukan value saja");
                }
                payload.put(DecisionOption.VALUE, input.value().trim());
            }
            case FREE_TEXT -> throw new IllegalStateException("unreachable");
        }
        DecisionOption option = new DecisionOption();
        option.setOptionKey(key);
        option.setLabel(input.label().trim());
        option.setDescription(blankToNull(input.description()) == null ? null : input.description().trim());
        option.setPayload(payload);
        return option;
    }

    private Map<String, Object> journalPayload(JournalInput journal, String key) {
        validateJournal(journal, key);
        List<Map<String, Object>> lines = new ArrayList<>();
        for (JournalEntryRequest.JournalLineRequest line : journal.lines()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put(ACCOUNT_ID, line.accountId().toString());
            row.put(DEBIT, line.debit().toPlainString());
            row.put(CREDIT, line.credit().toPlainString());
            lines.add(row);
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(TRANSACTION_DATE, journal.transactionDate().toString());
        payload.put(DESCRIPTION, journal.description().trim());
        payload.put(LINES, lines);
        return payload;
    }

    private void validateJournal(JournalInput journal, String key) {
        String prefix = "Opsi " + key + ": ";
        if (journal.transactionDate() == null) {
            throw new IllegalArgumentException(prefix + "tanggal jurnal wajib diisi");
        }
        requireText(journal.description(), prefix + "keterangan jurnal");
        Optional<FiscalPeriod> period = fiscalPeriodService.findByDate(journal.transactionDate());
        if (period.isEmpty()) {
            throw new IllegalArgumentException(prefix
                    + FiscalPeriodService.missingPeriodMessage(journal.transactionDate()));
        }
        if (!period.get().canPostJournalEntry()) {
            throw new IllegalArgumentException(prefix + "tanggal jurnal " + journal.transactionDate() + " jatuh di periode "
                    + period.get().getPeriodDisplayName() + " yang berstatus " + period.get().getStatus().getIndonesianName()
                    + "; jurnal hanya untuk periode terbuka");
        }
        if (journal.transactionDate().isAfter(LocalDate.now(ZoneId.systemDefault()))) {
            throw new IllegalArgumentException(prefix + "tanggal jurnal " + journal.transactionDate() + " di masa depan");
        }
        try {
            transactionApiService.validateJournalLines(journal.lines());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(prefix + e.getMessage(), e);
        }
    }

    @SuppressWarnings("unchecked")
    private static JournalInput journalOf(DecisionOption option) {
        Map<String, Object> journal = (Map<String, Object>) option.getPayload().get(DecisionOption.JOURNAL);
        List<Map<String, Object>> rows = (List<Map<String, Object>>) journal.get(LINES);
        List<JournalEntryRequest.JournalLineRequest> lines = rows.stream()
                .map(r -> new JournalEntryRequest.JournalLineRequest(UUID.fromString(r.get(ACCOUNT_ID).toString()),
                        new BigDecimal(r.get(DEBIT).toString()), new BigDecimal(r.get(CREDIT).toString())))
                .toList();
        return new JournalInput(LocalDate.parse(journal.get(TRANSACTION_DATE).toString()),
                journal.get(DESCRIPTION).toString(), lines);
    }

    private OptionView optionView(DecisionOption option, DecisionRequest request) {
        JournalView journal = null;
        if (option.hasJournal()) {
            JournalInput input = journalOf(option);
            Map<UUID, ChartOfAccount> accounts = chartOfAccountRepository.findAllById(
                            input.lines().stream().map(JournalEntryRequest.JournalLineRequest::accountId).toList())
                    .stream().collect(Collectors.toMap(ChartOfAccount::getId, a -> a));
            List<JournalLineView> lines = input.lines().stream().map(l -> {
                ChartOfAccount a = accounts.get(l.accountId());
                if (a == null) {
                    throw new IllegalStateException("Akun opsi " + option.getOptionKey() + " tidak ditemukan: " + l.accountId());
                }
                return new JournalLineView(a.getId(), a.getAccountCode(), a.getAccountName(),
                        a.getFiscalTreatment() == null ? null : a.getFiscalTreatment().getIndonesianName(),
                        l.debit(), l.credit());
            }).toList();
            BigDecimal total = input.lines().stream().map(JournalEntryRequest.JournalLineRequest::debit)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            journal = new JournalView(input.transactionDate(), input.description(), lines, total);
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) option.getPayload().get(DecisionOption.DATA);
        return new OptionView(option.getOptionKey(), option.getLabel(), option.getDescription(), journal,
                option.value(), data, option.getOptionKey().equals(request.getRecommendation()));
    }

    private static List<Map<String, Object>> optionsPayload(DecisionRequest request) {
        return request.getOptions().stream().map(o -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("key", o.getOptionKey());
            m.put("label", o.getLabel());
            m.putAll(o.getPayload());
            return m;
        }).toList();
    }

    private static List<Map<String, String>> contextLinks(List<LinkInput> links) {
        if (links == null) {
            return new ArrayList<>();
        }
        List<Map<String, String>> result = new ArrayList<>();
        for (LinkInput link : links) {
            if (link == null || blankToNull(link.label()) == null || blankToNull(link.url()) == null) {
                throw new IllegalArgumentException("Tautan konteks memerlukan label dan url");
            }
            String url = link.url().trim();
            if (!url.startsWith("/") || url.startsWith("//")) {
                throw new IllegalArgumentException("Tautan konteks harus berupa path aplikasi yang diawali /: " + url);
            }
            Map<String, String> m = new LinkedHashMap<>();
            m.put("label", link.label().trim());
            m.put("url", url);
            result.add(m);
        }
        return result;
    }

    private Optional<Transaction> pendingDraft(UUID requestId) {
        return linkRepository.findByRequestId(requestId).stream()
                .filter(l -> DecisionRequestTransaction.CREATED.equals(l.getLinkType()))
                .map(DecisionRequestTransaction::getTransaction)
                .filter(t -> t.getStatus() == TransactionStatus.DRAFT)
                .findFirst();
    }

    private void refuseWithDraft(DecisionRequest request, String action) {
        Optional<Transaction> draft = pendingDraft(request.getId());
        if (draft.isPresent()) {
            throw new IllegalStateException("Jawaban sudah membuat draft " + label(draft.get())
                    + "; hapus draft itu dulu sebelum permintaan " + action);
        }
    }

    private static String label(Transaction t) {
        return (t.getTransactionNumber() != null ? t.getTransactionNumber() : "draft " + t.getTransactionDate())
                + " (" + t.getDescription() + ")";
    }

    private DecisionRequest load(UUID id, Actor actor) {
        requireView(actor);
        DecisionRequest request = requestRepository.findWithOptions(id)
                .orElseThrow(() -> new EntityNotFoundException("Permintaan keputusan tidak ditemukan: " + id));
        if (!visibleTo(actor).contains(request.getVisibility())) {
            // Internal requests do not exist for the consultant
            throw new EntityNotFoundException("Permintaan keputusan tidak ditemukan: " + id);
        }
        return request;
    }

    private static Set<DecisionVisibility> visibleTo(Actor actor) {
        return actor.canManage() ? EnumSet.allOf(DecisionVisibility.class) : EnumSet.of(DecisionVisibility.CONSULTANT);
    }

    private static boolean mayAnswer(DecisionRequest request, Actor actor) {
        return request.getVisibility() == DecisionVisibility.INTERNAL ? actor.canManage() : actor.canAnswer();
    }

    private static void requireView(Actor actor) {
        if (!actor.canView()) {
            throw new org.springframework.security.access.AccessDeniedException("Tidak berhak melihat permintaan keputusan");
        }
    }

    private static void requireManage(Actor actor) {
        if (!actor.canManage()) {
            throw new org.springframework.security.access.AccessDeniedException("Tidak berhak mengelola permintaan keputusan");
        }
    }

    private void appendEvent(DecisionRequest request, DecisionEventType type, String content,
                             Map<String, Object> payload, UUID transactionId, Actor actor) {
        DecisionRequestEvent event = new DecisionRequestEvent();
        event.setRequest(request);
        event.setEventType(type);
        event.setContent(content);
        event.setPayload(payload);
        event.setTransactionId(transactionId);
        event.setCreatedBy(actor.username());
        eventRepository.save(event);
    }

    private static void requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " wajib diisi");
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private static String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }
}
