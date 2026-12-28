# Build and test

## Requirements

- JDK 25 (`JAVA_HOME` must point at it; older JDKs cannot compile the project)
- PostgreSQL 16
- Maven is not required: use the bundled `./mvnw`
- Docker, only to build the image

## Database setup

```bash
createuser -P skilltree                      # password: skilltree
createdb -O skilltree skilltree              # for running the app
createdb -O skilltree skilltree_test         # for tests
```

Flyway creates the schema on startup, and Hibernate only validates it (`ddl-auto: validate`).

## Run locally

```bash
export SKILLTREE_MASTER_KEY=$(openssl rand -base64 32)
export SKILLTREE_ADMIN_USERNAME=admin SKILLTREE_ADMIN_PASSWORD='choose-a-long-one'
./mvnw spring-boot:run
```

Save the master key. Secrets written with one key cannot be read with another.

Open <http://localhost:8080>. `GET /actuator/health` returns `{"status":"UP",...}` when ready.

## Test

```bash
./mvnw verify                          # compile, test, package
./mvnw test -Dtest=McpTest             # one class
./mvnw test -Dtest='SecurityTest#mcpRequiresABearerTokenNotASession'
```

Tests run against a real PostgreSQL database, `skilltree_test` by default. Override it with `SKILLTREE_TEST_DB_URL`, `SKILLTREE_DB_USER` and `SKILLTREE_DB_PASSWORD`.

| Test class | Covers |
|---|---|
| `web/SecurityTest` | Login, lockout, CSRF, ownership, tokens, CSP, admin role |
| `mcp/McpTest` | MCP protocol, tools and resources |
| `service/SkillAndSecretTest` | Saving, revisions, search, secrets |
| `service/TreeStructureTest` | Create, rename, move and delete |
| `service/BacklogTest`, `web/BacklogWebTest` | Sharing, token scopes, import/export, Git sync, key rotation, audit, SSO account rules |
| `service/TextRulesTest` | Names, frontmatter, secret placeholders |
| `crypto/SecretCipherTest` | AES-GCM encryption |

`@IntegrationTest` starts the full context with MockMvc and rolls back each test. 

## Browser tests

`e2e/smoke.js` drives the web UI with Playwright. Point the app at a disposable database, because the test creates trees and users.

```bash
./mvnw package -DskipTests
(cd e2e && npm ci && npx playwright install chromium)
./e2e/run.sh
```

`run.sh` starts the jar with a throwaway admin and master key, using your `SKILLTREE_DB_*` settings. To run the test against an app that is already up, use `node e2e/smoke.js` with:

| Variable | Default | Effect |
|---|---|---|
| `BASE_URL` | `http://localhost:8080` | Address of the app |
| `E2E_USERNAME` | `admin` | An administrator to sign in as |
| `E2E_PASSWORD` | none (required) | That administrator's password |

### Manual smoke test

1. Sign in, create a tree, a folder and a skill.
2. Edit and save the skill, then open History.
3. Add a secret and reference it as `${{ secrets.NAME }}`.
4. Rename, drag, filter and delete in the tree.
5. Create a token under Settings and call MCP:

```bash
curl -s localhost:8080/mcp -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"list_trees","arguments":{}}}'
```

6. Sign out.

## Package

```bash
./mvnw package                      # target/skilltree-<version>.jar
java -jar target/skilltree-*.jar
docker build -t skilltree .         # skips tests; run verify first
```

If your network intercepts TLS, the Maven step inside `docker build` fails with a certificate path error. Add your proxy's CA to the build stage's Java truststore.

## Continuous integration

`.github/workflows/ci.yml` runs on pushes to `main`, `v*` tags and pull requests to `main`.

| Job | What it does |
|---|---|
| `build` | `./mvnw verify` on Java 25 with PostgreSQL 16, then uploads the jar |
| `e2e` | Runs the browser tests against the built jar |
| `review` | AI code review of changed Java and JavaScript (not on tags) |
| `docker` | Builds the image without pushing it |
| `release` | On `v*` tags, publishes a GitHub Release with the jar |
