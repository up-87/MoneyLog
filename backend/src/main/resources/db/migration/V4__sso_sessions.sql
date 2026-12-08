-- The sessions of the federation this app issued (LogLib's SsoSessions): one sign-in for every app
-- under the same domain. Only the secret's hash is kept; the id is the refresh family in every app.
CREATE TABLE sso_sessions (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    token_hash VARCHAR(255) NOT NULL UNIQUE,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_sso_sessions_user ON sso_sessions(user_id);
