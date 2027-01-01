# Proposal

## Why

S20 change 5b ([sprint plan](../../../../docs/sprint-plan.md)), the second half of change 5 after `us-107-continuum-building-blocks` (5a, archived 2026-12-11). 5a gave Kurt (SH-03) ABBs and SBBs as entities with refinement, implementation and a governance status, but the status has no effect yet: an entity that uses a prohibited product looks like any other, an SBB without an ABB reference passes unnoticed, and nothing marks or protects building blocks that a content package brings (S21). In addition, the owner decided on 2026-12-11 that an ABB may refine any number of ABBs, which replaces the single refinement rule of 5a.

## Traceability

| Artifact | Reference |
|---|---|
| User stories | [US-108](../../../../requirements/user-stories/US-108-manage-sbb-governance.md) AC2, AC3 (AC1 in 5a), [US-111](../../../../requirements/user-stories/US-111-continuum-scope-protection.md) AC1, AC2 (AC3 in S21), [US-107](../../../../requirements/user-stories/US-107-create-refine-abb.md) (refinement, realigned) |
| Requirements | [REQ-108](../../../../requirements/req/REQ-108-manage-sbb-governance.md) AC2, AC3, [REQ-111](../../../../requirements/req/REQ-111-continuum-scope-protection.md) AC1, AC2, [REQ-107](../../../../requirements/req/REQ-107-create-refine-abb.md) (refinement) |
| Use cases | [UC-17](../../../../requirements/use-cases/UC-17-manage-continuum-building-blocks.md) step "prohibited", A4, A5, E3, BR-01 |
| Business objects | [architecture-building-block](../../../../business-objects/architecture-building-block.md), [solution-building-block](../../../../business-objects/solution-building-block.md) |
| Sprint | S20, change 5b (after 5a `us-107-continuum-building-blocks`; then 6 `us-109-patterns-reference-architectures`, 7 `us-118-abb-coverage`) |
| Owner decisions | 2026-12-10: the origin marking ("imported from package X") with write protection (422) and badge is built now and filled by the content import of S21; US-111 AC3 (TRM categories) belongs to S21; entities that are an instance of a prohibited SBB show "Product in use is prohibited – migration required" in SCR-012, as a marker in the catalog and in SCR-051, not on diagram shapes. 2026-12-11: an ABB may refine any number of ABBs (`REFINEMENT_NOT_UNIQUE` dropped, the cycle rule stays, the form offers a multiple selection with a technical limit of 50); the write protection covers the imported building block itself (name, properties, deletion and the connections imported with it) while own connections from or to it stay allowed; the warning for an SBB without ABB appears in the form "New building block", in SCR-012 and as a marker in SCR-034. Answers to the check of the cut (2026-12-11): imported entities are handled like the other metamodel content (ADR-049, ADR-002) – the values of organization-own properties and the documentation of an imported building block stay writable with `entity:write`; US-111 AC2 is refined accordingly (delete hidden, editing limited to organization properties) |
| Screens | SCR-012 (notice, warning, badge), SCR-034 (badge, marker, multiple refinement, form warning), SCR-051 (notice, badge), SCR-020 and SCR-050 (catalog marker), SCR-021 and SCR-026 (no edit, delete or restore of an imported entity) |
| ADRs | [ADR-002](../../../../adrs/ADR-002-continuum-repository.md) (scope marking, imported content immutable), [ADR-019](../../../../adrs/ADR-019-soft-delete-strategy.md), [ADR-049](../../../../adrs/ADR-049-organization-extensions-of-packages.md) (organization additions to package content stay writable), ADR-013 (spec-first), ADR-028 (layers), ADR-031 (screens) |

### Realigned REQ and US details

- **US-108 AC2, REQ-108 AC2 "`instanceOfSBBId`":** an entity uses an SBB through an active connection of the instance-of part of the continuum model (design D1). The note is computed when an entity is read, not by an asynchronous marking job (REQ-108 implementation note), so it follows a status change at once. Text: "Product in use is prohibited – migration required".
- **REQ-108 "no API block at the entity level":** kept; the notice never blocks a write. UC-17 BR-03 ("blocking warning on new entity creation") is not part of this change (UC-17 "Out of Scope", design Non-Goals).
- **US-108 AC3, REQ-108 AC3, UC-17 E3:** the warning is shown in the form before saving and stays visible in SCR-012 and SCR-034 while the SBB has no active implements connection (owner decision 2026-12-11).
- **US-111 AC1, REQ-111 AC1 "`scope=imported`", "PUT or DELETE":** an entity is imported when it carries an origin marking (its source package, design D4); the API rejects every write of an imported entity or connection on the implemented write paths with 422 `IMPORTED_READ_ONLY` (design D5). `createEntity`, `replaceEntity`, `patchEntity` and `upsertEntityByExternalId` stay planned; their descriptions name the rule for their implementation.
- **US-111 AC2, REQ-111 AC2 "edit and delete buttons", badge "Imported – TOGAF 10 TRM":** refined by the owner decision of 2026-12-11: the badge "Imported – <package name>" on SCR-012, SCR-034, SCR-051 and the canvas details panel; delete, parent change and full restore are not offered for an imported entity, and editing is limited to the values of organization-own properties (ADR-049, design D5, D7).
- **REQ-111 "`scope=built-in`":** OEA ships no building block entities (owner decision 2026-12-10), so there is no built-in entity; the marking knows imported only.
- **US-111 AC3, REQ-111 AC3 (TRM categories):** S21 (owner decision 2026-12-10).
- **US-107, REQ-107, BO `refines` n:0..1, UC-17 A4 "refinement tree":** an ABB refines 0..n ABBs (owner decision 2026-12-11); the refinement graph is acyclic, not a tree.

### Planned contract operations

None is implemented by this change. `createEntity`, `replaceEntity`, `patchEntity`, `upsertEntityByExternalId` (planned) get the rule of D5 in their descriptions; `importContinuumPackage` stays planned for S21.

## What Changes

- **Prohibited notice (D1, D2):** an entity that uses a prohibited SBB shows "Product in use is prohibited – migration required" with the prohibited products in SCR-012 and SCR-051 and as a marker in the catalog rows (SCR-020, SCR-050); never on diagram shapes; only from values the reader may read.
- **SBB without ABB (D3):** the warning "SBB without ABB reference is only a product catalog entry" in the form "New building block", permanently in SCR-012 and as a marker on the cards of SCR-034; saving is never blocked.
- **Origin marking (D4):** entities and connections carry an optional source package (ID, version, name); migration V67; nothing in the product sets it until the content import of S21.
- **Write protection (D5, D6):** the package content of an imported entity or connection – name, description, the values of package properties, the parent, deletion, undeletion, retirement – is locked on every write path (batch, diagram save, restores, solution deltas) with 422 `IMPORTED_READ_ONLY`; the values of organization-own properties (ADR-049) and the documentation stay writable with `entity:write`, and own connections from or to an imported entity stay allowed.
- **Badge and limited editing (D7):** "Imported – <package name>" on SCR-012, SCR-034, SCR-051 and the canvas details panel; no rename, delete, parent change or full restore for an imported entity or connection; the canvas details panel and the partial restore offer only the organization-own properties.
- **Multiple refinement (D8):** an ABB refines any number of ABBs; `REFINEMENT_NOT_UNIQUE` and the restore reason `refinement-not-unique` are removed, the cycle rule searches the refinement graph; `createContinuumBuildingBlock` takes `refinesIds` (0–50 distinct) instead of `refinesId`; the library card lists the refined ABBs.

## Capabilities

### New Capabilities

- `continuum/sbb-governance`: the prohibited notice and the warning for an SBB without ABB.
- `continuum/imported-building-blocks`: the origin marking, the write protection and the badge.

### Modified Capabilities

- `continuum/building-block-rules`: multiple refinement; the single refinement rule and its restore reason removed.
- `continuum/continuum-library`: refined ABBs as a list, `refinesIds`, the multiple selection, the badge and the marker on the cards.

## Impact

- **Contract:** `EntityDetails` gains `sourcePackage`, `prohibitedProducts`, `prohibitedProductCount`, `withoutAbbReference`; `CatalogRow` gains `prohibitedProductInUse`; `DiagramEntityDetails` gains `sourcePackage` and `nameWritable`, and `DiagramEntityField.writable` is false for a package property of an imported entity; `DiagramShapeEntity` and `DiagramEdgeConnection` gain `imported`; `ContinuumBuildingBlock` gets `refines` as a list with `refinesCount`, and `sourcePackage` and `withoutAbbReference`; `ContinuumBuildingBlockCreate` replaces `refinesId` by `refinesIds`; new schema `EntitySourcePackage`; the code `IMPORTED_READ_ONLY` on the write operations, `updateSolutionDelta` included; `REFINEMENT_NOT_UNIQUE` and the restore reason `refinement-not-unique` removed.
- **Database:** migration V67 `entity_origin` (three nullable columns on `entities`).
- **Backend:** `ContinuumRules` (graph search, no single refinement), `io.oea.app.entity.ImportedEntities` (the protection, called where `EntityBlocks.check` is called and in `EntityUndeletion`), `io.oea.app.entity.ContinuumNotices` (notice and warning), `EntityViews`, `CatalogQueryMapping`, `DiagramViews`, `ContinuumLibrary`.
- **Frontend:** SCR-012 (`EntityDetailsModal`), SCR-051 (`PortalEntityPage`), `CatalogTable`, the canvas and its details panel, the history page, `ContinuumLibraryPage` and `NewBuildingBlockDialog`; stories SCR-012, SCR-034, SCR-051.
- **Docs:** manual en/de (`usage/continuum.md`, the entity details, catalog, portal and diagram pages where they describe actions), SCREENS.md, the business objects ABB and SBB, `docs/data-model.puml`, US-108 and US-111 status.
