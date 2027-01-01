# Proposal

## Why

S20 change 5 ([sprint plan](../../../../docs/sprint-plan.md)), the start of UC-17. Kurt (SH-03) has no place for reusable building blocks: there is no metatype for an Architecture Building Block (ABB) or a Solution Building Block (SBB), no refinement between ABBs, no realization of an ABB by an SBB, and SCR-034 is a legacy mockup whose planned operations (`getContinuumConfig`, `updateContinuumConfig`) configure "continuum levels" as a structure of their own.

The owner decided on 2026-12-07 that continuum building blocks are entities of metatypes of a shipped continuum package and that refinement, realization and conformance are connection types, so catalogs, history, permissions, diagrams and solutions apply to them (ADR-002, one repository with scope marking), with SCR-034 as the library view. On 2026-12-10 the owner decided that the package of S20 holds types only, that the origin marking with write protection is built now and filled by the content import of S21, and where the notice of a prohibited SBB appears.

### Split of change 5

Change 5 touches three areas that each reach across the product: the package, the continuum model and the rules on every connection and entity write path; the notices of SBB governance on three read paths (SCR-012, the catalog, SCR-051); and the origin marking with its write protection on every write path (batch, diagram save, delete with cascade, parent, restore, undelete, solution deltas). Together they exceed one implementation pass. Change 5 is therefore cut into two changes, in this order:

1. **5a, this change `us-107-continuum-building-blocks`:** the continuum package with the ABB and SBB metatypes, their properties, the connection types and a viewpoint; the continuum model (which metatypes, properties and values play which part); the refinement rules (no cycle, at most one refined ABB) and the mandatory industry; the library SCR-034 with the form "New building block". US-107 AC1–AC3, US-108 AC1.
2. **5b, `us-108-sbb-governance-protection`:** the notice "Product in use is prohibited – migration required" in SCR-012, the catalog (SCR-020) and SCR-051 for entities that are an instance of a prohibited SBB; the warning "SBB without ABB reference is only a product catalog entry"; the origin marking of entities with the write protection (422) and the badge "Imported – <package>". US-108 AC2–AC3, US-111 AC1–AC2.

The owner's scope is unchanged. US-111 AC3 (TRM categories) belongs to S21.

## Traceability

| Artifact | Reference |
|---|---|
| User stories | [US-107](../../../../requirements/user-stories/US-107-create-refine-abb.md) AC1–AC3, [US-108](../../../../requirements/user-stories/US-108-manage-sbb-governance.md) AC1 (AC2, AC3 in 5b), [US-111](../../../../requirements/user-stories/US-111-continuum-scope-protection.md) (AC1, AC2 in 5b) |
| Requirements | [REQ-107](../../../../requirements/req/REQ-107-create-refine-abb.md), [REQ-108](../../../../requirements/req/REQ-108-manage-sbb-governance.md) (statement and AC1), [REQ-111](../../../../requirements/req/REQ-111-continuum-scope-protection.md) (5b) |
| Use cases | [UC-17](../../../../requirements/use-cases/UC-17-manage-continuum-building-blocks.md) basic flow, A4, A5 (browse), E1, E3 (5b) |
| Business objects | [architecture-building-block](../../../../business-objects/architecture-building-block.md), [solution-building-block](../../../../business-objects/solution-building-block.md) |
| Sprint | S20, change 5a (then 5b `us-108-sbb-governance-protection`, then 6 `us-109-patterns-reference-architectures`, 7 `us-118-abb-coverage`) |
| Owner decisions | 2026-12-07: building blocks are entities of metatypes of a shipped continuum package, refinement, realization and conformance are connection types, SCR-034 is the library view. 2026-12-10: the package of S20 holds types only; origin marking and write protection now, filled by S21; the prohibited notice in SCR-012, the catalog and SCR-051, not on diagram shapes. Answers to the check of the cut (2026-12-10): SCR-034 gets a form "New building block" (UC-17 step 3) that creates an ABB or SBB with its refined or implemented ABBs; names are not unique per continuum level; an ABB refines at most one ABB |
| Screens | SCR-034 (new story, `legacy-mockup` → `implemented`), SCR-030 (section "Continuum model") |
| ADRs | [ADR-002](../../../../adrs/ADR-002-continuum-repository.md), [ADR-005](../../../../adrs/ADR-005-app-vs-tech-default.md), [ADR-049](../../../../adrs/ADR-049-organization-extensions-of-packages.md), ADR-013 (spec-first), ADR-031 (screens), ADR-052 (optimistic locking) |

### Realigned REQ and US details

- **REQ-107, REQ-108 "scope=organization", "HTTP 201":** a building block is an entity. The form on SCR-034 creates it with `createContinuumBuildingBlock` (201); it can also be created like any entity (diagram save, batch, `createConnection`), with the answers of these operations. Editing stays where every entity is edited (design D9).
- **REQ-107 "`name` unique per `continuumLevel`":** not enforced (owner decision 2026-12-10); entity names are not unique in OEA, and the library shows duplicates side by side (design D5).
- **REQ-107 "dropdown only shows entries without cycle risk":** the form creates a new ABB, which no ABB refines yet, so no choice can close a cycle; the dropdown offers every active ABB, and the server rejects a cycle on every write path (owner decision 2026-12-10: offering them is acceptable, design D4, D9).
- **US-107 AC2 message "Cycle detected: A → B → A":** the error names the cycle by entity names in this form, with the code `REFINEMENT_CYCLE` (design D4).
- **BO attribute `description` (5000 characters):** the entity description (at most 2000 characters); `specifications` and `evaluationNotes` are text properties (design D1).
- **BO attributes `scope`, `sourcePackage`, `createdAt`, `createdBy`:** the origin marking is change 5b; creation time and person come from the entity history.

### Planned contract operations

- `getContinuumConfig` and `updateContinuumConfig` (`/admin/continuum`) are removed: the continuum levels are the enumeration values of the continuum level property, set by the package (design D7).
- `importContinuumPackage` (`/admin/continuum/import`, SCR-035) stays planned for S21 (UC-18).

## What Changes

- **Continuum package (D1):** the shipped package `oea-starter-continuum` 1.0.0 with the element metatypes "Architecture Building Block" and "Solution Building Block", the connection metatypes "Refines" (ABB → ABB), "Implements" (SBB → ABB), "Instance Of" (any element → SBB) and "Conforms To" (any element → ABB), the property category "Continuum" with "Continuum Level", "Industry", "Maturity Level", "ABB Governance Status", "SBB Governance Status", "Specifications", "Vendor", "Product Version" and "Evaluation Notes", en and de labels, the viewpoint "Enterprise Continuum" and the section `continuumModel`. No building block entity.
- **Continuum model (D2, D3):** an instance setting like the lineage model that names the ABB and SBB metatypes, the four connection metatypes, the properties continuum level, industry and SBB governance status, and the values "industry" and "prohibited"; `getContinuumModel`, `updateContinuumModel`; the package section `continuumModel`; the section "Continuum model" on SCR-030.
- **Rules (D4):** a refinement that closes a cycle is rejected with 422 `REFINEMENT_CYCLE` naming the cycle; an ABB refines at most one ABB (422 `REFINEMENT_NOT_UNIQUE`); an ABB on the industry level needs an industry (422 `INDUSTRY_REQUIRED`). Checked on the batch, `createConnection`, the diagram save, the restore of a deleted entity, the version restores and the solution deltas.
- **Form "New building block" (D9):** `createContinuumBuildingBlock` creates an ABB with its refined ABB, or an SBB with its implemented ABBs, in one transaction with `entity:write`, with the checks, rules and audit of the batch; the dialog on SCR-034 shows a 422 at its field.
- **Library SCR-034 (D5, D6):** `listContinuumBuildingBlocks` and the page "Enterprise Continuum" with one column per continuum level, the building blocks as cards (kind, refined ABB, implemented ABBs, SBB governance status), filters by kind and name, "Show details" opening SCR-012; read for everyone with `entity:read`.

## Capabilities

### New Capabilities

- `continuum/continuum-model`: the continuum model setting and its package section.
- `continuum/building-block-rules`: refinement cycle, single refinement and mandatory industry.
- `continuum/continuum-library`: the library operation, the creation of a building block and SCR-034.

### Modified Capabilities

- `metamodel/starter-packages`: the shipped continuum package.

## Impact

- **Contract:** `getContinuumModel`, `updateContinuumModel`, `listContinuumBuildingBlocks`, `createContinuumBuildingBlock`; the schemas `ContinuumModel`, `ContinuumModelWrite`, `ContinuumBuildingBlock`, `ContinuumBuildingBlockPage`, `ContinuumBuildingBlockCreate`, `ContinuumBuildingBlockCreated`; the package section `continuumModel` and `continuumModelFilled` in the import result; the codes `REFINEMENT_CYCLE`, `REFINEMENT_NOT_UNIQUE`, `INDUSTRY_REQUIRED`; `getContinuumConfig` and `updateContinuumConfig` removed; the tag "Enterprise Continuum" updated.
- **Packages and database:** `packages/oea-starter-continuum.json`; migration V66 `continuum_model`.
- **Backend:** `io.oea.app.metamodel.ContinuumModels` (as `LineageModels`), `io.oea.app.continuum.ContinuumRules` called by `EntityValidator`, `EntityBatch` and `EntityUndeletion`, `io.oea.app.continuum.ContinuumLibrary` (list and create, the creation through `EntityBatch`), controllers.
- **Frontend:** the section "Continuum model" on SCR-030, `features/continuum/pages/ContinuumLibraryPage.vue` with the route `/continuum`, the menu entry and the dialog "New building block", the story SCR-034.
- **Docs:** manual en/de (`usage/continuum.md`, `administration/metamodel-packages.md`, `administration/metamodel-editing.md`), SCREENS.md (SCR-034, SCR-030), the business objects ABB and SBB and `docs/data-model.puml`.
