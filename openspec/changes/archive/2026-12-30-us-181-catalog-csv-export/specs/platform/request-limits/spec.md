# platform/request-limits Specification Delta

## ADDED Requirements

### Requirement: Rate limit of catalog exports

Every CSV export of a catalog, in the client or the portal, SHALL additionally count against a limit of 10 exports per principal and minute, configurable and at least 1, on the decoded and normalized path. An export above it SHALL be answered like a request above the per-principal limit, with `auth.throttled` naming the limit `catalog-export`, and SHALL produce no file and no export event.

Trace: REQ-186, REQ-227

#### Scenario: Eleventh export within a minute

- **WHEN** Lukas exports catalogs 11 times within one minute, some of them through the portal
- **THEN** the first 10 are answered with a file, and the 11th with 429 and `Retry-After`, without a `catalog.exported` event

#### Scenario: Percent-encoded export path

- **WHEN** Lukas sends exports above the limit to `/api/v1/catalogs/{id}/%65xport`
- **THEN** the export above the limit is answered with 429, as for `/api/v1/catalogs/{id}/export`

#### Scenario: Invalid setting

- **WHEN** the operator sets the limit to 0
- **THEN** the backend does not start, and the message names the setting
