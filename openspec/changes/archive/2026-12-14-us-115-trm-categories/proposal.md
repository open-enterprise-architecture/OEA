# Proposal

## Why

S21 change 1 ([sprint plan](../../../../docs/sprint-plan.md)), the start of UC-19. Kurt (SH-03) has no Technical Reference Model (TRM): no category hierarchy, no place to name which products (SBBs) are the preferred standard, accepted alternatives or deprecated options of a technology service category, and no way to see that an entity deviates from the standard. SCR-033 is a legacy mockup, and its planned operations (`listTRMEntries`, `createTRMEntry`, `updateTRMEntry`, `deleteTRMEntry`) model the TRM as a flat list of products with a status, which neither the business object nor the owner decisions of S20 support.

The owner decided on 2026-12-14 that TRM categories are entities of a metatype of the shipped continuum package, that their hierarchy is the parent of the entity and that the SBB assignments and the classification of entities are connection types, as for the building blocks of S20 (ADR-002, one repository with scope marking). Deleting a category cascades to its subcategories like every entity. An entity deviates from the TRM standard when it is an instance of an SBB that is neither the preferred standard nor an accepted alternative of a category it is classified in.

The content import (change 2 of S21) fills the TRM with imported categories; this change builds the protection of imported categories (US-111 AC3) and tests it with imported fixtures, as change 5b of S20 did for building blocks.

## Traceability

| Artifact | Reference |
|---|---|
| User stories | [US-115](../../../../requirements/user-stories/US-115-manage-trm-hierarchy.md) AC1–AC3, [US-116](../../../../requirements/user-stories/US-116-trm-sbb-governance-assignment.md) AC1–AC3, [US-117](../../../../requirements/user-stories/US-117-trm-review-date.md) AC1–AC2, [US-111](../../../../requirements/user-stories/US-111-continuum-scope-protection.md) AC3 |
| Requirements | [REQ-115](../../../../requirements/req/REQ-115-manage-trm-hierarchy.md), [REQ-116](../../../../requirements/req/REQ-116-trm-sbb-governance-assignment.md), [REQ-117](../../../../requirements/req/REQ-117-trm-review-date.md), [REQ-111](../../../../requirements/req/REQ-111-continuum-scope-protection.md) AC3 |
| Use cases | [UC-19](../../../../requirements/use-cases/UC-19-configure-trm.md) basic flow, A1, A2, A3, E1, E2, E3 |
| Business objects | [trm-category](../../../../business-objects/trm-category.md), [solution-building-block](../../../../business-objects/solution-building-block.md), [entity](../../../../business-objects/entity.md) |
| Sprint | S21, change 1 (then 2 `us-112-continuum-content-import`, 3 `us-120-technology-diversity`, 4 `us-150-four-eyes-approval`) |
| Owner decisions | 2026-12-14: S21 order TRM, content import, technology diversity with export, four-eyes approval; TRM categories are entities, hierarchy by parent, SBB assignments and classification by connection types; deletion cascades like every entity; a deviation is an SBB that is neither preferred standard nor accepted alternative; OEA ships its own TRM taxonomy instead of the TOGAF 10 TRM (change 2); CSV and PDF export (change 3) |
| Screens | SCR-033 (new story, `legacy-mockup` → `implemented`), SCR-034 and SCR-036 (the tab "Technical Reference Model"), SCR-030 (section "Continuum model"), SCR-012, SCR-020, SCR-051 (the deviation notice) |
| ADRs | [ADR-002](../../../../adrs/ADR-002-continuum-repository.md), [ADR-019](../../../../adrs/ADR-019-soft-delete-strategy.md), [ADR-049](../../../../adrs/ADR-049-organization-extensions-of-packages.md), ADR-013 (spec-first), ADR-031 (screens), ADR-052 (optimistic locking) |

### Realigned REQ and US details

- **REQ-115 AC2, US-115 AC2 "HTTP 422 Child nodes must be removed first":** deleting a category deletes its subcategories with it, as for every entity, after the existing deletion preview names their number; a restore brings them back (owner decision 2026-12-14, design D6).
- **REQ-115 "level as a field", BO attribute `level`:** the level is not stored; it is the depth of the category in the TRM, computed when read (design D2). `parentId` is the parent of the entity.
- **REQ-116 AC1, US-116 AC1 "a different SBB than preferredStandard":** an accepted alternative is not a deviation; a deviation is an instance of an SBB that is a deprecated option of the category or not listed in it, in a category with a preferred standard or an accepted alternative (owner decision 2026-12-14, design D5).
- **REQ-116 "preferredStandard, acceptedAlternatives, deprecatedOptions" as fields:** connection types "Preferred Standard", "Accepted Alternative" and "Deprecated Option" from a category to an SBB (design D1); the TRM form writes them as a list each.
- **REQ-117 "set on every save":** the TRM form and its action "Mark as reviewed" set the review date to the current UTC date; other write paths (diagram, batch) treat "Last Reviewed" as an ordinary date property (design D4). The filter is "Last reviewed more than N months ago" with N of 6, 12 (default) or 24 months on SCR-033 that highlights the stale categories and filters the tree to them and their ancestors (owner decision 2026-12-14, design D7).
- **BO attribute `name` "unique among siblings":** not enforced, as names of building blocks (S20 D5); the tree shows duplicates side by side (design D3).
- **BO attributes `scope`, `sourcePackage`:** the origin marking of `continuum/imported-building-blocks`; imported categories come with change 2.
- **BO attribute `description` (3000 characters):** the entity description (at most 2000 characters); `evaluationCriteria` is a text property of at most 2000 characters (design D1).
- **BO attribute `trmClassificationIds`, `instanceOfSBBId`:** the connection types "Classified In" and "Instance Of" (design D1).
- **UC-19 step 10 warning "no SBB set" for classified entities without SBB:** not part of this change; the technology diversity of change 3 reads classified entities without SBB.

### Planned contract operations

- `listTRMEntries`, `createTRMEntry`, `updateTRMEntry`, `deleteTRMEntry` (`/admin/trm`, `/admin/trm/{id}`) and the schemas `TRMEntry`, `TRMEntryWrite` are removed: they model the TRM as a flat product list (design D8).
- `importContinuumPackage` (`/admin/continuum/import`, SCR-035) stays planned for change 2.

## What Changes

- **Continuum package 1.3.0 (D1):** the element metatype "TRM Category" with the properties "Evaluation Criteria" and "Last Reviewed", the connection types "Preferred Standard", "Accepted Alternative" and "Deprecated Option" (TRM category → SBB) and "Classified In" (any element → TRM category), en and de labels, the TRM category and its three assignments in the viewpoint "Enterprise Continuum", and the new parts of `continuumModel`.
- **Continuum model (D1):** seven new parts: `trmCategory`, `classifiedIn`, `preferredStandard`, `acceptedAlternative`, `deprecatedOption`, `evaluationCriteria`, `lastReviewed`.
- **TRM rules (D2, D3):** the parent of a TRM category is a TRM category or none (422 `TRM_PARENT_INVALID`); the TRM is at most 5 levels deep (422 `TRM_DEPTH_EXCEEDED`); a category has at most one preferred standard (422 `TRM_PREFERRED_NOT_UNIQUE`); an SBB is in at most one of the three lists of a category (422 `TRM_SBB_NOT_EXCLUSIVE`). Checked on every write path, as the refinement rules.
- **TRM operations (D4, D8):** `listTrmCategories` (the tree with level, origin, assignments, counts and the review state), `getTrmCategory`, `createTrmCategory` and `updateTrmCategory` (name, description, evaluation criteria and the three lists in one transaction, the review date set); moving and deleting use the existing `setEntityParent`, `previewEntityDeletion` and `deleteEntity`.
- **Imported categories (D4):** name, description, parent and imported assignments stay locked (`IMPORTED_READ_ONLY`); own assignments, the evaluation criteria and the review date are writable.
- **Deviation notice (D5):** "Deviation from TRM standard" with the categories in SCR-012 and SCR-051, and the marker `trmDeviation` in the catalogs, under the rules of the prohibited notice.
- **Screen SCR-033 (D7):** the tab "Technical Reference Model" at `/continuum/trm` next to "Library" and "Conformance analysis": the tree with badges, standards and counts, the filter by review date, "Add category" and "Add subcategory", drag & drop with visual cycle and depth protection, the detail panel with the form and "Mark as reviewed", deletion with the warning about classified entities.

## Capabilities

### New Capabilities

- `continuum/trm-categories`: the TRM rules, the TRM operations, the review date, the protection of imported categories and SCR-033.
- `continuum/trm-deviation`: the notice and marker "Deviation from TRM standard".

### Modified Capabilities

- `continuum/continuum-model`: the seven TRM parts.
- `metamodel/starter-packages`: the continuum package 1.3.0.

## Impact

- **Contract:** `listTrmCategories`, `getTrmCategory`, `createTrmCategory`, `updateTrmCategory`; the schemas `TrmCategoryNode`, `TrmCategoryTree`, `TrmCategory`, `TrmCategoryCreate`, `TrmCategoryUpdate`, `TrmSbbRef`; `trmDeviation` on entity details, portal entity details and catalog rows; the seven parts in `ContinuumModel`, `ContinuumModelWrite` and the package section; the codes `TRM_PARENT_INVALID`, `TRM_DEPTH_EXCEEDED`, `TRM_PREFERRED_NOT_UNIQUE`, `TRM_SBB_NOT_EXCLUSIVE`; `listTRMEntries`, `createTRMEntry`, `updateTRMEntry`, `deleteTRMEntry`, `TRMEntry` and `TRMEntryWrite` removed.
- **Scripts:** the four `TRMEntryWrite.*` entries removed from the baseline of `scripts/check_openapi_conventions.py`.
- **Packages and database:** `packages/oea-starter-continuum.json` 1.3.0; migration V70 `continuum_trm` (the seven columns of `continuum_model`).
- **Backend:** `ContinuumModels` and `ContinuumModelStore` (parts), `io.oea.app.entity.TrmRules` called from `ContinuumRules`, `EntityHierarchy.checkParent` and `EntityUndeletion` (beside `ContinuumRules`, no package cycle, ADR-028), `io.oea.app.continuum.TrmCategories` with `io.oea.core.continuum.TrmCategoryStore`, the deviation in the entity details, portal details and catalog query, the exception of the two TRM properties in the protection of imported entities, `ContinuumController`.
- **Frontend:** `features/continuum/pages/TrmPage.vue` with the route `/continuum/trm`, the tree, the detail panel and the form, the tab in `ContinuumTabs.vue`, the deviation notice in SCR-012, SCR-051 and the catalog marker, the continuum model section on SCR-030, the story SCR-033.
- **Docs:** manual en/de (`usage/continuum.md`, `administration/metamodel-packages.md`, `administration/metamodel-editing.md`), SCREENS.md (SCR-033, SCR-034, SCR-036), the business object `trm-category.md`, `entity.md` and `docs/data-model.puml`, US-115/116/117/111 and REQ-115/116/117 status notes.
