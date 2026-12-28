# skilltree

Self-hosted skill trees for AI agents. Organise `SKILL.md` files into trees of folders and edit them in the browser. Keep per-tree secrets encrypted, and serve the trees to any MCP client.

- **Interactive tree**: drag and drop, inline rename, context menu, keyboard navigation and filtering.
- **Skill editor**: Markdown editor with save (Ctrl+S), undo/redo, revision history, preview and conflict detection.
- **Per-tree secrets**: values are encrypted with AES-256-GCM. Reference one in a skill as `${{ secrets.NAME }}`.
- **MCP server**: Streamable HTTP at `/mcp` with personal API tokens.
- **REST API**: under `/api`.
- **Storage**: PostgreSQL, with the schema managed by Flyway.

Stack: Java 25, Spring Boot 4.2, Spring Security 7, Thymeleaf, Maven, PostgreSQL 16.

## Quick start (Docker Compose)

```bash
cp .env.example .env
# Fill in .env: a DB password, a master key (openssl rand -base64 32) and an admin password (12+ characters).
docker compose up -d --build
open http://localhost:8080
```

On first start with an empty database, skilltree creates the admin user and imports the 41 bundled skills into a **Built-in skills** tree. Set `SKILLTREE_SEED_BUILT_INS=false` to skip the import (with Compose, also add it to the app's `environment` in `docker-compose.yml`).

## Local development

You need JDK 25 and a local PostgreSQL 16.

```bash
createuser -P skilltree                      # password: skilltree
createdb -O skilltree skilltree
createdb -O skilltree skilltree_test

export SKILLTREE_MASTER_KEY=$(openssl rand -base64 32)
export SKILLTREE_ADMIN_USERNAME=admin SKILLTREE_ADMIN_PASSWORD='choose-a-long-one'
./mvnw spring-boot:run
```

`./mvnw verify` runs the test suite against `skilltree_test`. To point it elsewhere, set `SKILLTREE_TEST_DB_URL`.

## Configuration

| Variable | Default | Purpose |
|---|---|---|
| `SKILLTREE_DB_URL` | `jdbc:postgresql://localhost:5432/skilltree` | JDBC URL |
| `SKILLTREE_DB_USER` / `SKILLTREE_DB_PASSWORD` | `skilltree` / `skilltree` | Database credentials |
| `SKILLTREE_MASTER_KEY` | **required** | Base64 32-byte key that encrypts secrets. Startup fails without it. |
| `SKILLTREE_ADMIN_USERNAME` / `SKILLTREE_ADMIN_PASSWORD` | empty | First admin. Only read while there are no users. |
| `SKILLTREE_SEED_BUILT_INS` | `true` | Import the bundled skills for the first admin |
| `SKILLTREE_PREVIOUS_MASTER_KEYS` | empty | Old master keys, comma-separated, for rotation |
| `SKILLTREE_GIT_ALLOWED_HOSTS` | `github.com,gitlab.com,bitbucket.org` | Hosts that Git sync may fetch from |
| `SKILLTREE_OIDC_ISSUER`, `_CLIENT_ID`, `_CLIENT_SECRET` | empty | Single sign-on; off without an issuer |
| `SKILLTREE_OIDC_AUTO_CREATE` | `false` | Create an account on first sign-on |
| `SKILLTREE_SECURE_COOKIES` | `false` | Set `true` behind HTTPS |
| `SKILLTREE_PORT` | `8080` | HTTP port |

Back up the master key together with the database. If the key is lost, the stored secrets cannot be recovered.

## Using secrets in skills

Add secrets on a tree's **Secrets** tab, then reference them in any skill of that tree:

```markdown
Call the deploy API with header `Authorization: Bearer ${{ secrets.DEPLOY_TOKEN }}`.
```

- The editor highlights references and warns about names the tree doesn't define. The **Secret** button inserts a reference.
- Values can't be read back through the UI or the list endpoints. They are only substituted when an MCP or API client reads the skill (`get_skill`, `resources/read`, `GET /api/skills/{id}/rendered`).
- Each value has its own nonce. The ciphertext is bound to its tree and name, so a row copied to another tree or renamed fails to decrypt.

## Connecting an MCP client

1. Create a token under **Settings → API tokens**. It is shown only once.
2. Add a Streamable HTTP server:

```json
{
  "mcpServers": {
    "skilltree": {
      "type": "http",
      "url": "http://localhost:8080/mcp",
      "headers": { "Authorization": "Bearer st_..." }
    }
  }
}
```

The server offers these tools:

| Tool | What it does |
|---|---|
| `list_trees` | Lists your trees (slugs) |
| `list_skills` | Lists every skill in a tree, with its path and description |
| `search_skills` | Full-text search across your skills |
| `get_skill` | Returns the skill file, with secrets filled in for the tree's owner |
| `create_skill` | Creates a skill (agent-write tokens only) |
| `update_skill` | Replaces a skill (agent-write tokens only) |

A tree shared with you has the slug `owner~slug`.

Each skill is also exposed as a resource at `skilltree://<tree-slug>/<path>`.

The transport is stateless JSON-RPC over `POST /mcp` and answers with JSON (no SSE stream). It supports protocol versions `2025-06-18`, `2025-03-26` and `2024-11-05`.

## REST API

All endpoints are limited to trees the caller owns or has been given. Authenticate with `Authorization: Bearer st_...`, or a browser session plus CSRF header.

```
GET    /api/trees                         POST /api/trees            PATCH/DELETE /api/trees/{id}
GET    /api/trees/{id}/nodes              POST /api/trees/{id}/nodes {parentId, kind: FOLDER|SKILL, name, content?}
PATCH  /api/nodes/{id} {name}             POST /api/nodes/{id}/move {parentId, position}   DELETE /api/nodes/{id}
GET    /api/skills/{id}                   PUT  /api/skills/{id} {content, version}  → 409 if version is stale
GET    /api/skills/{id}/revisions         GET  /api/skills/{id}/revisions/{n}
GET    /api/skills/{id}/rendered          (secrets substituted)
GET    /api/skills/{id}/revisions/{n}/diff
POST   /api/skills/{id}/revisions/{n}/restore {version}
GET    /api/search?q=&treeId=
GET    /api/trees/{id}/shares             PUT /api/trees/{id}/shares/{user} {role: READ|WRITE}   DELETE …/{user}
GET    /api/trees/{id}/export             POST /api/trees/{id}/import?overwrite= (application/zip)
POST   /api/trees/{id}/import-built-ins   POST /api/trees/{id}/git-sync {url, branch, path, tokenSecret}
GET    /api/trees/{id}/audit
GET    /api/trees/{id}/secrets            PUT  /api/trees/{id}/secrets/{NAME} {value}   DELETE …/{NAME}
```

Errors are RFC 9457 problem details. Trees you cannot see return 404; actions your role does not allow return 403. Read-only tokens get 403 on anything but `GET`.

## Security model

- **Passwords**: bcrypt hashes. The minimum length is 12. Logins lock for 15 minutes after 5 failures per username, counted in the database.
- **Sharing**: only a tree's owner receives secret values, manages secrets and shares the tree. Give edit access only to people you trust: they can change the instructions your agents follow, including which secrets a skill references.
- **Tokens**: read-only, read/write or agent-write, with optional expiry. A read-only token still receives your secrets when it reads your skills.
- **Sessions**: HttpOnly, SameSite=Lax cookies. The session ID rotates at login. Every browser write needs a CSRF token.
- **API tokens**: random 256-bit tokens. Only their SHA-256 hash is stored, and revocation takes effect immediately. `/mcp` accepts only tokens, never a browser session.
- **Secrets**: AES-256-GCM with the master key from the environment. Values never come back from list endpoints or appear in pages.
- **Headers**: a strict CSP (`script-src 'self'`, no inline script, no CDNs), `X-Frame-Options: DENY` and `Referrer-Policy: same-origin`. All front-end assets are served from the jar as WebJars.
- **Access**: every query checks ownership or a share; anything else answers 404.

## Project layout

```
src/main/java/com/munafsheikh/skilltree/
  domain/    JPA entities          repo/      Spring Data repositories
  service/   trees, nodes, skills, secrets, users, tokens, built-in import
  security/  filter chains, bearer tokens, login throttle
  crypto/    AES-GCM secret cipher
  web/       REST API and Thymeleaf page controllers
  mcp/       MCP endpoint and tools
src/main/resources/
  db/migration/        Flyway SQL
  templates/, static/  Thymeleaf pages, CSS, ES modules
  built-in-skills/     bundled SKILL.md files
```

## Documentation

- [Build and test](docs/BUILD_AND_TEST.md)
- [Deployment](docs/DEPLOYMENT.md)
- [Extending](docs/EXTENDING.md)
- [Roadmap](docs/ROADMAP.md)
- [Contributing](CONTRIBUTING.md)
