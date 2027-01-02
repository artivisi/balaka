-- Upload import (web and API) runs only inside a window that a user with DATA_IMPORT opens
-- for a stated number of minutes. A window ends at expires_at, or earlier when closed_at is set.
CREATE TABLE data_import_windows (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    opened_by VARCHAR(100) NOT NULL,
    opened_at TIMESTAMP NOT NULL,
    expires_at TIMESTAMP NOT NULL,
    closed_at TIMESTAMP,
    closed_by VARCHAR(100),
    CONSTRAINT chk_data_import_windows_range CHECK (expires_at > opened_at),
    CONSTRAINT chk_data_import_windows_closed CHECK ((closed_at IS NULL) = (closed_by IS NULL))
);

CREATE INDEX idx_data_import_windows_expires ON data_import_windows (expires_at);
