# Proposal

## Why

S20 change 6 ([sprint plan](../../../../docs/sprint-plan.md)), after 5a `us-107-continuum-building-blocks` and 5b `us-108-sbb-governance-protection` (both archived 2026-12-11). The library SCR-034 knows ABBs and SBBs only. Kurt (SH-03) cannot record the proven solution patterns of the organization, and he cannot compose reference architectures from ABBs and patterns that Kurt and Michael (SH-04) could reuse as blueprints when they plan a target plateau (UC-11). This change adds both kinds to the continuum package, the continuum model, the library and the form "New building block", and lets an approved reference architecture be the blueprint of a plateau.

## Traceability

| Artifact | Reference |
|---|---|
| User stories | [US-109](../../../../requirements/user-stories/US-109-create-architecture-pattern.md) AC1–AC3, [US-110](../../../../requirements/user-stories/US-110-compose-reference-architecture.md) AC1–AC3 |
| Requirements | [REQ-109](../../../../requirements/req/REQ-109-create-architecture-pattern.md), [REQ-110](../../../../requirements/req/REQ-110-compose-reference-architecture.md), [REQ-111](../../../../requirements/req/REQ-111-continuum-scope-protection.md) (protection of imported patterns and reference architectures) |
| Use cases | [UC-17](../../../../requirements/use-cases/UC-17-manage-continuum-building-blocks.md) step 2, A1, A2, BR-04; [UC-11](../../../../requirements/use-cases/UC-11-define-plateau-and-go-live.md) A2, A3 (plateau creation) |
| Business objects | [architecture-pattern](../../../../business-objects/architecture-pattern.md), [reference-architecture](../../../../business-objects/reference-architecture.md), [plateau](../../../../business-objects/plateau.md) |
| Sprint | S20, change 6 (after 5a and 5b; then 7 `us-118-abb-coverage`) |
| Owner decisions | 2026-12-07: continuum building blocks (ABB, SBB, pattern, reference architecture) are entities of metatypes of a shipped continuum package. 2026-12-10: the package holds types only; names are not unique. 2026-12-11: multiple refinement; protection of imported building blocks (5b). 2026-12-11 for (6): a pattern has the mandatory problem and the optional solution, context and consequences, related patterns are a connection with multiple selection, a pattern without a problem answers 422; a reference architecture is composed of ABBs and patterns by a connection type, its governance status and continuum level work like those of ABBs, an industry-level one needs its target industry (422); an approved reference architecture can be chosen as blueprint at plateau creation, which only links the plateau to it, and the plateau view shows its ABBs and patterns as a target without creating entities (coverage analysis in change 7); the warning for a reference architecture without ABBs and patterns appears like the one for an SBB without ABB (form, SCR-012, marker in SCR-034), saving is never blocked. Answers to the check of the change (2026-12-11): a blueprint can be set on every plateau, the baseline included, kept at the go-live and changed or cleared while the plateau is not realized; readers of plateaus without `entity:read` see the names of the blueprint and of its ABBs and patterns, as entity names in solutions, while property values stay protected. |
| Screens | SCR-034 (two new kinds, cards, form), SCR-012 (warning of an empty composition), SCR-030 (section "Continuum model"), SCR-065 (blueprint in the dialog and the target on the plateau) |
| ADRs | [ADR-002](../../../../adrs/ADR-002-continuum-repository.md), [ADR-049](../../../../adrs/ADR-049-organization-extensions-of-packages.md), [ADR-019](../../../../adrs/ADR-019-soft-delete-strategy.md), [ADR-052](../../../../adrs/ADR-052-optimistic-locking-shared-resources.md), ADR-013 (spec-first), ADR-028 (layers), ADR-031 (screens) |

### Realigned REQ, US and UC details

- **REQ-109 "`solution` mandatory":** only the problem is mandatory; solution, context and consequences are optional (owner decision 2026-12-11). US-109 AC1 creates a pattern with both and stays valid.
- **REQ-109, BO `applicability`:** realized as the property "Pattern Context" (label "Context", owner decision 2026-12-11).
- **REQ-109 "HTTP 422 'problem is a mandatory field'":** 422 with the code `PROBLEM_REQUIRED` on the problem property and the message "<property> is a mandatory field." on every write path (design D4).
- **REQ-109 `maturityLevel`, `tags`, Markdown rendering, BO `appliedIn`:** the maturity level is an optional property; tags, a Markdown rendering of text properties and the `appliedIn` link are not part of this change (design Non-Goals).
- **REQ-109, REQ-110 "editing, and deleting":** patterns and reference architectures are entities; they are edited and deleted where every entity is (canvas, batch, solutions), as ABBs and SBBs (5a D6, D9).
- **REQ-110 `composedOf`, `basedOnPatterns`:** one connection type "Composed Of" from a reference architecture to ABBs and patterns (owner decision 2026-12-11); the library lists both groups apart.
- **REQ-110 `targetIndustry`, BO BR-02:** the property "Industry" of the package, mapped to the reference architecture; the industry rule of 5a applies to reference architectures (design D5).
- **REQ-110 `governanceStatus`:** the property "ABB Governance Status" (`proposed`, `approved`, `deprecated`), mapped to the reference architecture and labelled "Architecture Governance Status" (owner decision 2026-12-11: like ABBs; design D1).
- **REQ-110 "MUST reference at least one ABB or one pattern", UC-17 BR-04 "must not be empty":** a warning that never blocks (US-110 AC2, owner decision 2026-12-11).
- **REQ-110 "blueprint option when creating a plateau", "API endpoint for the plateau dropdown", BO BR-04:** the library filter `approved=true` with `kind=referenceArchitecture` feeds the dropdown; only a reference architecture whose status is approved when the plateau is written can be chosen (design D7).
- **UC-17 step 2 "four areas", filters by maturity and governance status:** SCR-034 keeps the columns per continuum level and gains the kinds pattern and reference architecture in the kind filter; no filter by maturity or governance status (design D6).
- **UC-11 A2, A3:** the dialog "New plateau" gains the optional field "Blueprint" for every plateau, the baseline included (owner decision 2026-12-11; design D7, D8).
- **Pattern BO "Lifecycle":** a pattern has no governance status (BO); its card shows none.

### Planned contract operations

None. No operation for patterns, reference architectures or blueprints is planned in the contract; `importContinuumPackage` stays planned for S21.

## What Changes

- **Package `oea-starter-continuum` 1.1.0 (D1):** the element types "Architecture Pattern" and "Reference Architecture", the connection types "Composed Of" and "Related To", the properties "Pattern Problem", "Pattern Solution", "Pattern Context" and "Pattern Consequences", the mappings of the existing properties to the new types, the viewpoint entries, en and de labels and the new parts in `continuumModel`; an update from 1.0.0 keeps every ID, entity and diagram.
- **Continuum model (D2, D3):** seven new parts – `pattern`, `referenceArchitecture`, `composedOf`, `relatedTo`, `problem`, `architectureGovernanceStatus`, `approvedStatus` – with migration V68 and the SCR-030 section.
- **Rules (D4, D5):** a pattern needs its problem on every write path (`PROBLEM_REQUIRED`); the industry rule covers reference architectures.
- **Empty composition (D6):** "Reference architecture without ABBs and patterns is an empty blueprint" in the form, in SCR-012 and as a marker in SCR-034; never blocking.
- **Library and form (D6):** the kinds pattern and reference architecture in `listContinuumBuildingBlocks` (related patterns, composition, governance status, the marker, the filter `approved`) and in `createContinuumBuildingBlock` (`relatedIds` 0–50, `composedOfIds` 0–100).
- **Blueprint of a plateau (D7, D8):** `blueprintId` on plateau creation and edit, only an approved reference architecture; `Plateau.blueprint` with its state; `getPlateauBlueprint` with the ABBs and patterns as target; SCR-065 shows them.
- **Protection (D9):** the write protection of 5b covers imported patterns and reference architectures unchanged.

## Capabilities

### New Capabilities

- `continuum/architecture-patterns`: the problem rule and related patterns.
- `continuum/reference-architectures`: the composition, the industry rule and the warning of an empty composition.
- `solution/plateau-blueprint`: the blueprint of a plateau and its target.

### Modified Capabilities

- `continuum/continuum-model`: the seven new parts and the package section.
- `continuum/continuum-library`: the new kinds in the list, the page, the creation and the form.
- `metamodel/starter-packages`: the continuum package 1.1.0.

## Impact

- **Contract:** new operation `getPlateauBlueprint`; schemas `PlateauBlueprint`, `PlateauBlueprintRef`; `Plateau.blueprint`, `PlateauCreate.blueprintId`, `PlateauUpdate.blueprintId`; seven parts in `ContinuumModel`, `ContinuumModelWrite`, the package section and `continuumModelFilled`; `ContinuumBuildingBlock` and `ContinuumBuildingBlockCreate` with the new kinds and lists; `listContinuumBuildingBlocks` with the parameter `approved`; `EntityDetails.withoutComposition`; the code `PROBLEM_REQUIRED`.
- **Database:** migration V68 `continuum_patterns_blueprint` (seven columns on `continuum_model`, `plateaus.blueprint_entity_id`).
- **Backend:** `ContinuumModels`, `ContinuumModelStore`, `PackageValidator`, `MetatypeRules` (industry and problem rules), `EntityValidator`, `EntityRestore`, `ContinuumNotices`, `EntityViews`, `ContinuumLibrary`, `ContinuumStore`, `Plateaus`, `PlateauStore`, `PlateauController`.
- **Frontend:** `ContinuumModelSection` (SCR-030), `ContinuumLibraryPage`, `NewBuildingBlockDialog` (SCR-034), `EntityDetailsModal` (SCR-012), `PlateauDialog` and `PlateausPage` (SCR-065); stories SCR-012, SCR-030, SCR-034, SCR-065.
- **Package:** `packages/oea-starter-continuum.json` 1.1.0.
- **Docs:** manual en/de (`usage/continuum.md`, `usage/plateaus.md`, `usage/entity-details.md`, `administration/metamodel-packages.md` and `administration/metamodel-editing.md`), SCREENS.md, `docs/audit-event-catalog.md`, the business objects, `docs/data-model.puml`, US-109 and US-110 status.
