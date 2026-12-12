package com.artivisi.accountingfinance.entity;

import com.artivisi.accountingfinance.enums.DecisionAnswerKind;
import com.artivisi.accountingfinance.enums.DecisionRequestStatus;
import com.artivisi.accountingfinance.enums.DecisionRequestType;
import com.artivisi.accountingfinance.enums.DecisionSubjectType;
import com.artivisi.accountingfinance.enums.DecisionVisibility;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * A question for the consultant (issue #69), raised against a subject, answered by choosing an option, entering a
 * value, accepting or correcting a proposal, or in free text. Status and answer change only through
 * {@code DecisionRequestService}, which appends the matching {@link DecisionRequestEvent}.
 */
@Entity
@Table(name = "decision_requests")
@SQLRestriction("deleted_at IS NULL")
@Getter
@Setter
public class DecisionRequest extends BaseEntity {

    @Enumerated(EnumType.STRING)
    @Column(name = "request_type", nullable = false, length = 30, updatable = false)
    private DecisionRequestType requestType;

    @Enumerated(EnumType.STRING)
    @Column(name = "subject_type", nullable = false, length = 30, updatable = false)
    private DecisionSubjectType subjectType;

    @Column(name = "subject_id", updatable = false)
    private UUID subjectId;

    @Column(name = "subject_ref", length = 50, updatable = false)
    private String subjectRef;

    @Column(name = "subject_label", nullable = false, length = 255)
    private String subjectLabel;

    @Column(name = "subject_fingerprint", nullable = false, length = 255)
    private String subjectFingerprint;

    @Column(name = "title", nullable = false, length = 255)
    private String title;

    @Column(name = "context", nullable = false, columnDefinition = "TEXT")
    private String context;

    /** [{label, url}]: records the consultant should open to answer against the ledger. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "context_links", nullable = false, columnDefinition = "jsonb")
    private List<Map<String, String>> contextLinks = new ArrayList<>();

    @Column(name = "recommendation", length = 10)
    private String recommendation;

    @Column(name = "recommendation_note", columnDefinition = "TEXT")
    private String recommendationNote;

    @Enumerated(EnumType.STRING)
    @Column(name = "visibility", nullable = false, length = 20)
    private DecisionVisibility visibility;

    @Column(name = "allow_typed_value", nullable = false)
    private boolean allowTypedValue;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private DecisionRequestStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "answer_kind", length = 20)
    private DecisionAnswerKind answerKind;

    @Column(name = "answer_option", length = 10)
    private String answerOption;

    @Column(name = "answer_value", columnDefinition = "TEXT")
    private String answerValue;

    @Column(name = "answer_text", columnDefinition = "TEXT")
    private String answerText;

    @Column(name = "answered_by", length = 100)
    private String answeredBy;

    @Column(name = "answered_at")
    private LocalDateTime answeredAt;

    @Column(name = "executed_by", length = 100)
    private String executedBy;

    @Column(name = "executed_at")
    private LocalDateTime executedAt;

    @OneToMany(mappedBy = "request", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("optionOrder ASC")
    private List<DecisionOption> options = new ArrayList<>();

    public Optional<DecisionOption> option(String key) {
        return options.stream().filter(o -> o.getOptionKey().equals(key)).findFirst();
    }

    public void clearAnswer() {
        answerKind = null;
        answerOption = null;
        answerValue = null;
        answerText = null;
        answeredBy = null;
        answeredAt = null;
    }

    /** OPEN or REOPENED: waiting for an answer. */
    public boolean isAwaitingAnswer() {
        return status == DecisionRequestStatus.OPEN || status == DecisionRequestStatus.REOPENED;
    }
}
