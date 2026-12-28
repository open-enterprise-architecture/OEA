# Tasks

## 1. Initial schema

- [x] 1.1 `db/migration/V1__schema.sql` replaces the 81 migrations (verification: schema dump and seeds identical, D1)
- [x] 1.2 `db/migration-audit/V1__audit_schema.sql` replaces the 5 audit migrations (verification: as 1.1, including triggers and grants)
- [x] 1.3 Upgrade tests removed, the tests of the schema rules kept and renamed to `*SchemaTests`; `freshProvisioned()` removed (verification: `io.oea.core`, `io.oea.audit` and `io.oea.platform` green)

## 2. Diagram history

- [x] 2.1 `api/openapi.yaml`: `reconstructableFromSeq` and `state-not-reconstructable` removed (verification: Redocly lint, authorization check)
- [x] 2.2 Backend: column `diagrams.reconstructable_from_seq` in `V1__schema.sql`, `DiagramRestoreStore.reconstructableFrom`, the reason `STATE_NOT_RECONSTRUCTABLE`, `DiagramCheckpoints.Listing.reconstructableFromSeq` and the Javadoc of `DiagramComparisons` and `DiagramRestores` removed; a position below 0 or above the current one throws `IllegalStateException` (D4) (verification: `DiagramStatesTests` read the state at position 0, at the current position and between them; position current + 1 and -1 are refused, the current position accepted)
- [x] 2.3 Client: "Compare" and "Restore…" for every version and checkpoint in `DiagramHistoryPanel.vue`; the handling of `state-not-reconstructable` in `DiagramPage.vue` and `DiagramRestoreDialog.vue`, the keys `comparison.notReconstructable` and `diagramRestore.notReconstructable` in `en.json` and `de.json`, and `reconstructableFromSeq` in `src/test/checkpoints.ts`, the specs and the story of SCR-072 removed; generated schema refreshed (verification: history panel tests with the first and the last position)

## 3. Documentation

- [x] 3.1 Migration numbers removed from the data model, business objects, requirements, sprint plan and code comments; `reconstructable_from_seq` removed from `docs/data-model.puml` and the section "Reconstructable range" from `business-objects/diagram.md` (with a version history entry); "the position from which the operation log of a diagram is complete" removed from US-166 (technical notes); the change entered in `docs/sprint-plan.md` between S25 and S26
- [x] 3.2 Rule of D2 in `AGENTS.md` and ADR-015, and in ADR-033 §2 the note that the additive rule of the audit schema applies from the first go-live (D2); the API lines of the diagram page of the manual in both languages
- [x] 3.3 SVG mockups, `legacy-mockup`, NFR folder, template and `/new-nfr` removed; `sync_agent_config.py` run
- [x] 3.4 After the archive: the Purpose of `openspec/specs/diagram/diagram-checkpoints/spec.md` names "the complete operation log" instead of "the reconstructable operation log"; the API reference of the manual (`manual/api/reference/collaboration.md`, `manual/de/api/reference/collaboration.md`) regenerated from the contract

## 4. Verification

- [x] 4.1 All tests and quality gates of `AGENTS.md` pass locally
