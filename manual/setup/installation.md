---
title: Installation
covers:
  screens: []
  stories: []
---

# Installation

OEA consists of a PostgreSQL database, a one-shot migration step and the backend. The backend also serves the web portal, on the same address and port as the API. The operator file `compose.yaml` in the repository starts all three with Docker Compose (or Podman Compose). If you run your own PostgreSQL, follow [Your own PostgreSQL](#your-own-postgresql).

## Requirements

- Docker with Compose v2, or Podman with Compose
- PostgreSQL 15 or later if you use your own database (the Compose setup uses PostgreSQL 18)
- A file for the key-encryption key, readable by the container user

### Hardware sizing

These are guide values, estimated from the architecture; measured values follow with [REQ-205](https://github.com/open-enterprise-architecture/OEA/blob/main/requirements/req/REQ-205-server-memory-footprint.md). They cover the backend, PostgreSQL and the operating system on one server; an identity provider you host yourself (such as Keycloak) needs about 1 to 1.5 GB more.

| Size | Repository | Concurrent users | Memory | CPU cores | Disk for the database |
|---|---|---|---|---|---|
| Small | up to about 10,000 entities | a few dozen | 4 GB | 2 | 10 GB |
| Medium to large | up to about 50,000 entities | up to 50 | 8 GB | 4 | 20 GB |
| Very large | about 100,000 entities | 50 and more, with analytics | 16 GB | 8 | 40 GB |

- **Backend**: plan about 1 to 1.5 GB. The image sets the Java heap to 75 % of the container memory (`-XX:MaxRAMPercentage=75`), so if you limit the backend container, give it at least 1.5 GB.
- **PostgreSQL**: the rest of the memory. Set `shared_buffers` to about a quarter of the server memory; the operating system uses the remainder as file cache. Each analytics query may use up to 32 MB of working memory.
- **Disk**: the entity data stays small (about 500 MB for 50,000 entities), but the version history and the audit trail grow with every change. The values above include room for both and for growth; keep backups on other storage.

## Install with Docker Compose

1. Copy `.env.example` to `.env` and fill in **every** value. Use long random values (at least 16 characters); known development values are rejected. Never commit `.env`.

   | Variable | Purpose |
   |---|---|
   | `POSTGRES_PASSWORD` | PostgreSQL superuser, used only by the provisioning script on the first start |
   | `OEA_OWNER_PASSWORD`, `OEA_REPORTING_OWNER_PASSWORD` | owner roles of the migration step |
   | `OEA_APP_PASSWORD` | runtime role of the backend |
   | `OEA_AUDIT_CLEANUP_PASSWORD`, `OEA_AUDITOR_PASSWORD`, `OEA_ANALYTICS_PASSWORD` | roles for audit retention, audit verification and analytics |
   | `OEA_KEK_FILE` | path of the key-encryption key file |
   | `OEA_HTTP_BIND`, `OEA_HTTP_PORT` | optional: published address, default `127.0.0.1:8080` |
   | `OEA_LOG_FORMAT` | optional: `ecs`, `logstash` or `gelf` for JSON logs, default plain text (see [Log format](../administration/operations#log-format)) |
   | `OEA_PLANTUML_BIND`, `OEA_PLANTUML_PORT`, `OEA_DRAWIO_BIND`, `OEA_DRAWIO_PORT` | optional: published addresses of the diagram services, default `127.0.0.1:8082` and `127.0.0.1:8081` (see [Diagram services](#diagram-services)) |
   | `OEA_TRUSTED_PROXIES` | optional: addresses of your reverse proxies, default loopback and the private networks (see [Reverse proxy](#reverse-proxy)) |

2. Create the key-encryption key. It encrypts stored secrets (second factors, client secrets of identity providers). Keep it outside the database backups:

   ```bash
   head -c 32 /dev/urandom | base64 > /secure/path/oea-kek.key
   chmod 0444 /secure/path/oea-kek.key
   ```

3. Start OEA:

   ```bash
   docker compose up -d
   ```

   On the first start, PostgreSQL runs the provisioning script and creates the database roles. Then the migration step creates the schema, and the backend starts.

4. Check that the instance is up:

   ```bash
   curl http://127.0.0.1:8080/api/v1/health
   ```

   The answer contains only the overall status `UP` or `DOWN`. The web portal is at `http://127.0.0.1:8080/`.

Continue with the [first administrator](./first-administrator).

::: warning Public access
Do not make the instance reachable from the internet before the setup phase has ended (see [First administrator](./first-administrator)). Put a reverse proxy with TLS in front of OEA: the portal needs `https`, because the session cookie is `Secure` and the backend sends `Strict-Transport-Security`. Set the public address with `OEA_WEB_PUBLIC_URL` (`https`) before you connect an identity provider.
:::

## Diagram services

`compose.yaml` also starts the services `plantuml` (a PlantUML server) and `drawio` (the Draw.io editor), which render and edit the diagrams of the [documentation of an entity](../usage/entity-documentation). They are optional and switched on by an administrator in the system settings; nothing is preconfigured, and the backend needs no variable for them. Publish `drawio` behind your TLS proxy under a host of its own; [Diagram rendering](../administration/diagram-rendering) describes both services, the settings and the tests.

The service `languagetool`, a LanguageTool server for the spell checking of the chapter editor, is also part of `compose.yaml`, but under the Compose profile `spellcheck`: `docker compose --profile spellcheck up -d` starts it, and it needs about 1 to 2 GB of memory. [Spell checking](../administration/spell-checking) describes the service and the settings.

The images `plantuml/plantuml-server` (the PlantUML server, GPL-3.0) and `jgraph/drawio` (Draw.io, Apache-2.0), like the `postgres` image, are not distributed with OEA: `compose.yaml` only references them, you pull and run them, and you are responsible for complying with their licenses.

## Reverse proxy

OEA takes the address of the client, the scheme and the host from headers that the reverse proxy sets. It needs them to throttle failed logins per client, to record the client address in the audit trail and to check the `Origin` of changes against the public address. Your proxy must set these headers on every request and overwrite any value the client sent:

| Header | Value |
|---|---|
| `X-Forwarded-For` | address of the client; append it if the header already exists |
| `X-Forwarded-Proto` | `https` |
| `X-Forwarded-Host` | public host name, for example `oea.example.org` |
| `X-Forwarded-Port` | public port; leave it out for 443 |

OEA honors these headers only when the request comes from a trusted proxy. By default, it trusts loopback (`127.0.0.0/8`, `::1`) and the private networks (`10.0.0.0/8`, `172.16.0.0/12`, `192.168.0.0/16`, `100.64.0.0/10`, `169.254.0.0/16`, `fc00::/7`, `fe80::/10`). This covers a proxy on the same host as the Compose setup, which connects through the gateway of the Compose network. From any other address, the headers are ignored.

If clients can reach the backend port directly from a private network, narrow the list with `OEA_TRUSTED_PROXIES`, a comma-separated list of addresses or CIDR ranges of your proxies:

```bash
OEA_TRUSTED_PROXIES=172.18.0.1/32,10.20.0.5
```

An invalid value stops the start, and the log names `OEA_TRUSTED_PROXIES`.

A minimal nginx configuration:

```nginx
server {
    listen 443 ssl;
    server_name oea.example.org;
    # ssl_certificate and ssl_certificate_key of your certificate

    location / {
        proxy_pass http://127.0.0.1:8080;
        proxy_set_header Host $host;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto https;
        proxy_set_header X-Forwarded-Host $host;
        proxy_set_header X-Forwarded-Port 443;
    }
}
```

### WebSocket for live collaboration

Working together on a diagram ([Diagrams](../usage/diagrams#collaboration)) and writing together in a document ([Documenting entities](../usage/entity-documentation#write-together)) run over WebSockets at `/api/v1/diagrams/{id}/collaboration`, `/api/v1/entities/{id}/documentation/{collectionId}/collaboration` and `/api/v1/solutions/{id}/documents/{documentId}/collaboration`. The proxy must pass the upgrade and keep an idle connection open for at least 60 seconds (OEA pings every second):

```nginx
    location ~ ^/api/v1/(diagrams|entities|solutions)/.+/collaboration$ {
        proxy_pass http://127.0.0.1:8080;
        proxy_http_version 1.1;
        proxy_set_header Upgrade $http_upgrade;
        proxy_set_header Connection "upgrade";
        proxy_read_timeout 60s;
        # and the X-Forwarded-* headers of the block above
    }
```

OEA checks the `Origin` of the upgrade like that of a change. Without the upgrade headers at the proxy, the pages work and show *Live collaboration is not available.* To turn the feature off, set `oea.collaboration.enabled=false` (environment variable `OEA_COLLABORATION_ENABLED=false`); the endpoints then answer 404, and the chapters of documents are saved with *Save*. An instance takes up to 500 of these connections, diagrams and documents together.

### Live updates {#live-updates}

Open catalogs, dashboards, entity details and portal pages learn of changes through an event stream: one long-lived `GET /api/v1/events/stream` per browser, which carries identifiers only. The proxy must not buffer the response and must keep the connection open; the backend sends a comment line every 15 seconds, so a read timeout of 60 seconds suffices:

```nginx
    location = /api/v1/events/stream {
        proxy_pass http://127.0.0.1:8080;
        proxy_http_version 1.1;
        proxy_set_header Connection "";
        proxy_buffering off;
        proxy_read_timeout 60s;
        # and the X-Forwarded-* headers of the block above
    }
```

The backend also sends `X-Accel-Buffering: no`, which nginx honors. Without the stream, the pages work and show changes of others only after a reload. A person may hold 10 streams at once (a browser uses one for all its tabs); the 11th answers 429 with `Retry-After: 30`. The instance accepts 1,000 streams by default: set `oea.sse.max-streams` (environment variable `OEA_SSE_MAX_STREAMS`, 1 to 10,000; another value stops the start); above the limit a stream answers 503 with `Retry-After: 30`. To turn the feature off, set `oea.sse.enabled=false` (`OEA_SSE_ENABLED=false`); the endpoint then answers 404. A stream is opened by the browser only for a signed-in person, and ends with the session.

### Presence {#presence}

The avatars of the people who have the same object open need a second WebSocket path next to the diagram sessions: `GET /api/v1/entities/{id}/presence`, `/api/v1/catalogs/{id}/presence`, `/api/v1/views/dashboards/{id}/presence` and `/api/v1/solutions/{id}/entities/{entityId}/presence`, all with the subprotocol `oea.presence.v1`. Pass them on like the diagram sessions, with the upgrade headers:

```nginx
    location ~ ^/api/v1/(entities|catalogs|views/dashboards|solutions)/.+/presence$ {
        proxy_pass http://127.0.0.1:8080;
        proxy_http_version 1.1;
        proxy_set_header Upgrade $http_upgrade;
        proxy_set_header Connection "upgrade";
        proxy_read_timeout 60s;
        # and the X-Forwarded-* headers of the block above
    }
```

OEA checks the `Origin` of the upgrade and stores nothing of the presence. An object takes 50 participants (the 51st is closed with 1013); the instance takes 1,000 connections by default: set `oea.presence.max-connections` (environment variable `OEA_PRESENCE_MAX_CONNECTIONS`, 1 to 10,000; another value stops the start). Without the upgrade headers at the proxy, the pages work and show no avatars. To turn the feature off, set `oea.presence.enabled=false` (`OEA_PRESENCE_ENABLED=false`); the endpoints then answer 404.

## Your own PostgreSQL

If you use a managed cloud database or an existing cluster, you perform the provisioning and the migration yourself.

### Provisioning (once)

The script `deploy/postgres/initdb/10-oea-roles.sh` creates the six database roles, sets their passwords, restricts `CONNECT` on the database to the OEA roles and creates the schemas with their owners. You need an empty database (default name `oea`), a role that may create roles, and `psql` 15 or later:

```bash
export PGHOST=db.example.org PGPORT=5432 PGUSER=postgres PGPASSWORD=...
export OEA_DB_NAME=oea
export OEA_OWNER_PASSWORD=... OEA_REPORTING_OWNER_PASSWORD=... OEA_APP_PASSWORD=...
export OEA_AUDIT_CLEANUP_PASSWORD=... OEA_AUDITOR_PASSWORD=... OEA_ANALYTICS_PASSWORD=...
deploy/postgres/initdb/10-oea-roles.sh
```

- The script reads passwords from the environment only; they never appear on the command line or in the output.
- If a password is missing, the script fails and names the missing variables.
- You can run the script again: it resets role attributes, passwords and schema owners, so you can also use it to rotate role passwords.
- Treat every password as a deployment secret: keep it in a secret store, not in your shell history.

The roles are described in [Operations](../administration/operations#database-roles).

### Migration (before every start of a new version)

Schema migrations run in a one-shot step before the backend starts, never inside the running backend:

```bash
java -jar oea-backend.jar migrate \
  --oea.migration.url=jdbc:postgresql://db.example.org:5432/oea \
  --oea.migration.owner.password="$OEA_OWNER_PASSWORD" \
  --oea.migration.reporting-owner.password="$OEA_REPORTING_OWNER_PASSWORD"
```

You can also pass the settings as environment variables (`OEA_MIGRATION_URL`, `OEA_MIGRATION_OWNER_PASSWORD`, `OEA_MIGRATION_REPORTINGOWNER_PASSWORD`); without `oea.migration.url`, `spring.datasource.url` is used. The step exits with code `0` on success and `1` on any failure.

| Migration set | Runs as | Schema history table |
|---|---|---|
| `db/migration` | `oea_owner` | `public.flyway_schema_history` |
| `db/migration-audit` | `oea_owner` | `audit.flyway_schema_history` |
| `db/migration-reporting` | `oea_reporting_owner` | `reporting.flyway_schema_history` |

### Start the backend

The backend connects with the runtime role `oea_app`:

```bash
SPRING_DATASOURCE_URL=jdbc:postgresql://db.example.org:5432/oea \
SPRING_DATASOURCE_USERNAME=oea_app \
SPRING_DATASOURCE_PASSWORD="$OEA_APP_PASSWORD" \
OEA_SECURITY_KEK_CURRENT=/run/secrets/oea_kek \
OEA_WEB_PUBLIC_URL=https://oea.example.org \
java -jar oea-backend.jar
```

- `OEA_WEB_PUBLIC_URL` (`oea.web.public-url`) is the address under which users reach OEA. You need it as soon as an identity provider is enabled; it must use `https` and must not be a loopback address.
- If the migration step has not run for the current version, the backend refuses to start and names the migration step.
- The backend refuses to start if the key file is missing, unreadable, not exactly 256 bits, or the development key of the repository.
- `OEA_DATABASE_STATEMENTTIMEOUT` (`oea.database.statement-timeout`, default `60s`) cancels every database statement of the backend that runs longer; allowed are 1 second to 1 hour. The migration step is not limited.
- `OEA_CATALOG_QUERYTIMEOUT` (`oea.catalog.query-timeout`, default `10s`) cancels a catalog query that runs longer; allowed are 1 second up to the statement limit. A cancelled query is answered with 503 *Query took too long* and written to the audit log as `catalog.query-timeout`.
- With a value outside these ranges, the backend refuses to start and names the setting.
