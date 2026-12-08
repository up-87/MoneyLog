-- How an account usually pays, taken by every new entry until another way is chosen for it.
ALTER TABLE money_settings ADD COLUMN default_payment VARCHAR(16);
ALTER TABLE money_settings ADD CONSTRAINT chk_money_settings_payment
    CHECK (default_payment IS NULL OR default_payment IN ('CASH', 'CARD', 'TRANSFER', 'DIRECT_DEBIT', 'OTHER'));
