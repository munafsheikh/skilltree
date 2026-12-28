# Contributing to skilltree

Bug fixes, new built-in skills, docs and features are all welcome.

## Getting started

Requirements: JDK 25 and PostgreSQL 16. See [Build and test](docs/BUILD_AND_TEST.md) for database setup, [Extending](docs/EXTENDING.md) for how to add features, and the [Roadmap](docs/ROADMAP.md) for ideas.

```bash
git clone https://github.com/munafsheikh/skilltree.git
cd skilltree
./mvnw verify
```

## Before opening a PR

1. Run `./mvnw verify` and make sure it is green. The tests run against a real PostgreSQL (`skilltree_test`).
2. Add or update tests for any behaviour change. Service and web tests use `@IntegrationTest`, which rolls back each test.
3. Schema changes go in a new `src/main/resources/db/migration/V<n>__<description>.sql`. Never edit a released migration.
4. Keep changes focused.

CI builds and tests on Java 25 with PostgreSQL 16, and runs the browser tests in `e2e/`. It also runs an AI review of changed Java and JavaScript with ai-code-reviewers, and checks the Docker build.

## Adding a built-in skill

Add `src/main/resources/built-in-skills/<folder>/<skill-name>/SKILL.md` with YAML frontmatter (`name`, `description`, `version`, `tags`). Folders become tree folders, and the directory holding a `SKILL.md` becomes the skill. Built-ins are imported only when the first admin is created.

## Front end

The browser code is plain ES modules in `src/main/resources/static/js` with no build step. The CSP allows only same-origin scripts, so don't add inline `<script>` or CDN links. Add libraries as WebJars in `pom.xml`.
