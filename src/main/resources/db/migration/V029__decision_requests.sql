-- =============================================
-- V029: Consultant decision requests (issue #69, first part)
--
-- 1. decision_requests: a question raised against a subject (transaction, account, tax-check line, fiscal
--    adjustment, tax filing) with a type, answer options and a status. subject_fingerprint is the subject's state
--    when the request was created or last revised; an answer is refused when the subject no longer matches.
-- 2. decision_options: the options of a request. payload holds a journal (JOURNAL_OPTIONS, PROPOSAL_REVIEW), a
--    value (VALUE_CHOICE) or structured data Balaka stores and never executes (PROPOSAL_REVIEW).
-- 3. decision_request_events: append-only history (created, answered, draft created, executed, challenged,
--    revised, comment, ...). The database refuses UPDATE and DELETE.
-- 4. decision_request_transactions: transactions produced by a request: the draft created from the chosen option
--    (CREATED) or a transaction the preparer links after carrying out a free-text answer (LINKED).
-- 5. decisions:read and decisions:write for device-flow tokens holding tax-filings:write.
-- =============================================

CREATE TABLE decision_requests (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    row_version BIGINT NOT NULL DEFAULT 0,
    request_type VARCHAR(30) NOT NULL,
    subject_type VARCHAR(30) NOT NULL,
    subject_id UUID,
    subject_ref VARCHAR(50),
    subject_label VARCHAR(255) NOT NULL,
    subject_fingerprint VARCHAR(255) NOT NULL,
    title VARCHAR(255) NOT NULL,
    context TEXT NOT NULL,
    context_links JSONB NOT NULL,
    recommendation VARCHAR(10),
    recommendation_note TEXT,
    visibility VARCHAR(20) NOT NULL,
    allow_typed_value BOOLEAN NOT NULL,
    status VARCHAR(20) NOT NULL,
    answer_kind VARCHAR(20),
    answer_option VARCHAR(10),
    answer_value TEXT,
    answer_text TEXT,
    answered_by VARCHAR(100),
    answered_at TIMESTAMP,
    executed_by VARCHAR(100),
    executed_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    created_by VARCHAR(100),
    updated_by VARCHAR(100),
    deleted_at TIMESTAMP,
    CONSTRAINT chk_decision_request_type CHECK (request_type IN ('JOURNAL_OPTIONS', 'PROPOSAL_REVIEW', 'VALUE_CHOICE', 'FREE_TEXT')),
    CONSTRAINT chk_decision_subject_type CHECK (subject_type IN ('TRANSACTION', 'ACCOUNT', 'TAX_CHECK_LINE', 'FISCAL_ADJUSTMENT', 'TAX_FILING')),
    CONSTRAINT chk_decision_subject_key CHECK (
        (subject_type = 'TAX_CHECK_LINE' AND subject_ref IS NOT NULL AND subject_id IS NULL)
        OR (subject_type <> 'TAX_CHECK_LINE' AND subject_id IS NOT NULL AND subject_ref IS NULL)),
    CONSTRAINT chk_decision_visibility CHECK (visibility IN ('CONSULTANT', 'INTERNAL')),
    CONSTRAINT chk_decision_status CHECK (status IN ('OPEN', 'ANSWERED', 'EXECUTED', 'REJECTED', 'REOPENED', 'WITHDRAWN')),
    CONSTRAINT chk_decision_answer_kind CHECK (answer_kind IS NULL
        OR answer_kind IN ('OPTION', 'VALUE', 'ACCEPT', 'CORRECTION', 'TEXT', 'REJECT'))
);

CREATE INDEX idx_decision_requests_status ON decision_requests (status);
CREATE INDEX idx_decision_requests_subject ON decision_requests (subject_type, subject_id);
CREATE INDEX idx_decision_requests_subject_ref ON decision_requests (subject_type, subject_ref);

CREATE TABLE decision_options (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    id_request UUID NOT NULL REFERENCES decision_requests (id),
    option_key VARCHAR(10) NOT NULL,
    option_order INTEGER NOT NULL,
    label VARCHAR(255) NOT NULL,
    description TEXT,
    payload JSONB NOT NULL,
    CONSTRAINT uk_decision_option_key UNIQUE (id_request, option_key)
);

CREATE INDEX idx_decision_options_request ON decision_options (id_request);

CREATE TABLE decision_request_events (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    id_request UUID NOT NULL REFERENCES decision_requests (id),
    event_type VARCHAR(30) NOT NULL,
    content TEXT,
    payload JSONB,
    -- No foreign key: a draft referenced here can still be deleted; the event keeps its number in content
    id_transaction UUID,
    created_by VARCHAR(100) NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE INDEX idx_decision_request_events_request ON decision_request_events (id_request, created_at);

CREATE FUNCTION decision_request_events_append_only() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'Riwayat permintaan keputusan tidak dapat diubah atau dihapus';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_decision_request_events_append_only BEFORE UPDATE OR DELETE ON decision_request_events
    FOR EACH ROW EXECUTE FUNCTION decision_request_events_append_only();

CREATE TABLE decision_request_transactions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    id_request UUID NOT NULL REFERENCES decision_requests (id),
    id_transaction UUID NOT NULL REFERENCES transactions (id) ON DELETE CASCADE,
    link_type VARCHAR(20) NOT NULL,
    created_by VARCHAR(100) NOT NULL,
    created_at TIMESTAMP NOT NULL,
    CONSTRAINT chk_decision_link_type CHECK (link_type IN ('CREATED', 'LINKED')),
    CONSTRAINT uk_decision_request_transaction UNIQUE (id_request, id_transaction)
);

CREATE INDEX idx_decision_request_transactions_tx ON decision_request_transactions (id_transaction);

UPDATE device_tokens t
   SET scopes = t.scopes || ',decisions:read,decisions:write'
 WHERE t.scopes IS NOT NULL
   AND NOT EXISTS (SELECT 1 FROM api_clients c WHERE c.client_id = t.client_id)
   AND (',' || t.scopes || ',') LIKE '%,tax-filings:write,%'
   AND (',' || t.scopes || ',') NOT LIKE '%,decisions:read,%';
