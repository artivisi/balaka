-- JE-YYYY-NNNN numbers come from one place from now on: the JOURNAL row of transaction_sequences.
-- Manual journals used to take MAX(journal_number) + 1 without advancing that row, so the row
-- can be behind. Each year's row is raised to the highest number already present.
WITH used AS (
    SELECT split_part(journal_number, '-', 2)::INTEGER AS year,
           MAX(split_part(journal_number, '-', 3)::INTEGER) AS last_number
    FROM journal_entries
    WHERE journal_number ~ '^JE-[0-9]{4}-[0-9]{1,9}(-[0-9]+)?$'
    GROUP BY 1
)
INSERT INTO transaction_sequences (id, sequence_type, prefix, year, last_number)
SELECT gen_random_uuid(), 'JOURNAL', 'JE', year, last_number
FROM used
ON CONFLICT (sequence_type, year) DO UPDATE
    SET last_number = GREATEST(transaction_sequences.last_number, EXCLUDED.last_number),
        updated_at = NOW();
