# Extending skilltree

## Architecture

```
Browser  -> web/ui (Thymeleaf pages) + static/js -> web/api (REST) --+
API token ------------------------------------------> web/api -------+-> service -> repo -> PostgreSQL
MCP client -----------------------------------------> mcp -----------+      |
                                                                          crypto
```

- Controllers and MCP tools stay thin; rules live in `service/`.
- Every service call takes the caller's id and asks `TreeService.require` for `READ`, `WRITE` or `OWNER`. Invisible trees throw `NotFoundException`; insufficient roles throw `ForbiddenException`.
- `security/SecurityConfig` has two chains: a stateless token chain (`/mcp`, and `/api` with a bearer token) and a session chain with CSRF for everything else.

Tables (`db/migration`): `tree_shares`, `login_failures`, `secret_audit`, `app_users`, `api_tokens`, `skill_trees`, `tree_nodes` (folders and skills), `skill_revisions`, `tree_secrets`.

## Built-in skills

Add `src/main/resources/built-in-skills/<folder>/<skill-name>/SKILL.md`:

```markdown
---
name: My Skill
description: What it does and when to use it.
version: 1.0.0
tags: [example]
---

# My Skill
```

The directory holding `SKILL.md` becomes the skill, and its parents become folders. They are imported only when the first admin is created, so test with an empty database.

## MCP tool

1. Add a definition to `McpTools.DEFINITIONS` (name, description, input schema).
2. Add a `case` to `McpTools.run`, passing `user.id()` to the service. Tools that change data go in `WRITE_DEFINITIONS` and must check `user.mayWriteViaMcp()`.
3. Throw `BadRequestException` or `NotFoundException` for user errors; they are returned with `isError: true`.
4. Test it in `McpTest` and add it to the README table.

A new JSON-RPC method goes in the `switch` in `McpController`.

## REST endpoint

Add it to `web/api/TreeApi`, take `@AuthenticationPrincipal SkilltreeUser`, and put the logic in a service. `ApiExceptionHandler` turns service exceptions into problem details. Test ownership as well as the happy path.

## Database change

Add `src/main/resources/db/migration/V<n>__<description>.sql` and update the entity in `domain/`. Never edit a released migration. Startup fails if entities and schema disagree.

## Pages and front end

- Server-rendered forms must use `th:action`, not `action`. Only `th:action` adds the CSRF token; without it the POST returns 403.
- Browser JavaScript is plain ES modules in `static/js`, with no build step. Use `api.js` for calls.
- The CSP allows same-origin scripts only: no inline `<script>` and no CDNs. Add libraries as WebJars in `pom.xml`.

## Limits

| Item | Limit |
|---|---|
| Skill content | 524,288 characters |
| Secret value | 16,384 characters |
| Node and tree names | 100 characters |
| Revisions kept per skill | 100 (`skilltree.revisions-kept`); the history list shows 50 |
| MCP search results | 20 |
