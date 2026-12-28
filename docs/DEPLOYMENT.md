# Deployment

skilltree is one Spring Boot service plus PostgreSQL. Configuration variables are listed in the [README](../README.md#configuration).

## Docker Compose

```bash
cp .env.example .env      # set DB password, master key and admin password
docker compose up -d --build
docker compose logs -f app
```

The app is published on `127.0.0.1:8080` only. Data lives in the `skilltree-db` volume.

Compose passes only the variables listed under `environment` in `docker-compose.yml`. To use another one, such as `SKILLTREE_SEED_BUILT_INS`, add it there; setting it in `.env` alone has no effect.

## Jar or plain container

```bash
docker run -d -p 127.0.0.1:8080:8080 \
  -e SKILLTREE_DB_URL=jdbc:postgresql://db-host:5432/skilltree \
  -e SKILLTREE_DB_USER=skilltree -e SKILLTREE_DB_PASSWORD \
  -e SKILLTREE_MASTER_KEY -e SKILLTREE_ADMIN_USERNAME -e SKILLTREE_ADMIN_PASSWORD \
  skilltree
```

The image runs as a non-root user.

## First start

With an empty database, the admin is created from `SKILLTREE_ADMIN_USERNAME` and `SKILLTREE_ADMIN_PASSWORD` (12 to 128 characters). Without them the app starts but nobody can sign in; set both and restart. Once a user exists they are ignored, and you can remove the password from the environment.

Changing the variables later does not reset a password. An admin can reset another user's password (which revokes their sessions and tokens), disable them, or delete them with all their trees. There is no self-service recovery for the only admin.

## Going to production

- Terminate TLS in a reverse proxy and set `SKILLTREE_SECURE_COOKIES=true`.
- Keep the database off the public network.
- Anyone who knows a username can lock it for 15 minutes; add rate limiting at the proxy.
- Login lockout is shared through the database, but sessions are held in memory: use sticky sessions if you run several instances.

## Backup and restore

Back up the database **and** the master key, and store them separately.

```bash
docker compose exec -T db pg_dump -U skilltree skilltree > skilltree.sql

# restore into an empty database, with the app stopped
docker compose exec -T db psql -U skilltree skilltree < skilltree.sql
```

## Rotating the master key

1. Back up the database.
2. Set `SKILLTREE_MASTER_KEY` to a new key and `SKILLTREE_PREVIOUS_MASTER_KEYS` to the old one.
3. Restart. Secrets are re-encrypted at startup; the log reports the count and any that could not be decrypted.
4. Remove the old key once the log is clean.

## Single sign-on

Register a confidential OIDC client with redirect URI `https://<your-host>/login/oauth2/code/sso`, then set the `SKILLTREE_OIDC_*` variables. The provider is contacted at startup, so the app will not start if it is unreachable. Behind a TLS proxy, also set `server.forward-headers-strategy` (`SERVER_FORWARDHEADERSSTRATEGY=native`, added to the app's environment) so the redirect URI uses `https`.

Accounts are never matched by name or e-mail. Existing users link their identity under Settings. With `SKILLTREE_OIDC_AUTO_CREATE=true`, anyone your provider signs in gets a new ordinary account.

## Git sync

The server fetches the repository itself, so only hosts in `SKILLTREE_GIT_ALLOWED_HOSTS` are allowed, over HTTPS. The download size is not capped beyond fetching a single commit, so only allow hosts you trust. For a private repository, store an access token as a tree secret and name it in the sync form.

## Upgrade

```bash
git pull
docker compose up -d --build
```

Flyway applies new migrations on startup. Migrations are forward-only, so back up first. New built-in skills are not added to existing installations.

## Release

1. Set the version in `pom.xml`.
2. Tag `vX.Y.Z` and push the tag. CI builds, tests and publishes the release.
