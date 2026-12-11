# Tasks

## 1. Contract

- [x] 1.1 `api/openapi.yaml` (D2, D3, D5, D7, API changes of the design):
  - `getContinuumModel` and `updateContinuumModel` (`/metamodel/continuum-model`, `If-Match`, 403 `MetamodelForbidden`, 412, 413, 422, 428, 429) with `ContinuumModel` and `ContinuumModelWrite` (`additionalProperties: false`);
  - `createContinuumBuildingBlock` (`POST /continuum/building-blocks`, `entity:write` with the condition of the batch for restricted properties) with `ContinuumBuildingBlockCreate` (`additionalProperties: false`; `properties` `maxItems: 50`, `implementsIds` `maxItems: 50` and `uniqueItems`; name and description without a schema length, checked by the batch with 422 at the field) and `ContinuumBuildingBlockCreated`, and 201, 400, 401, 403, 413, 422, 429 (D9);
  - `listContinuumBuildingBlocks` (`GET /continuum/building-blocks`, `entity:read`) with `kind`, `level` (UUID or `none`), `q` (`maxLength: 100`), `PageSizeParam` 1–200, `CursorParam`, and 400, 401, 403, 422, 429; `ContinuumBuildingBlock` and `ContinuumBuildingBlockPage`;
  - the package section `continuumModel` and `continuumModelFilled` in the import result;
  - the codes `REFINEMENT_CYCLE`, `REFINEMENT_NOT_UNIQUE`, `INDUSTRY_REQUIRED` in the descriptions of `batchWriteEntities`, `createConnection`, `saveDiagramView`, `restoreDeletedEntity`, `restoreEntity` and the solution delta operations, and the restore reasons `refinement-cycle` and `refinement-not-unique`;
  - remove `getContinuumConfig` and `updateContinuumConfig`; keep `importContinuumPackage` planned; update the tag "Enterprise Continuum" (SCR-034 implemented).

  Verification: Redocly lint, `check_openapi_conventions.py`, `check_openapi_authorization.py` and its test `test_check_openapi_authorization.py` pass; the four new operations carry `x-oea-authorization` as in D2, D5 and D9; the frontend types are regenerated.

## 2. Package and database

- [x] 2.1 `packages/oea-starter-continuum.json` 1.0.0 (D1) with stable UUID v5 IDs, en and de labels, the viewpoint "Enterprise Continuum" and the section `continuumModel`; no entity.

  Verification, in the starter package tests:
  - the package list shows `oea-starter-continuum` with six metatypes next to the three other packages;
  - the import alone and next to TOGAF, BPMN and organization succeeds, creates six metatypes with `scope=imported` and no entity, and a re-import changes nothing;
  - an organization property "Industry" makes the import fail with 409 naming it, and nothing is stored;
  - "Refines" SBB → SBB and "Implements" ABB → ABB give 422 `SOURCE_NOT_ALLOWED`; "Instance Of" from an Application Component to an SBB and "Conforms To" to an ABB are stored;
  - an SBB through the batch without "SBB Governance Status" gives `MANDATORY_MISSING`; an ABB with level `organization`, maturity `established` and status `proposed` is stored (US-107 AC1);
  - parameterized text limits, each first value stored and each second rejected with 422 naming the property: "Industry" 100/101, "Product Version" 100/101, "Vendor" 255/256, "Evaluation Notes" 3000/3001, "Specifications" 10000/10001;
  - a diagram with the viewpoint "Enterprise Continuum" places an ABB and an SBB and connects them by "Implements".
- [x] 2.2 Flyway migration V66 `continuum_model` (one row with version; the part columns as nullable foreign keys to `metatypes`, `property_definitions` and `enum_values` with `ON DELETE SET NULL`, the value parts also cleared when their property part is cleared). Use the next free version number if V66 is taken when the change is implemented.

  Verification: the migration test; deleting a metatype, a property definition and an enum value clears the matching parts.

## 3. Backend

- [x] 3.1 `ContinuumModels` with the endpoints and the package section (D2, D3), on the pattern of `LineageModels`.

  Verification, parameterized where possible:
  - each part of the wrong kind gives 422 naming the part: a connection metatype as `abb`, an element metatype as `refines`, a string property as `continuumLevel`, an enum property as `industry`, a text property as `governanceStatus`;
  - a value of another property as `industryLevel` gives 422 naming `industryLevel`, a value of `continuumLevel` is accepted; `prohibitedStatus` without `governanceStatus` gives 422 naming `prohibitedStatus`; `abb` equal to `sbb` gives 422 naming `sbb`;
  - 403 without `metamodel:write` with nothing audited, reading with `entity:read` or `metamodel:write` only (403 with neither);
  - 412, 428 and 403 `metamodel-locked`;
  - a change audits `metamodel.continuum-model-updated` with the changed parts and raises the version; an unchanged write keeps the version and audits nothing;
  - a deleted metatype, property definition and enum value unset their parts (and the value part of a deleted property);
  - the import of `oea-starter-continuum` fills the eleven parts, lists them in `continuumModelFilled` and audits each with the cause `package-import`; a set continuum level of the organization is kept and the industry level stays unset and is not listed; a metatype of another package as `abb` gives 422 naming `/continuumModel/abb` and nothing is stored.
- [x] 3.2 `ContinuumRules`: the refinement rules in `EntityBatch` and `EntityUndeletion`, the industry rule in `EntityValidator`, under one advisory lock of the refinement graph (D4).

  Verification, parameterized over the batch, `createConnection` and the diagram save where the rule is the same:
  - "A refines B" after "B refines A" gives 422 `REFINEMENT_CYCLE` with "Cycle detected: A → B → A" (US-107 AC2); "A refines A" names "A → A"; "C refines B" after "B refines A" is stored; a deleted "B refines A" does not count;
  - a cycle of 20 ABBs names 20 entities without "…", a cycle of 21 names 20 followed by "…";
  - an atomic batch with "B refines A" and "A refines B" gives 422 naming `connections[1]` and stores nothing; with `atomic: false` the first is stored and the second fails;
  - the diagram save with a closing "Refines" gives 422 naming `newConnections[i]` and stores nothing of the save;
  - a second refinement of one source gives 422 `REFINEMENT_NOT_UNIQUE` naming the refined entity; two ABBs refining the same ABB are stored;
  - with the refines part unset, a cycle is stored;
  - the restore of a deleted ABB leaves the later of two cascade connections that would close a cycle deleted with `refinement-cycle` and restores the other; restoring a deleted refinement alone while its source refines another ABB gives 422 `REFINEMENT_NOT_UNIQUE`, and one that closes a cycle 422 `REFINEMENT_CYCLE`;
  - industry: an ABB with level `industry` and no "Industry" gives 422 `INDUSTRY_REQUIRED` naming "Industry" (US-107 AC3) through the batch, the diagram save (also a new entity, which is otherwise created incomplete), a solution delta `new` and `modified`, and a version restore; with "Banking" it is stored; removing the industry of such an ABB is rejected and the value kept; level `organization` without industry is stored; an SBB with level `industry` without industry is stored; with the industry level part unset the rule does not apply;
  - two concurrent transactions that each add one half of a cycle: one succeeds, the other gets `REFINEMENT_CYCLE`.
- [x] 3.3 `ContinuumLibrary` and the controller for `listContinuumBuildingBlocks` (D5).

  Verification:
  - an ABB with level `organization` refining "Identity Provider" is listed under that level with its refined ABB; an SBB with status `approved` lists its two implemented ABBs and the number 2 (US-107 AC1, US-108 AC1);
  - `kind`, `level`, `none` and `q` filter as specified; subtypes are included; deleted entities and deleted connections are left out; sort by name then ID;
  - implemented ABBs: 20 listed with `implementsCount` 20, 21 gives 20 listed and `implementsCount` 21;
  - limits: page size 1 and 200 answered, 0 and 201 → 400; `q` of 100 characters answered, 101 → 400; a foreign cursor → 400; `level` of another property or with `continuumLevel` unset → 422 naming `level`;
  - with `abb` and `sbb` unset an empty page;
  - 403 without `entity:read`;
  - a `role-restricted` "Continuum Level" is left out and marked restricted for a reader without its read role, the item is found under `none` and not under its level, and present for its read role; the same for "SBB Governance Status";
  - an override role read writes one `property-override-access` with the channel `continuum-library`; other reads write nothing.
- [x] 3.4 `createContinuumBuildingBlock` in `ContinuumLibrary` through one atomic `EntityBatch` (D9).

  Verification, parameterized where possible:
  - an ABB with level `organization`, maturity `established`, status `proposed` and a refined ABB gives 201, the entity and the "Refines" connection exist, both audited as `entity.created` with one batch ID (US-107 AC1); an SBB with status `approved` and two implemented ABBs gives 201 with two "Implements" connections (US-108 AC1); an SBB with 0 implemented ABBs is created;
  - an ABB named like an ABB of another level is created (owner decision 2026-12-10);
  - level `industry` without "Industry" gives 422 `INDUSTRY_REQUIRED` naming the property, with "Banking" 201 (US-107 AC3); a missing governance status gives `MANDATORY_MISSING`;
  - boundaries: name of 255 characters accepted and 256 → 422 naming `name`, a blank name → 422; description of 2000 accepted and 2001 → 422 naming `description`; 50 implemented ABBs accepted and 51 → 400; 50 property values accepted and 51 → 400; a duplicate ID in `implementsIds` → 400; the package property limits of task 2.1 at their fields;
  - `refinesId` of an SBB, a deleted ABB or an unknown ID → 422 naming `refinesId`; an `implementsIds` entry of an SBB → 422 naming `implementsIds[i]`; `refinesId` with `kind=sbb` and `implementsIds` with `kind=abb` → 422 naming the field;
  - `kind` with its part unset → 422 naming `kind`; a non-empty `refinesId` with the refines part unset → 422 naming `refinesId`;
  - 403 without `entity:write`; a `role-restricted` property value without its write role → 403; nothing is stored and nothing audited for every rejected request.
- [x] 3.5 Cucumber feature `continuum-building-blocks.feature` with the backend scenarios of the delta specs (continuum model, rules, library, creation, continuum starter package).

  Verification: the feature passes in `mvn verify`.

## 4. Frontend

- [x] 4.1 Section "Continuum model" on SCR-030 (D8), as the section "Lineage model"; i18n en/de.

  Verification: component tests: the parts are shown to a reader without a save action; Kurt sets "Product" as SBB and saves with the version; changing the continuum level clears the industry level and offers the values of the new property; a 412 shows "Changed by someone else meanwhile" with "Reload"; a 422 names the part.
- [x] 4.2 `ContinuumLibraryPage.vue` with the route `/continuum` and the menu entry "Enterprise Continuum" in `AppHeader` for `entity:read` (D6); i18n en/de; `test:csp` opens the page (canned answers).

  Verification: component tests: the columns in enum order with "No level"; a card with name and "Show details", kind, "Refines <name>" or "Implements <names>" with "+1" for 21 ABBs and the governance status; "Restricted" for a restricted value; "Load more" loads the next page of a column; kind and name filter kept in the URL and restored from it; the name input accepts 100 characters and not a 101st; "The continuum model is incomplete" with the link for `metamodel:write` and without it for others; the empty state; no edit or delete action for a holder of `entity:write` and `entity:delete`; no menu entry without `entity:read`; `test:csp` passes.
- [x] 4.3 Dialog "New building block" on SCR-034 (D9), with `PropertyInput` and the ABB search of the library; i18n en/de.

  Verification: component tests: the button only for `entity:write` and a complete model; the fields for ABB (Refines) and SBB (Implements, Vendor, Product Version, Evaluation Notes); "Industry" marked required while the level is "industry"; the name input takes 255 characters and refuses a 256th, the description takes 2000 and refuses a 2001st, the implemented ABBs take 50 and refuse a 51st with a message; a 422 keeps the input and shows each error at its field (`name`, `properties[<id>]`, `refinesId`, `implementsIds[i]`); after 201 the dialog closes and the card appears in its column; a 403 shows a message.
- [x] 4.4 Story SCR-034 (Library, Restricted, Incomplete model, Empty, New building block) in `frontend/src/screens/`; story SCR-030 with the section "Continuum model"; SCREENS.md: SCR-034 renamed "Enterprise Continuum library" with a description of the view and status `implemented`, the legacy SVGs `continuum-light.svg` and `continuum-dark.svg` deleted and replaced by the generated images (AGENTS.md "On Screen Changes"); SCR-030 names the section "Continuum model"; the menu entry in SCR-010 if listed there.

  Verification: `test:stories` passes including a11y; `check_screens.py` passes.

## 5. Wrap-up

- [x] 5.1 Manual en and de: `usage/continuum.md` (the library, building blocks as entities, the form "New building block", editing them in diagrams of "Enterprise Continuum", refinement and the rules; `covers` SCR-034), `administration/metamodel-packages.md` (the continuum package), `administration/metamodel-editing.md` (the continuum model); the VitePress sidebar.

  Verification: `check_manual.py` and the VitePress build pass.
- [x] 5.2 Doc sync: `docs/data-model.puml` (`continuum_model`) and the notes in `business-objects/architecture-building-block.md` and `solution-building-block.md` (Data Model of the design); the sprint plan status of change 5a; US-107 status (US-108 and US-111 stay open until 5b); regenerate `requirements/traceability.md` with `python3 scripts/generate_traceability.py`.

  Verification: `generate_traceability.py --check` and `python3 scripts/validate_links.py` pass.
- [x] 5.3 All local checks of AGENTS.md "Before Pushing" and of the CI job "Requirements completeness"; `openspec validate us-107-continuum-building-blocks --strict` and `openspec validate --specs --strict`; markdownlint; backend `mvn verify`; frontend unit tests, type check, build, `test:stories`, `test:csp`.

  Verification: all pass.
