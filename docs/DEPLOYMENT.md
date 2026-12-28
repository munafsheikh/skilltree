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

The image runs as a non-root user. Its health check always probes port 8080, so changing `SKILLTREE_PORT` inside the container marks it unhealthy. Change the published port instead.

## First start

With an empty database, the admin is created from `SKILLTREE_ADMIN_USERNAME` and `SKILLTREE_ADMIN_PASSWORD` (12 to 128 characters). Without them the app starts but nobody can sign in; set both and restart. Once a user exists they are ignored, and you can remove the password from the environment.

Changing the variables later does not reset a password. Admins can create and disable users, but there is no password reset.

## Going to production

- Terminate TLS in a reverse proxy and set `SKILLTREE_SECURE_COOKIES=true`.
- Keep the database off the public network.
- Login lockout is held in memory: run a single instance, or add rate limiting at the proxy. Anyone who knows a username can lock it for 15 minutes.

## Backup and restore

Back up the database **and** the master key, and store them separately.

```bash
docker compose exec -T db pg_dump -U skilltree skilltree > skilltree.sql

# restore into an empty database, with the app stopped
docker compose exec -T db psql -U skilltree skilltree < skilltree.sql
```

There is no master key rotation yet. After a key change, existing secrets cannot be decrypted and have to be entered again.

## Upgrade

```bash
git pull
docker compose up -d --build
```

Flyway applies new migrations on startup. Migrations are forward-only, so back up first. New built-in skills are not added to existing installations.

## Release

1. Set the version in `pom.xml` and in `McpController` (`serverInfo`).
2. Tag `vX.Y.Z` and push the tag. CI builds, tests and publishes the release.
