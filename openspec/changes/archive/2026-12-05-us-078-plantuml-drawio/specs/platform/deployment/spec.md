## ADDED Requirements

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
