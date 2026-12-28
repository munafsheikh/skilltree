ALTER TABLE app_users ADD COLUMN auth_epoch INT NOT NULL DEFAULT 0;
ALTER TABLE app_users ADD COLUMN oidc_issuer VARCHAR(255);
ALTER TABLE app_users ADD COLUMN oidc_subject VARCHAR(255);
CREATE UNIQUE INDEX app_users_oidc_uk ON app_users (oidc_issuer, oidc_subject);

-- Existing tokens keep their REST access; only AGENT_WRITE may use the MCP write tools.
ALTER TABLE api_tokens ADD COLUMN scope VARCHAR(16) NOT NULL DEFAULT 'WRITE'
    CHECK (scope IN ('READ', 'WRITE', 'AGENT_WRITE'));
ALTER TABLE api_tokens ADD COLUMN expires_at TIMESTAMPTZ;

CREATE TABLE tree_shares (
    id      BIGSERIAL PRIMARY KEY,
    tree_id BIGINT     NOT NULL REFERENCES skill_trees (id) ON DELETE CASCADE,
    user_id BIGINT     NOT NULL REFERENCES app_users (id) ON DELETE CASCADE,
    role    VARCHAR(8) NOT NULL CHECK (role IN ('READ', 'WRITE')),
    CONSTRAINT tree_shares_uk UNIQUE (tree_id, user_id)
);
CREATE INDEX tree_shares_user_idx ON tree_shares (user_id);

CREATE TABLE login_failures (
    username     VARCHAR(255) PRIMARY KEY,
    failures     INT          NOT NULL,
    window_start TIMESTAMPTZ  NOT NULL
);

CREATE TABLE secret_audit (
    id          BIGSERIAL PRIMARY KEY,
    tree_id     BIGINT      NOT NULL REFERENCES skill_trees (id) ON DELETE CASCADE,
    username    VARCHAR(64) NOT NULL,
    action      VARCHAR(8)  NOT NULL CHECK (action IN ('SET', 'DELETE', 'READ')),
    secret_name VARCHAR(64) NOT NULL,
    via         VARCHAR(8)  NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX secret_audit_tree_idx ON secret_audit (tree_id, id DESC);
