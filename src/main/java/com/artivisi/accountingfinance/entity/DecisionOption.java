package com.artivisi.accountingfinance.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.Map;
import java.util.UUID;

/**
 * One answer option of a decision request. payload: {"journal": {transactionDate, description, lines: [{accountId,
 * debit, credit}]}}, {"value": "..."} or {"data": {...}} (structured data Balaka stores and never executes).
 */
@Entity
@Table(name = "decision_options")
@Getter
@Setter
public class DecisionOption {

    public static final String JOURNAL = "journal";
    public static final String VALUE = "value";
    public static final String DATA = "data";

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "id_request", nullable = false)
    private DecisionRequest request;

    @Column(name = "option_key", nullable = false, length = 10)
    private String optionKey;

    @Column(name = "option_order", nullable = false)
    private Integer optionOrder;

    @Column(name = "label", nullable = false, length = 255)
    private String label;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> payload;

    public boolean hasJournal() {
        return payload.containsKey(JOURNAL);
    }

    public String value() {
        Object value = payload.get(VALUE);
        return value == null ? null : value.toString();
    }
}
