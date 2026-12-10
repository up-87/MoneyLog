-- Money put aside (a savings account, a depot, a savings plan) and taken back from there: neither
-- spent nor received, so an entry or a recurrence may be either. Categories stay for spending and
-- income; the payee tells where the money went.
ALTER TABLE entries DROP CONSTRAINT chk_entry_kind;
ALTER TABLE entries ADD CONSTRAINT chk_entry_kind CHECK (kind IN ('EXPENSE', 'INCOME', 'SAVING', 'WITHDRAWAL'));
ALTER TABLE recurrences DROP CONSTRAINT chk_recurrence_kind;
ALTER TABLE recurrences ADD CONSTRAINT chk_recurrence_kind CHECK (kind IN ('EXPENSE', 'INCOME', 'SAVING', 'WITHDRAWAL'));
