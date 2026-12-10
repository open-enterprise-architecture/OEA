## ADDED Requirements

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
