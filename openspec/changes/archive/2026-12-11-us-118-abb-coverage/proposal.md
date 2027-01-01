# Proposal

## Why

S20 change 7 ([sprint plan](../../../../docs/sprint-plan.md)), the last change of S20, after 5a `us-107-continuum-building-blocks`, 5b `us-108-sbb-governance-protection` and 6 `us-109-patterns-reference-architectures` (all archived 2026-12-11). The library SCR-034 records ABBs, SBBs, patterns and reference architectures, but Kurt (SH-03) cannot see which approved standards have arrived in the landscape: which ABBs have no conforming entity, how large the gap is, which entities still use prohibited or deprecated products, and whether a planned plateau meets its blueprint. This change brings the conformance analysis SCR-036 with the ABB coverage and the standards drift, its filter by plateau or solution, and the coverage of the blueprint's target ABBs on SCR-065.

## Traceability

| Artifact | Reference |
|---|---|
| User stories | [US-118](../../../../requirements/user-stories/US-118-abb-coverage-analysis.md) AC1–AC3, [US-119](../../../../requirements/user-stories/US-119-standards-drift-analysis.md) AC1, AC3 (AC2, the TRM deviation, belongs to S21) |
| Requirements | [REQ-118](../../../../requirements/req/REQ-118-abb-coverage-analysis.md), [REQ-119](../../../../requirements/req/REQ-119-standards-drift-analysis.md) (without the TRM deviation report) |
| Use cases | [UC-20](../../../../requirements/use-cases/UC-20-analyze-continuum-conformance.md) basic flow sections 1 and 2, steps 3–5, A1 (without the TRM notice and the entity search), A4, BR-01, BR-02; [UC-11](../../../../requirements/use-cases/UC-11-define-plateau-and-go-live.md) A2 (the target of a plateau) |
| Business objects | [architecture-building-block](../../../../business-objects/architecture-building-block.md), [solution-building-block](../../../../business-objects/solution-building-block.md), [reference-architecture](../../../../business-objects/reference-architecture.md), [plateau](../../../../business-objects/plateau.md), [entity](../../../../business-objects/entity.md) |
| Sprint | S20, change 7 (after 5a, 5b and 6; the last change of S20) |
| Owner decisions | 2026-12-07: building blocks are entities of metatypes of a shipped continuum package. 2026-12-10: the package holds types only. 2026-12-11: multiple refinement; imported building blocks are protected. 2026-12-11 for (7): an approved ABB counts as covered when an active entity conforms to it directly or is an instance of an SBB that implements it; "approved" is the approved value of the architecture governance status; the table shows the conforming entities and the entities via SBB separately and the implementing SBBs; gap rate = approved ABBs without coverage / approved ABBs; the detail lists the implementing SBBs and the conforming entities as links; the empty state "No ABBs configured yet; start with UC-17", worded for the UI; the change brings the coverage of the blueprint's target building blocks in SCR-065, the filter by plateau or solution (UC-20 A4) and the standards drift (entities using prohibited or deprecated SBBs, with their counts); deprecated needs a continuum model part; technology diversity waits for the TRM categories of S21; SCR-036 is for everyone with `entity:read`, honours read restrictions like 5b D2 (no counting or naming through restricted values or entities, no audit for override-only reads) and is not in the portal. Answers to the check of the change (2026-12-11): readers with `entity:read` may filter by any plateau without a plateau permission (the analysis exposes plateau names and the covered and drifting entities of a plateau to them); in a plateau or solution scope the governance statuses come from the planned state, including deltas `modified`, so within a scope a solution can approve its own ABBs. |
| Screens | SCR-036 (new: replaces the legacy mockup), SCR-034 (the tab to SCR-036), SCR-065 (coverage of the target ABBs), SCR-030 (the part "deprecated value") |
| ADRs | [ADR-002](../../../../adrs/ADR-002-continuum-repository.md), [ADR-049](../../../../adrs/ADR-049-organization-extensions-of-packages.md), [ADR-019](../../../../adrs/ADR-019-soft-delete-strategy.md), ADR-013 (spec-first), ADR-028 (layers), ADR-029 (Cucumber), ADR-031 (screens) |

### Realigned REQ, US and UC details

- **REQ-118 "conforming entities (`conformsToABBId`)", "whether a gap exists (no conforming entities)", "ABBs with at least one instance":** conformance and instance are connections of the continuum model (5a); an approved ABB is covered when an active entity conforms to it or is an instance of an SBB that implements it (owner decision 2026-12-11); the gap rate counts the approved ABBs **without** coverage (US-118 AC1: 2 of 5 → 40%).
- **REQ-118 "`governanceStatus=approved`":** the `approvedStatus` value of the `architectureGovernanceStatus` part (change 6), readable by the reader without an override role (design D7).
- **US-118 AC1 "instance counts":** two counts per ABB, conforming entities and entities via SBB, and the number of implementing SBBs (owner decision).
- **US-118 AC3 "No ABBs configured yet; start with UC-17":** the UI text "No architecture building blocks yet. Create them in the Enterprise Continuum library first." with a link to SCR-034 (owner decision: word it sensibly; design D9).
- **REQ-119 "`instanceOfSBBId`", "`governanceStatus=prohibited` or `deprecated`":** the instance-of connections of the continuum model to an SBB whose SBB governance status is the `prohibitedStatus` or the new `deprecatedStatus` value (design D4, D5). The TRM deviation report (REQ-119 AC2, US-119 AC2) belongs to S21.
- **UC-20 step 1 "EA dashboard":** SCR-036 is a page of its own beside the library, reached by the tab "Conformance analysis" on SCR-034 (design D9); no dashboard widget.
- **UC-20 section 1 table "Status":** only approved ABBs are listed, so no status column; the level column shows the continuum level.
- **UC-20 section 2 "without SBB reference, but TRM category set", columns "TRM category" and "Preferred standard", section 3, A3:** S21 (TRM categories).
- **UC-20 step 4 "last changed by whom and when", A1 notice on TRM assignment and "Search entities", A2 export (PDF, CSV):** not part of this change (design Non-Goals).
- **UC-20 A4 "Only entities in plateau P1":** the scope of D2, for a plateau or a solution; the same scope gives the coverage of a blueprint's target ABBs on SCR-065 (owner decision 4).
- **UC-20 BR-02 "calculated on demand":** every read computes the analysis; no snapshot, no cache, no export.

### Planned contract operations

`getConformanceResult` (`GET /admin/conformance`, `x-oea-status: planned`) is a check of all entities against metamodel rules with severities and rule IDs, not the continuum analysis of UC-20. It stays planned; its summary no longer names SCR-036 (design D10). No other planned operation covers coverage or drift. `importContinuumPackage` and the TRM operations stay planned for S21.

## What Changes

- **Scope (D2):** the analysis reads the whole repository, the content of a plateau that is not realized or the state of an active solution; in a scope, entities and connections a solution of the scope retires do not count, proposed entities have no connections, and governance statuses are the planned values of the scope (owner decision 2026-12-11).
- **Coverage (D3, D6, D7):** `getContinuumCoverage` with the summary (ABBs, approved ABBs, uncovered, gap rate), the rows per approved ABB (conforming entities, entities via SBB, implementing SBBs, covered), filters, sort and cursor paging; `getContinuumCoverageDetail` with the implementing SBBs, the conforming entities and the entities via SBB as lists.
- **Standards drift (D4, D5):** `listContinuumDrift` with the entities that use prohibited or deprecated SBBs and the counts per status.
- **Continuum model (D5):** the part `deprecatedStatus` (V69), the package `oea-starter-continuum` 1.2.0 filling it, the select on SCR-030.
- **Blueprint coverage (D8):** `getPlateauBlueprint` marks every target ABB as covered or not among the entities of the plateau; SCR-065 shows it.
- **SCR-036 (D9):** the page "Conformance analysis" with the scope select, the coverage section with the detail panel and the drift section; the tab from and to SCR-034; the story and images replace the legacy mockup.
- **Read restrictions and authorization (D7, D11):** statuses and levels count only when readable without an override role, deleted entities never count, nothing is audited; `entity:read` for every scope, plateaus included, with `listContinuumAnalysisPlateaus` for the scope select (owner decision 2026-12-11); not in the portal.

## Capabilities

### New Capabilities

- `continuum/abb-coverage`: the coverage analysis, its scope, the detail, the read restrictions and SCR-036 with its coverage section.
- `continuum/standards-drift`: the drift list, its counts and the drift section of SCR-036.

### Modified Capabilities

- `continuum/continuum-model`: the part `deprecatedStatus` and the package section of 1.2.0.
- `metamodel/starter-packages`: the continuum package 1.2.0.
- `solution/plateau-blueprint`: the coverage of the target ABBs in `getPlateauBlueprint` and on SCR-065.

## Impact

- **Contract:** new operations `getContinuumCoverage`, `getContinuumCoverageDetail`, `listContinuumDrift`, `listContinuumAnalysisPlateaus`; schemas `ContinuumAnalysisScope`, `ContinuumAnalysisPlateau`, `ContinuumAnalysisPlateauList`, `ContinuumCoverage`, `ContinuumCoverageRow`, `ContinuumCoverageDetail`, `ContinuumCoverageSbb`, `ContinuumCoverageEntity`, `ContinuumDrift`, `ContinuumDriftEntry`, `ContinuumDriftProduct`, `PlateauTargetAbb`; `PlateauBlueprint.abbs` items and `coveredAbbCount`; `deprecatedStatus` in `ContinuumModel`, `ContinuumModelWrite`, the package section and `continuumModelFilled`; the summary of the planned `getConformanceResult`; the tag "Enterprise Continuum".
- **Database:** migration V69 `continuum_deprecated_status` (one column on `continuum_model`); no new index (D6).
- **Backend:** new `io.oea.app.continuum.ContinuumAnalysis`, `io.oea.app.continuum.AnalysisScopes`, `io.oea.core.continuum.ContinuumAnalysisStore`, controller methods in `ContinuumController`; `ContinuumModels`, `ContinuumModelStore`, `PackageValidator`, `PlateauBlueprints`, `PlateauStore` (the plateaus of the scope select), `PlateauContentStore` (the retired set and the planned statuses of a scope).
- **Frontend:** new `features/continuum/pages/ContinuumAnalysisPage.vue` with `CoverageSection`, `CoverageDetailPanel`, `DriftSection`, `AnalysisScopeSelect`, the tabs on `ContinuumLibraryPage`, the route `/continuum/analysis`; `ContinuumModelSection` (SCR-030); `PlateauBlueprintInfo` (SCR-065); stories SCR-036 (new), SCR-034, SCR-030, SCR-065.
- **Package:** `packages/oea-starter-continuum.json` 1.2.0.
- **Docs:** manual en/de (`usage/continuum.md`, `usage/plateaus.md`, `administration/metamodel-packages.md`, `administration/metamodel-editing.md`), SCREENS.md (SCR-036 `implemented`, legacy SVGs deleted), `docs/audit-event-catalog.md`, `docs/data-model.puml`, the business objects, US-118 and US-119 status, the sprint plan status of change 7.
