-- The bell tells an account when its spending of the month reaches 80 % and 100 % of a budget: the
-- monthly budget of a category, or the account's own. The subject names the month, the share reached
-- and the category, none for the account's budget.
ALTER TABLE notifications DROP CONSTRAINT chk_notification_type;
ALTER TABLE notifications DROP CONSTRAINT chk_notification_details;
ALTER TABLE notifications ADD CONSTRAINT chk_notification_type CHECK (type IN ('TERMS_WITHDRAWN', 'BUDGET_REACHED'));
ALTER TABLE notifications ADD CONSTRAINT chk_notification_details CHECK (
    (type = 'TERMS_WITHDRAWN' AND subject ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$')
    OR (type = 'BUDGET_REACHED' AND subject ~ '^[0-9]{4}-[0-9]{2}\|(80|100)\|([0-9a-f-]{36})?$')
);

-- Which of those the account was told already, so each is told once a month, even after the
-- notification was thrown away. scope is the category's id, or ACCOUNT for the account's budget.
CREATE TABLE budget_alerts (
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    scope VARCHAR(36) NOT NULL,
    period CHAR(7) NOT NULL,
    share SMALLINT NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (user_id, scope, period, share),
    CONSTRAINT chk_budget_alert_level CHECK (share IN (80, 100))
);

-- Whether the account wants to be told; it does until it says otherwise.
ALTER TABLE money_settings ADD COLUMN budget_alerts BOOLEAN NOT NULL DEFAULT TRUE;
