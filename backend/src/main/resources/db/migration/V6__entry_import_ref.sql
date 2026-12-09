-- An entry imported from a bank statement keeps the fingerprint of the statement's row, so the same
-- row, in this file or a later one covering the same days, is never imported twice.
ALTER TABLE entries ADD COLUMN import_ref VARCHAR(64);
CREATE UNIQUE INDEX idx_entries_user_import_ref ON entries(user_id, import_ref);
