## MODIFIED Requirements

### Requirement: Who reads the browser

Reading the browser SHALL need `entity:read`; without it the sidebar SHALL show the browser of the portal to a holder of `portal:read` and else no tab "Browser". Catalogs SHALL count and list only instance catalogs and the reader's own personal ones. Names SHALL be shown as text, never as markup.

Trace: US-132, US-133, US-175, ADR-032, owner decision 2026-11-18, design D4 of us-175-portal-frame

#### Scenario: Reader without entity:read

- **WHEN** a person without `entity:read` reads the browser
- **THEN** the answer is 403

#### Scenario: Another person's personal catalog

- **GIVEN** Kurt has the personal catalog "Kurt's Candidates" and there is one instance catalog
- **WHEN** Franz expands "Current state"
- **THEN** it shows "Catalogs (1)", and Kurt sees "Catalogs (2)"

#### Scenario: Markup in a solution name

- **GIVEN** a solution named `<img src=x onerror=alert(1)>`
- **WHEN** Franz opens the browser
- **THEN** the name is shown literally, and no script runs
