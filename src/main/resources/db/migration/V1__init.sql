CREATE TABLE app_users (
    id            BIGSERIAL PRIMARY KEY,
    username      VARCHAR(64)  NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    role          VARCHAR(16)  NOT NULL CHECK (role IN ('ADMIN', 'USER')),
    enabled       BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- Only a SHA-256 of each token is stored; the plaintext is shown once at creation.
CREATE TABLE api_tokens (
    id           BIGSERIAL PRIMARY KEY,
    user_id      BIGINT      NOT NULL REFERENCES app_users (id) ON DELETE CASCADE,
    name         VARCHAR(64) NOT NULL,
    token_hash   VARCHAR(64)    NOT NULL UNIQUE,
    token_prefix VARCHAR(16) NOT NULL,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_used_at TIMESTAMPTZ,
    revoked      BOOLEAN     NOT NULL DEFAULT FALSE
);
CREATE INDEX api_tokens_user_idx ON api_tokens (user_id);

CREATE TABLE skill_trees (
    id          BIGSERIAL PRIMARY KEY,
    owner_id    BIGINT       NOT NULL REFERENCES app_users (id) ON DELETE CASCADE,
    name        VARCHAR(100) NOT NULL,
    slug        VARCHAR(100) NOT NULL,
    description VARCHAR(500),
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT skill_trees_owner_slug_uk UNIQUE (owner_id, slug)
);

-- A tree is folders and skills. Only skills carry content.
CREATE TABLE tree_nodes (
    id         BIGSERIAL PRIMARY KEY,
    tree_id    BIGINT       NOT NULL REFERENCES skill_trees (id) ON DELETE CASCADE,
    parent_id  BIGINT       REFERENCES tree_nodes (id) ON DELETE CASCADE,
    kind       VARCHAR(8)   NOT NULL CHECK (kind IN ('FOLDER', 'SKILL')),
    name       VARCHAR(100) NOT NULL,
    position   INT          NOT NULL DEFAULT 0,
    content    TEXT,
    version    BIGINT       NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT tree_nodes_content_ck CHECK (kind = 'SKILL' OR content IS NULL)
);
CREATE UNIQUE INDEX tree_nodes_sibling_name_uk ON tree_nodes (tree_id, COALESCE(parent_id, 0), lower(name));
CREATE INDEX tree_nodes_parent_idx ON tree_nodes (tree_id, parent_id, position);
CREATE INDEX tree_nodes_search_idx ON tree_nodes
    USING GIN (to_tsvector('english', name || ' ' || COALESCE(content, '')));

CREATE TABLE skill_revisions (
    id         BIGSERIAL PRIMARY KEY,
    node_id    BIGINT      NOT NULL REFERENCES tree_nodes (id) ON DELETE CASCADE,
    revision   INT         NOT NULL,
    content    TEXT        NOT NULL,
    created_by VARCHAR(64) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT skill_revisions_uk UNIQUE (node_id, revision)
);

-- Values are AES-256-GCM ciphertext. The AAD binds each ciphertext to its tree and name.
CREATE TABLE tree_secrets (
    id         BIGSERIAL PRIMARY KEY,
    tree_id    BIGINT      NOT NULL REFERENCES skill_trees (id) ON DELETE CASCADE,
    name       VARCHAR(64) NOT NULL CHECK (name ~ '^[A-Z][A-Z0-9_]*$'),
    ciphertext BYTEA       NOT NULL,
    nonce      BYTEA       NOT NULL,
    key_id     VARCHAR(16) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT tree_secrets_uk UNIQUE (tree_id, name)
);
