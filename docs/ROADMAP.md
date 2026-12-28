# Roadmap

Proposals, not commitments. Open an issue before starting anything large.

## Fix first

- Escape `%` and `_` in search: searching for `%` currently returns every skill.
- Make the Docker health check follow `SKILLTREE_PORT`.
- Pass `SKILLTREE_SEED_BUILT_INS` through `docker-compose.yml`.
- Take the MCP `serverInfo` version from the build instead of a hard-coded string.

## Near term

- Browser end-to-end tests in CI.
- Admin password reset and user deletion.
- Import and export of trees as folders of `SKILL.md` files.
- Master key rotation, using the key id already stored with each secret.

## Medium term

- Sharing trees between users, with read and write roles.
- MCP tools that write skills, gated by token scope.
- Expiring and scoped API tokens.
- Revision diff and restore.
- Opt-in import of new built-in skills after an upgrade.

## Longer term

- Single sign-on (OIDC).
- Shared login throttling for running several instances.
- Sync a tree with a Git repository.
- Audit log of secret access.
