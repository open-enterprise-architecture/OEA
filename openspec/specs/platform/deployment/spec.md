# platform/deployment Specification

## Purpose

Defines how OEA is started: a one-command development environment with a real identity provider, and an operator setup that is safe by default because it never starts with default credentials.

## Requirements

### Requirement: One-command development environment

The development environment SHALL start with a single command and SHALL include PostgreSQL, the one-shot migration step, a real OIDC identity provider with the development realm, the backend and the frontend development server. All services of the development file SHALL start only when the development profile is requested explicitly.

Trace: REQ-075, REQ-183, ADR-036

#### Scenario: Development environment starts

- **WHEN** a developer runs `docker compose -f compose.dev.yaml --profile dev up` on a machine with Docker
- **THEN** the migration step completes and exits, the identity provider serves the development realm, and the backend health endpoint responds with HTTP 200 within 60 seconds

#### Scenario: Development services require the profile

- **WHEN** `docker compose -f compose.dev.yaml up` is run without `--profile dev`
- **THEN** no service of the development file starts

#### Scenario: Real identity provider in development

- **WHEN** the development environment and the integration test setup are inspected
- **THEN** authentication uses a real OIDC identity provider container and no mock token issuer is part of the application code

### Requirement: Development ports bound to loopback

Every port published by the development environment SHALL be bound to the loopback interface only.

Trace: REQ-183, ADR-036

#### Scenario: No development port on external interfaces

- **WHEN** the development Compose file is checked in CI
- **THEN** the check fails if any published port is not bound to `127.0.0.1`

### Requirement: Operator setup requires explicit secrets

The operator Compose file SHALL contain no identity provider service, no literal secret and no default value for any secret, and SHALL refuse to start any service while a required secret is unset.

Trace: REQ-075, REQ-156, REQ-183, REQ-188, ADR-036

#### Scenario: Empty environment

- **WHEN** `docker compose up` is executed with the operator Compose file and an empty environment (no `.env`)
- **THEN** it fails with a message naming the missing variables, and no service starts with default credentials

#### Scenario: All secrets supplied

- **WHEN** `docker compose up` is executed with the operator Compose file and every required secret set explicitly
- **THEN** the migration step applies all migrations, the application connects to PostgreSQL, and the health endpoint responds with HTTP 200 within 60 seconds

#### Scenario: Default secret in the operator file

- **WHEN** the operator Compose file is checked in CI
- **THEN** the check fails if it contains a literal secret or a `${VAR:-…}` / `${VAR-…}` default for a secret variable

### Requirement: Client address behind a trusted reverse proxy

The backend SHALL take the client address, scheme, host and port of a request from the `X-Forwarded-*` headers only when the direct peer is a trusted proxy, and from the connection otherwise. The throttling per source address, the audit source address and the origin check SHALL use this client address and origin.

Trace: REQ-168, REQ-175, REQ-187, ADR-036 §8; AA-01 of the application security audit 2026-11

#### Scenario: Two clients behind the trusted proxy are throttled separately

- **WHEN** 100 failed local logins arrive within 10 minutes through a trusted proxy with `X-Forwarded-For: 203.0.113.10`, and then a login with the correct password arrives through the same proxy with `X-Forwarded-For: 203.0.113.20`
- **THEN** further logins for `203.0.113.10` are answered with 401 and `Retry-After`, and the login for `203.0.113.20` succeeds

#### Scenario: Throttling just below the limit

- **WHEN** 99 failed local logins for different login names arrive within 10 minutes through a trusted proxy with `X-Forwarded-For: 203.0.113.10`
- **THEN** the next login with the correct password from `203.0.113.10` succeeds

#### Scenario: Forwarded header from an untrusted peer

- **WHEN** a request whose direct peer is not a trusted proxy carries `X-Forwarded-For: 203.0.113.30`
- **THEN** the header is ignored, and the throttling and the audit use the address of the direct peer

#### Scenario: Audit source address

- **WHEN** a failed login arrives through a trusted proxy with `X-Forwarded-For: 203.0.113.40`
- **THEN** the audit event `auth.login-failed` records the source address `203.0.113.40`

#### Scenario: Origin behind a TLS proxy

- **WHEN** a cookie-authenticated `POST` with a valid CSRF token and `Origin: https://oea.example.org` arrives through a trusted proxy that sends `X-Forwarded-Proto: https` and `X-Forwarded-Host: oea.example.org`
- **THEN** the origin is accepted

#### Scenario: Foreign origin behind a TLS proxy

- **WHEN** the same request carries `Origin: https://evil.example.org`
- **THEN** it is rejected with 403 and has no effect

### Requirement: Trusted proxies configurable

By default, the backend SHALL trust loopback and the private networks as proxies; the operator SHALL be able to replace this list with `OEA_TRUSTED_PROXIES`.

Trace: REQ-168, ADR-036 §8; AA-01 of the application security audit 2026-11; owner decision 2026-11-13

#### Scenario: Default trusts the Compose gateway

- **WHEN** a request with `X-Forwarded-For: 203.0.113.50` arrives from a peer in `172.16.0.0/12` and `OEA_TRUSTED_PROXIES` is not set
- **THEN** the client address is `203.0.113.50`

#### Scenario: Operator narrows the trusted proxies

- **WHEN** the operator sets `OEA_TRUSTED_PROXIES` to an address range that does not contain the direct peer, and a request from that peer carries `X-Forwarded-For`
- **THEN** the header is ignored

### Requirement: Proxy requirements documented

The installation guide of the user manual SHALL state which headers the reverse proxy sends and overwrites, which proxies are trusted by default, and how the operator narrows them.

Trace: REQ-196, ADR-045; AA-01 of the application security audit 2026-11

#### Scenario: Installation guide names the headers

- **WHEN** the installation guide is read in English or German
- **THEN** it names `X-Forwarded-For`, `X-Forwarded-Proto`, `X-Forwarded-Host` and `X-Forwarded-Port`, the default trusted networks and the variable `OEA_TRUSTED_PROXIES`

### Requirement: Diagram rendering services

`compose.yaml` SHALL provide the services `plantuml` and `drawio`, each with its official image pinned by digest and its port bound to loopback by default. `plantuml` SHALL run with the security profile `SANDBOX`. The backend SHALL get no variable for them; an administrator SHALL configure their URLs in the system settings, and none SHALL be preconfigured.

Trace: REQ-078 AC8, REQ-178 AC4, REQ-183, ADR-036, owner decisions Q9 and 2026-12-05

#### Scenario: Services in the operator setup

- **WHEN** the operator Compose file is checked
- **THEN** it holds `plantuml` and `drawio` with digest-pinned images, ports bound to `127.0.0.1` unless the operator overrides the bind address, and `PLANTUML_SECURITY_PROFILE` set to `SANDBOX`

#### Scenario: Services running, nothing configured

- **WHEN** the operator setup is started with both services and no administrator has set a URL
- **THEN** PlantUML blocks show their code with a warning, Draw.io blocks show only their preview, and the backend sends no request to either service

### Requirement: Diagram rendering services documented

The administration page "Diagram rendering" of the user manual SHALL describe, in English and German, how the `drawio` service is published behind the TLS proxy under a host of its own, how the `plantuml` service is reached on the Compose network with its host allowed, and how both URLs are set and tested.

Trace: REQ-196, ADR-045, owner decision 2026-12-05

#### Scenario: Manual page

- **WHEN** the page "Diagram rendering" is read in English or German
- **THEN** it names both services, the URL `http://plantuml:8080` with the allowed host `plantuml`, the separate host for Draw.io behind the TLS proxy, and the risk of an external PlantUML server without the `SANDBOX` profile

### Requirement: Draw.io entity search plugin

The `drawio` service SHALL keep its official digest-pinned image unmodified, mount OEA's plugin read-only and set a CSP that allows only the editor's own origin. The OEA repository SHALL hold the plugin under AGPL-3.0. A CI smoke test SHALL check plugin, search and the absence of foreign requests against the pinned image on every change of digest, plugin or bridge.

Trace: US-077, REQ-078 AC8, ADR-043, owner decisions 2026-12-07

#### Scenario: Compose service

- **WHEN** the operator Compose file is checked
- **THEN** `drawio` uses the digest-pinned official image, mounts `deploy/drawio/oea-entity-search.js` read-only and sets `DRAWIO_CSP_HEADER` with `connect-src 'self'`

#### Scenario: Digest bump

- **WHEN** a pull request changes the digest of the `drawio` image
- **THEN** the smoke test runs and fails the pull request if the plugin does not load, the search does not insert a name, or the editor requests another host

#### Scenario: Manual

- **WHEN** the administration page "Diagram rendering" is read in English or German
- **THEN** it names the setting, that it works only with the shipped container, the CSP, the accepted risk on image updates and the check after a digest change

### Requirement: Optional spell checking service

`compose.yaml` SHALL contain a `languagetool` service with a digest-pinned image under the profile `spellcheck`, its port bound to loopback by default, without volumes or secrets. The backend SHALL get no variable for it; an administrator SHALL configure its URL in the system settings. The third-party licence listing SHALL name its image.

Trace: REQ-080 AC6, REQ-075, REQ-183, ADR-043, owner decision 2026-12-07

#### Scenario: Default start

- **WHEN** the operator runs `docker compose up -d` without a profile
- **THEN** the `languagetool` service does not start

#### Scenario: With the profile

- **WHEN** the operator runs `docker compose --profile spellcheck up -d`
- **THEN** the `languagetool` service starts and answers `POST /v2/check` under the host `languagetool` on the Compose network

#### Scenario: Services in the operator setup

- **WHEN** the operator Compose file is checked
- **THEN** `languagetool` uses a digest-pinned image, has the profile `spellcheck`, and binds its port to `127.0.0.1` unless the operator overrides the bind address

### Requirement: Spell checking service documented

The user manual SHALL describe, in English and German, how the `languagetool` service is started with the profile `spellcheck`, its memory need, the URL and the allowed host to enter in the section "Spell checking", and that chapter text is sent to the configured server.

Trace: REQ-080 AC3 AC6, REQ-196, ADR-045, owner decision 2026-12-07

#### Scenario: Manual page

- **WHEN** the administration page on spell checking is read in English or German
- **THEN** it names the profile `spellcheck`, the URL of the service on the Compose network (host `languagetool`, the container port of the image) with the allowed host `languagetool`, the memory need of about 1–2 GB and the recommendation of the self-hosted service
