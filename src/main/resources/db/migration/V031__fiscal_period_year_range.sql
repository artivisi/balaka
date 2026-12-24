-- Posting requires a fiscal period for the transaction's month. Transactions accept any year from
-- 2000 and their numbers carry a four-digit year, so periods accept the same range.
ALTER TABLE fiscal_periods DROP CONSTRAINT chk_fiscal_year;
ALTER TABLE fiscal_periods ADD CONSTRAINT chk_fiscal_year CHECK (year BETWEEN 2000 AND 9999);
