# Proposal

## Why

OEA is not in operation anywhere, and no database outside development and tests exists (owner decision 2026-12-27). The 81 core and 5 audit migrations, the tests that check the way from one version to the next, and the behavior for data written before a change serve nobody. They slow down reading the schema and every change to it.

## Traceability

| Artifact | Reference |
|---|---|
| Use Case | – (technical change without a new function) |
| User Story | [US-166: Diagram checkpoints](../../../../requirements/user-stories/US-166-diagram-checkpoints.md) (AC4 and AC5 stay, the limit by an incomplete log goes) |
| Requirements | [REQ-156](../../../../requirements/req/REQ-156-postgresql-only-database.md), [REQ-204](../../../../requirements/req/REQ-204-diagram-checkpoints.md) |
| ADRs | [ADR-015](../../../../adrs/ADR-015-db-migration.md) (Flyway, amended), [ADR-037](../../../../adrs/ADR-037-database-roles-provisioning.md) (separate migration step, unchanged), [ADR-031](../../../../adrs/ADR-031-ui-prototyping-storybook.md) (mockups, amended), [ADR-033](../../../../adrs/ADR-033-audit-trail-hardening.md) (§2 additive audit schema from the first go-live, D2) |
| Sprint / Milestone | between S25 and S26 ([Sprint-Plan](../../../../docs/sprint-plan.md)) |

## What Changes

- **Initial schema:** one file per migration set, `V1__schema.sql` and `V1__audit_schema.sql`, creates what the migrations created together. Until the first go-live a schema change is made in these files (D1, D2).
- **Tests:** tests that migrate an older database are removed; tests of the rules of the schema stay (D3).
- **Diagram history:** every state of a diagram can be read. `reconstructableFromSeq` and the problem `state-not-reconstructable` are removed from the contract, the backend and the client (D4).
- **Old mockups:** the SVG mockups and the status `legacy-mockup` are removed, and so are the empty NFR folder, its template and `/new-nfr` (D5).

API: the response of `listDiagramCheckpoints` loses `reconstructableFromSeq`. One pull request.

## Capabilities

### Modified Capabilities

- `diagram/diagram-checkpoints`: no state is excluded from comparing and restoring
- `diagram/diagram-connections`, `platform/message-log`, `metamodel/viewpoints`, `metamodel/property-visibility`: scenarios about data written before a change removed or reworded
- `metamodel/solution-extensions`: the requirement about the migration removed

## Impact

- A database created with an earlier development version has to be created again: its schema history does not match, and the migration step refuses it. A local build directory still holds the old files: run `./mvnw clean` once.
- Flyway, the separate migration step and the check at startup stay (ADR-015, ADR-037).
