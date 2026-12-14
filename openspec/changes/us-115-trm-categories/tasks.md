# Tasks

## 1. Contract

- [ ] 1.1 `api/openapi.yaml` (design "API Changes", D4, D5, D8, D9):
  - new operations `listTrmCategories` (`GET /continuum/trm`, query `staleMonths` 1–120, default 12), `getTrmCategory` (`GET /continuum/trm/{id}`, `EntityDetailsIdParam`), `createTrmCategory` (`POST /continuum/trm`, 201) and `updateTrmCategory` (`PUT /continuum/trm/{id}`, `IfMatch`), tag "Enterprise Continuum", no `x-oea-status`, `x-oea-authorization` `entity:read` for the reads and `entity:write` for the writes (the description of `updateTrmCategory` names `entity:delete` for removed assignments); answers per D9;
  - new schemas `TrmSbbRef`, `TrmCategoryNode`, `TrmCategoryTree` (`items` `maxItems: 5000`, `truncated`, `missingParts`), `TrmCategory`, `TrmCategoryCreate`, `TrmCategoryUpdate` (limits of D4), `TrmDeviation` (`categories` `maxItems: 20`, `categoryCount`);
  - `trmDeviation` required on `CatalogRow`, and on `EntityDetails` and `PortalEntityDetail` (`TrmDeviation` or null); the descriptions of `queryCatalog`, `queryPortalCatalog` and the dashboard table data name it;
  - the seven TRM parts in `ContinuumModel` (required), `ContinuumModelWrite`, the package section `continuumModel` and the enum of `continuumModelFilled`; the descriptions of `updateContinuumModel` (twenty-six parts, the distinctness rules of D1);
  - the codes `TRM_PARENT_INVALID`, `TRM_DEPTH_EXCEEDED`, `TRM_PREFERRED_NOT_UNIQUE`, `TRM_SBB_NOT_EXCLUSIVE`; the descriptions of `setEntityParent`, `deleteEntity` and the batch name the TRM rules;
  - removed: `/admin/trm`, `/admin/trm/{id}`, `TRMEntry`, `TRMEntryWrite` (D8); the tag description names SCR-033 and this change.

  Verification: Redocly lint, `python3 scripts/check_openapi_conventions.py` with its test, `python3 scripts/check_openapi_authorization.py` and `python3 scripts/test_check_openapi_authorization.py` pass (the summary line counts four more implemented and four fewer planned operations; the test is adjusted to it); no `x-oea-authorization` of an existing operation changed; `importContinuumPackage` stays planned; backend models and `frontend/src/shared/api/generated/schema.d.ts` regenerated and compiling.

## 2. Database

- [ ] 2.1 Flyway migration V70 `continuum_trm` (D1): seven nullable columns of `continuum_model` (five FK `metatypes.id`, two FK `property_definitions.id`, `ON DELETE SET NULL`); no new grant beyond the table grants (checked). Use the next free version if V70 is taken.

  Verification, in `ContinuumModelMigrationTests`: the existing row keeps its nineteen parts with the seven new ones null; each column takes an ID and becomes null when its metatype or property is deleted; `oea_app` can update them.

## 3. Backend

- [ ] 3.1 Continuum model parts (D1): `ContinuumModels.Part` gains `TRM_CATEGORY` (element), `CLASSIFIED_IN`, `PREFERRED_STANDARD`, `ACCEPTED_ALTERNATIVE`, `DEPRECATED_OPTION` (connection), `EVALUATION_CRITERIA` (text or string), `LAST_REVIEWED` (date); the rules "TRM category other than ABB, SBB, pattern, reference architecture" and "the three assignment parts pairwise distinct"; `ContinuumModelStore`, controller mapping, `PackageDefinition` and `PackageValidator`.

  Verification, parameterized in `ContinuumModelTests`: each part set to a fitting element → 200 and audited with `parts` naming it; each of the wrong kind → 422 naming it; TRM category equal to each building block part → 422 naming `trmCategory`; preferred standard equal to accepted alternative or deprecated option → 422 naming the second; deleting the metatype or property unsets the part without audit; an unchanged write keeps the version; a package naming a metatype of another package as `trmCategory` → 422 naming `/continuumModel/trmCategory`.
- [ ] 3.2 Package `oea-starter-continuum` 1.3.0 (D1): `packages/oea-starter-continuum.json` with the two properties, the five metatypes, labels en/de, the viewpoint additions and the seven parts; the description names the TRM; the package history copy of 1.2.0 under `backend/src/test/resources/package-history/`.

  Verification, in `ContinuumStarterPackageTests`, `StarterPackagesTests` and a new `ContinuumPackageUpdateFrom120Tests`: a fresh import fills twenty-six parts and creates no entity; update from 1.2.0 with ABBs, SBBs, values and a diagram keeps every ID, entity, value and diagram, adds the seven elements and lists only the seven parts; updates from 1.0.0 and 1.1.0 list their parts plus the seven; endpoints of the four connection types (allowed and `SOURCE_NOT_ALLOWED`, `TARGET_NOT_ALLOWED`); "Evaluation Criteria" 2000 accepted, 2001 → 422; the German labels.
- [ ] 3.3 Hierarchy rules (D2): `io.oea.app.continuum.TrmRules.checkParent` called from `setEntityParent`, the batch, the diagram save (nesting), `createTrmCategory` and the restores; level and subtree depth from one recursive query.

  Verification, parameterized in a new `TrmHierarchyTests`: TRM category under TRM category stored; under an application component, an application component under a category, a category under a structuring aid → 422 `TRM_PARENT_INVALID` naming `parentEntityId` on `setEntityParent`, the batch and the diagram save, nothing changed; level 5 accepted, level 6 → 422 `TRM_DEPTH_EXCEEDED`; a moved subtree reaching 6 → 422, reaching 5 → stored; a descendant as parent → the existing 422; the restore of a child whose parent stays deleted → top level, accepted; with `trmCategory` unset no rule applies.
- [ ] 3.4 Assignment rules (D3): `TrmRules.checkAssignments` called with `ContinuumRules` on the batch, `createConnection`, the diagram save, the restores and `updateTrmCategory`.

  Verification, parameterized in a new `TrmAssignmentRulesTests`: one preferred standard stored, a second → 422 `TRM_PREFERRED_NOT_UNIQUE` on each path; the same SBB by two types or twice by one type from one category → 422 `TRM_SBB_NOT_EXCLUSIVE` on each path; the same SBB from two categories stored; a connection restore and an entity restore that would break a rule → 422 and nothing restored; with a deleted earlier connection the new one is accepted; one query per batch for the touched categories (query count).
- [ ] 3.5 TRM operations (D4, D9): `io.oea.app.continuum.TrmCategories` with `io.oea.core.continuum.TrmCategoryStore` (tree with counts in a constant number of statements), `ContinuumController` methods; create and update through `EntityBatch`; "Last Reviewed" set to today UTC from the injected clock; assignment diff with create and soft delete; 409 `continuum-model-incomplete` with the missing parts.

  Verification, in a new `TrmCategoriesTests` and the Cucumber feature `continuum/trm-categories.feature` (scenarios of `continuum/trm-categories`): tree order, levels, counts (deleted classified entity not counted), `stale` at 12 months (2025-12-13 stale, 2025-12-14 not, null stale), `staleMonths` 1 and 120 → 200, 0 and 121 → 400; 5000 nodes → `truncated` false, 5001 → true with 5000 items; restricted "Last Reviewed" and "Evaluation Criteria" null with the flag and no `property-override-access`; create 201 with level and today; update: review date today, unchanged save changes only the date with a new version, name 255 accepted, 256 and empty → 400, evaluation criteria 2000 accepted, 2001 → 400, lists 100 accepted, 101 → 400, an ABB → 422 naming the list, a duplicate across lists → 422 `TRM_SBB_NOT_EXCLUSIVE`, assignment replaced in one transaction with audit; removal without `entity:delete` → 403; no `If-Match` → 428, stale → 412; open issue → 409 `entity-blocked`; unknown or non-category ID → 404; without `entity:read` / `entity:write` → 403; incomplete model → 409 naming the part.
- [ ] 3.6 Imported categories (D4): the exception for the `evaluationCriteria` and `lastReviewed` parts in the write protection of imported entities, on every write path; `updateTrmCategory` rejects a changed name or description and a removed imported assignment.

  Verification, in `TrmCategoriesTests` and `ImportedBuildingBlocksTests` with imported fixtures: own preferred standard and evaluation criteria on an imported category stored with the review date; rename, description change, move and delete → 422 `IMPORTED_READ_ONLY`; removing an imported assignment → 422; evaluation criteria and "Last Reviewed" through the batch stored; another package property of an imported ABB still → 422; an own subcategory under an imported category stored.
- [ ] 3.7 Deviation (D5): the deviation query in `io.oea.core.continuum` used by the entity details, the portal entity details, `queryCatalog`, `queryPortalCatalog` and the dashboard table data; one statement per details read and per page.

  Verification, in a new `TrmDeviationTests`: not listed and deprecated option deviate; preferred standard and accepted alternative conform; a category with only deprecated options produces none; set later → appears; classification, instance-of, SBB or category deleted → gone; 20 and 21 categories (20 named, counts 20 and 21); portal details and portal catalog; catalog row `true`/`false`, join row and connection `false`; restricted governance status changes nothing and audits nothing; parts unset → none; a write of a deviating entity is not blocked; query count per page constant.
- [ ] 3.8 Deletion (D6): no code beyond the rules; verification in `TrmCategoriesTests`: deleting a category with 3 subcategories, an assignment and 2 classified entities deletes the 4 categories and their connections and not the entities; the preview names them; the restore brings the cascade back with the levels.

## 4. Frontend

- [ ] 4.1 API client and composables: `features/continuum/api/trm.ts` (`listTrmCategories`, `getTrmCategory`, `createTrmCategory`, `updateTrmCategory`), using `setEntityParent`, `previewEntityDeletion` and `deleteEntity` from their features.

  Verification, in `trm.spec.ts`: parameters and `If-Match` passed; errors mapped (412, 422 with field, 409 with missing parts).
- [ ] 4.2 SCR-033 (D7): `features/continuum/pages/TrmPage.vue` with the route `/continuum/trm`, the tab in `ContinuumTabs.vue`, `TrmTree.vue` (expand, drag and drop with blocked drops for self, descendants, depth over 5 and imported nodes), `TrmDetailPanel.vue`, `TrmCategoryForm.vue` (exclusive selects of SBBs, up to 100 each, read-only name and description for imported), "Mark as reviewed", the review filter (6, 12, 24 months) and the selected node in the URL, the delete dialog with the classified-entities warning, empty and incomplete states, the truncation hint; i18n en and de.

  Verification, in `TrmPage.spec.ts`: tree with badge, standard and counts; filter shows stale nodes and their ancestors and survives a reload; a blocked drop sends no request, an allowed drop calls `setEntityParent`; the form disables an SBB chosen in another list, shows a 422 at its field, reloads on 412 with the message; imported category read-only fields with the hint; reader without `entity:write` sees no actions, without `entity:delete` no delete; empty and incomplete states; "Mark as reviewed" saves unchanged fields.
- [ ] 4.3 Deviation notice and marker (D5): the notice in the entity details (SCR-012) and the portal entity view (SCR-051), the marker in the catalog tables of work area, portal and dashboard; i18n.

  Verification, in the existing specs of these components: notice with 1, 20 and 21 categories (names and "+1"), none for null; marker for `trmDeviation` true, none for false.
- [ ] 4.4 Continuum model section on SCR-030: the seven TRM parts with their kind filters.

  Verification, in `ContinuumModelSection.spec.ts`: the parts offered with fitting metatypes and properties only; 422 naming a part shown at it.
- [ ] 4.5 Screen story `frontend/src/screens/SCR-033-trm.stories.ts` with the mock data in `frontend/src/test/trm.ts`; the stories of SCR-034 and SCR-036 show the third tab.

  Verification: Storybook build passes; `python3 scripts/check_screens.py` passes after CI generates the images.

## 5. Documentation

- [ ] 5.1 `docs/screens/SCREENS.md`: SCR-033 renamed "Technical Reference Model", described per D7, status `implemented`, the legacy SVGs `trm-config-*.svg` deleted; SCR-034 and SCR-036 name the third tab; SCR-012, SCR-020 and SCR-051 name the deviation notice or marker.
- [ ] 5.2 Data model (design "Data Model"): `docs/data-model.puml`, `business-objects/trm-category.md`, `entity.md`, `solution-building-block.md`.
- [ ] 5.3 Manual en and de: `usage/continuum.md` (the TRM tab, the review filter, the deviation), `administration/metamodel-packages.md` (1.3.0), `administration/metamodel-editing.md` (the seven parts); the German pages translated in the same change.
- [ ] 5.4 Requirements: US-115, US-116, US-117 status `done`, US-111 AC3 done, with the realignments of the proposal noted in REQ-115, REQ-116, REQ-117; `python3 scripts/generate_traceability.py`; `docs/audit-event-catalog.md` for `metamodel.continuum-model-updated`.

  Verification for 5.1–5.4: `python3 scripts/validate_links.py`, `python3 scripts/check_screens.py`, `python3 scripts/generate_traceability.py --check`, markdownlint-cli2 with `.markdownlint.json`.

## 6. Checks

- [ ] 6.1 `openspec validate us-115-trm-categories --strict` and `openspec validate --specs --strict`; backend `./mvnw verify`; frontend lint, type check, unit tests and Storybook build; the checks of AGENTS.md "Before Pushing".
