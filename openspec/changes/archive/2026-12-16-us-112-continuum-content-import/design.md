# Design

## Context

- **Owner decisions.** 2026-12-14: OEA ships its own TRM taxonomy, structured after the TOGAF TRM with the source named, instead of the TOGAF 10 TRM content of The Open Group. 2026-12-16: the shipped package brings the TRM categories and generic ABBs; a building block that a newer package version no longer contains stays imported and unchanged.
- **Building blocks are entities.** ABB, SBB, pattern, reference architecture and TRM category are entities of the metatypes the continuum model names (`continuum/continuum-model`, 26 parts, `oea-starter-continuum` 1.3.0); refinement, implementation, composition, related patterns, classification and the three TRM assignments are connection types. The rules run on every write path: metatype rules, mandatory properties, the refinement cycle and industry rule (`ContinuumRules`, `EntityValidator`), the TRM hierarchy and assignment rules (`TrmRules`, `EntityHierarchy.checkParent`).
- **Origin marking.** V67 added `source_package_id`, `source_package_version` and `source_package_name` to `entities` (entities and connections); `continuum/imported-building-blocks` answers them as `sourcePackage` and rejects writes to package content with 422 `IMPORTED_READ_ONLY`. No operation sets the columns yet; the tests use fixtures. `ImportedEntities` decides which fields are locked (`lockedChanges`, `lockedProperty`: on a TRM category "Evaluation Criteria" and "Last Reviewed" stay writable).
- **Entity identity and the write path.** Entities have integer IDs (`entities.id SERIAL`, V6) and an optional, unique, immutable `external_id`. `EntityBatch` offers in-transaction writes (`createInTransaction`, `createConnectionsInTransaction` with endpoints by external ID, `updateInTransaction`) that collect all issues before writing (`AtomicBatchFailedException`), each with its own batch ID; `EntityHierarchy.checkNewParent` / `placeNew` place a new entity, `setParentInTransaction` moves one and rejects an imported entity. `app.hierarchy` depends on `app.entity`, not the reverse (ADR-028, `CycleRules`).
- **Metamodel packages.** `metamodel/package-import` imports metatypes atomically with `metamodel:write`, answers conflicts as 409 `urn:oea:problem:package-conflict` and audits with a batch ID; `StarterPackages` reads `classpath*:packages/*.json` at startup. `RequestSizeLimitFilter` enforces the import limit of REQ-184 by path (413 `package-too-large` before the body is read), configured as `oea.metamodel.import.max-size` (default 10 MB) in `RequestSizeConfiguration`. No operation of the contract uses `multipart/form-data` yet.
- **Contract.** `importContinuumPackage` (`/admin/continuum/import`) is `x-oea-status: planned`, multipart with `strategy` `merge`/`replace`. SCR-035 is a legacy mockup (`package-import-*.svg`) with the steps Upload, Preview, Conflicts, Confirm.

## Goals / Non-Goals

**Goals:** the content package format, the safe parsing and validation, the conflicts with "Skip" and "Update", the atomic import with origin and audit, the operations, the shipped package `oea-trm` and SCR-035 (US-112, US-113, US-114).

**Non-Goals:**

- package deactivation (UC-18 A3) and deleting imported content;
- signatures of packages (the legacy mockup shows one);
- exporting content packages;
- importing instance entities (applications, servers) or diagrams: a content package carries building blocks and TRM categories only;
- an automatic check for newer package versions (UC-18 out of scope);
- importing into a solution or plateau: the import writes the repository.

## Decisions

### D1 – Content package format

A content package is a JSON or YAML document, told apart by the file extension of the upload (`.json`; `.yaml`, `.yml`):

| Member | Content |
|---|---|
| `formatVersion` | `"1"`; another value → error |
| `kind` | `"continuum-content"`, distinguishing it from a metamodel package |
| `packageId` | `^[a-z0-9][a-z0-9-]{1,62}$`, 2–63 characters (the constraint of V67) |
| `packageVersion` | 1–32 characters (V67) |
| `name` | 1–200 characters (V67; the shown name of the origin) |
| `publisher` | 1–200 characters |
| `description` | optional, at most 2000 characters |
| `source` | optional, at most 2000 characters: the attribution shown in the preview |
| `elements` | 0–5000 elements |
| `connections` | 0–20000 connections |

An element: `id` (UUID), `part` (`abb`, `sbb`, `pattern`, `referenceArchitecture`, `trmCategory`), `name` (1–255, `EntityValidator.NAME_MAX_LENGTH`), `description` (at most 2000, as `entities.description`), `parentId` (optional, only on a `trmCategory` element: the ID of a `trmCategory` element of the same package) and `values` (optional): a map from a continuum model value part (`continuumLevel`, `industry`, `governanceStatus`, `architectureGovernanceStatus`, `problem`, `evaluationCriteria`) or a property definition ID to a value written as the entity batch writes it (`PropertyWriteValue.value`, an enum by its value text), at most 100 entries.

A connection: `id` (UUID), `part` (`refines`, `implements`, `composedOf`, `relatedTo`, `classifiedIn`, `preferredStandard`, `acceptedAlternative`, `deprecatedOption`), `sourceId`, `targetId` (IDs of elements of the same package), optional `description` (at most 2000) and `values` as above. Its name is the default of every connection write, "Source → Target".

- **Parts instead of metatype IDs:** a package works in every instance whose continuum model sets the parts it uses, also when the organization mapped the parts to its own metatypes. A part the package uses that is unset → error `CONTINUUM_MODEL_INCOMPLETE` naming the part, the code `TrmCategories` and `ContinuumLibrary` already answer for an unset part (no new code).
- **Package IDs are external IDs:** entity IDs are integers (`entities.id SERIAL`, V6), so the UUID of an element or connection is stored as the entity's `external_id` in canonical lower-case form. `external_id` is unique over active and deleted entities (V6) and cannot change after creation (`EntityValidator` keeps the stored one), so a re-import finds its content again by it and "ID conflict" (REQ-114) means the same external ID. A package gives stable UUIDs (OEA uses UUID v5 of the package ID and a key).
- **Not offered:** the parts `instanceOf` and `conformsTo` (they connect instance entities, which a content package does not carry) and the value part `lastReviewed` (the review date is the organization's: it stays writable on an imported category, design D4 of us-115-trm-categories); the import leaves "Last Reviewed" empty (assumption A4).
- **Parents only in the TRM:** `parentId` on another part is an error; building blocks relate through connections, and the TRM rules allow no other parent for a category.
- **Endpoints inside the package:** `parentId`, `sourceId` and `targetId` name elements of the package only; a package cannot attach content to entities of the instance.

### D2 – Safe parsing

- **Size (REQ-184: one instance-wide import limit):** the setting `oea.metamodel.import.max-size` (`OEA_METAMODEL_IMPORT_MAXSIZE`, default 10 MB), today the limit of `POST /metamodel/import`, also limits the uploaded file. The upload is multipart, so the request is larger than the file: `RequestSizeLimitFilter` limits the two upload paths to the setting plus 1 MiB (the envelope and the `update` part, at most 25000 UUIDs) with the problem type `package-too-large` (413 before the body is read), and the multipart resolver limits the file part to the setting itself (`spring.servlet.multipart.max-file-size` and `max-request-size` bound to it in `RequestSizeConfiguration`; Spring's default of 1 MB per file would cut the limit), answered as 413 `package-too-large`. A file of exactly the limit is accepted, one byte more is rejected. The shipped package is read from the classpath.
- **File type:** by the extension of the file name; another extension → 422 with the error `UNSUPPORTED_FILE_TYPE` on `file` (the contract declares no 415 anywhere, and the error list is the answer of every rejected file).
- **Parsers:** Jackson 3 for JSON and YAML (`jackson-dataformat-yaml` is a dependency already, for `ContractAuthorizationRules`, so no third-party component is added); YAML without anchors, aliases, explicit tags and merge keys (each an error, no type instantiation, REQ-184 AC1, AC2), one document per file; nesting depth at most 20 (`StreamReadConstraints.maxNestingDepth`), a duplicate key is an error. The YAML code-point limit is set to the size setting, so that Jackson's default of 3 MB does not reject a YAML file below the limit.
- **Locations:** the reader records the line of each JSON pointer while parsing, so that every error names `line` and `field` (the pointer, e.g. `/elements/12/name`) beside `code` and `message`.
- **Error list:** at most 100 errors, then `truncated` true. Syntax errors stop the parsing at the first one.

### D3 – Validation: one rule set, two stages

The rules are those of the write path; the import reuses its static checks instead of copying them. Only what the write path checks against the repository and the package cannot be written yet is computed over the package.

**Stage A – the package (preview and import, before the transaction, every error with line and field).** In this order, collecting the errors of a stage before stopping:

1. **Schema:** the members of D1 with their types, formats and limits; unknown members are errors.
2. **Package consistency:** unique IDs across elements and connections; `parentId`, `sourceId` and `targetId` name elements of the package; the parts the package uses are set (`CONTINUUM_MODEL_INCOMPLETE`).
3. **Static write rules, by the code of the write path:** `EntityValidator.check` for each element and connection (property mapping and types, enum values, lengths, mandatory properties, the industry rule `INDUSTRY_REQUIRED`, `PROBLEM_REQUIRED`); `MetatypeRules.allows` for the endpoints (`SOURCE_NOT_ALLOWED`, `TARGET_NOT_ALLOWED`); `TrmRules.checkParent` with the levels of the package tree (`TRM_PARENT_INVALID`, `TRM_DEPTH_EXCEEDED`, at most `TrmRules.MAX_LEVEL` 5).
4. **Rules over the package graph (new code, because `ContinuumRules` and `TrmRules.checkAssignment` read the repository):** a cycle of `refines` connections → `REFINEMENT_CYCLE` with the message of `ContinuumRules` ("Cycle detected: A → B → C → A"), its field the first connection of the cycle; two preferred standards of one category or an SBB assigned twice to one category → `TRM_PREFERRED_NOT_UNIQUE`, `TRM_SBB_NOT_EXCLUSIVE`.

- **Mandatory properties:** a property the package mapping makes mandatory is an error when missing. A property mandatory only by the organization (an own property or an own necessity override, ADR-049) is a warning `MANDATORY_MISSING`: the entity is created incomplete and marked as the diagram canvas marks it, since a package cannot know the organization's properties; the log counts these entities as `incomplete`.

**Stage B – the repository (import only, in the transaction, through the write path).** The writes of D6 run `ContinuumRules.check`, `TrmRules.checkAssignment`, `EntityHierarchy` and the reference checks of `EntityValidator` against the repository, which adds the rules that depend on the organization's own content: a refinement cycle closed by an own connection between imported ABBs, a preferred standard or SBB assignment clashing with an own assignment of an updated category, the TRM depth with own subcategories below an updated category. Each failure is answered as in stage A: the item path of the write (`entities[i]`, `connections[i]`) is mapped back to the package pointer and its line.

The preview therefore reports the errors of stage A; the import reports those of stage A and B. A package with errors is answered with 422 `urn:oea:problem:invalid-package` and `errors` (D2); nothing is stored.

### D4 – Conflicts and updates

A conflict is an element or connection of the package whose external ID (D1) exists in `entities`, active or deleted. The preview lists each with the package name and kind, the existing name, kind and origin, and `updatable`:

- **Updatable** when the existing entity is active, imported from the same package ID, of the metatype the part names now, for a connection with the same endpoints, and not blocked by an open issue of a solution (`EntityBlocks`).
- **Not updatable** otherwise, with the reason `own`, `other-package`, `deleted`, `other-type`, `other-endpoints` (a connection whose source or target differs; endpoints of a connection never change) or `blocked`: only "Skip".

The import request names the conflicts to update (`update`, UUIDs, at most 25000 = 5000 + 20000, unique); every other conflict is skipped (default "Skip", US-114 AC2). An ID in `update` that is a conflict but not updatable at the import → 422 `PACKAGE_UPDATE_NOT_ALLOWED` naming it, nothing stored; an ID that is no conflict is ignored.

- **Update** replaces exactly the package content the organization cannot change (`ImportedEntities.lockedChanges`, `lockedProperty`): name, description, the values of package properties that are locked, the parent of a category, and for a connection its description and locked values; and it sets the origin version and name to the imported ones. Everything writable on an imported entity stays: values of organization-own properties (ADR-049), "Evaluation Criteria" and "Last Reviewed" of a TRM category (set from the package on creation only), own connections and the documentation. A changed entity gets a new version with `entity.updated`; an unchanged one none, but its origin version moves on.
- **Skip** keeps the entity as it is, the origin version included.
- **Consequences of a skip:** a new connection of the package whose source or target is a skipped conflict that is not updatable is skipped too and logged with the reason `endpoint-skipped`; a new category whose parent is such a conflict is imported at the top level, logged with the reason `parent-skipped`. A skipped updatable element keeps its connections; new connections to it are created.
- **No longer in the package (owner decision 2026-12-16):** active entities imported from the same package ID that the package does not contain stay unchanged and imported with their old origin version; the preview and the log count and list them (at most 100 names, then the count).
- **Downgrade:** importing an older version of a package is allowed; the preview shows the imported and the new version.

### D5 – Operations

All under the tag "Enterprise Continuum", `x-oea-authorization` `{"access": "permission", "permissions": ["metamodel:write"]}` (an import changes the governed base of the instance, as a metamodel package; UC-18 precondition "admin permission"; assumption A1):

| Operation | Path | Answer |
|---|---|---|
| `listContinuumPackages` | `GET /continuum/packages` | the shipped content packages, ordered by `packageId`: ID, name, version, publisher, description, source, counts per kind, the first 12 top-level TRM category names, `importedVersion` (null when never imported) |
| `previewShippedContinuumPackage` | `GET /continuum/packages/{packageId}/preview` | `ContinuumPackagePreview`; 404 for an unknown ID |
| `importShippedContinuumPackage` | `POST /continuum/packages/{packageId}/import` | JSON body `ContinuumPackageImportRequest` `{update: [...]}`; 200 `ContinuumPackageImportLog`; 404, 409, 422 |
| `previewContinuumPackage` | `POST /continuum/packages/preview` | `multipart/form-data` with `file` (binary); 200 `ContinuumPackagePreview`; 413, 422 |
| `importContinuumPackage` | `POST /continuum/packages/import` | `multipart/form-data` with `file` and the optional part `update` (a JSON array of UUIDs, `encoding` `application/json`); 200 log; 409, 413, 422 |

- **Preview:** package metadata and source; `importedVersion`; counts per kind (ABB, SBB, pattern, reference architecture, TRM category, connections); the first 12 top-level TRM category names; `conflicts` (at most 25000, ordered by kind and name) with `conflictCount`; `noLongerInPackage` (names, at most 100) and its count. Not audited, stores nothing.
- **Stateless:** the upload is sent again with the import; the server keeps no staged package. The import recomputes the conflicts; a conflict that appeared after the preview is skipped unless named.
- **Import log:** per kind the counts `created`, `updated`, `unchanged`, `skipped`, `incomplete` and `noLongerInPackage`; the skipped connections and elements with their reason (at most 100, then the count); the batch ID. `failed` does not exist: the import is atomic.
- **Problem types:** a rejected package is 422 `urn:oea:problem:invalid-package`, the type of the metamodel import for the same meaning, here with the members `errors` (`ContinuumPackageError`: `line`, `field`, `code`, `message`; at most 100) and `truncated`; the metamodel import keeps its `pointer` and `location`. `PACKAGE_UPDATE_NOT_ALLOWED` is an error code in `errors`. A file above the limit is 413 `urn:oea:problem:package-too-large`. A concurrent own write that takes an external ID of the package during the import fails the unique index of V6 and is answered 409 `urn:oea:problem:conflict` ("retry the import"), nothing stored.
- **Concurrency:** imports of the same package ID are serialized by a transaction-scoped advisory lock (`pg_advisory_xact_lock`, as `EntityHierarchyStore.lock`); a second import waits and then sees the first one's content as conflicts.
- **Order of answers:** 401, 403, 404 (shipped), 413, 422 (file type, parse, schema, stage A, `PACKAGE_UPDATE_NOT_ALLOWED`, stage B), 409.
- **Contract conventions:** every request string property has a `maxLength` (`check_openapi_conventions.py`); the UUIDs of `update` are `format: uuid` and exempt; the content package schemas document the file format and carry the limits of D1, the server validates the parsed file against them (the file is binary in the request, so bean validation does not see it).
- **Removed:** `/admin/continuum/import` with `strategy`.

### D6 – Atomic import, origin and audit

- **One transaction (BR-01, US-114 AC3):** the import writes all elements, their parents and connections through the write path of entities in one transaction with one `EntityWriter.WriteContext` (one batch ID for the import and all its entity events): categories top-down so that each parent exists, then the other elements, then the connections. Any exception rolls back everything.
- **Reuse of `EntityBatch`:** its in-transaction methods (`createInTransaction`, `createConnectionsInTransaction`, `updateInTransaction`) each create their own `WriteContext` today. They get overloads taking the import's `WriteContext` and a `PackageWrite`; the existing signatures delegate with a new context and no `PackageWrite`, so every other caller keeps its behavior. Connections name their endpoints by external ID (`ConnectionInput.sourceExternalId`, `targetExternalId`), which the batch resolves already; descriptions and values of connections are written by the batch already.
- **Parents:** a new category is placed with `EntityHierarchy.checkNewParent` and `placeNew`, as `TrmCategories.create` does (no composition connection, no extra event). The changed parent of an updated category goes through a new overload `EntityHierarchy.setParentInTransaction(..., PackageWrite)`.
- **Origin, reachable from no API path:** `PackageWrite` (package ID, version, name) is a record in `io.oea.app.entity`. With it, the batch sets the origin of the entities it creates and moves the origin of those it updates through a new `EntityStore.markOrigin(ids, origin)`, and the update and the parent change skip `ImportedEntities.checkWrite` / `reject` for an entity whose stored origin has the same package ID, and only for it: an entity of another package or an own entity still answers `IMPORTED_READ_ONLY`. No request model and no controller carries an origin; an ArchUnit rule in `io.oea.architecture` allows constructing `PackageWrite` only in `io.oea.app.continuum.ContinuumPackages` and calling `EntityStore.markOrigin` only from `io.oea.app.entity.EntityBatch`. `continuum/imported-building-blocks` stays true for every API path.
- **Property write access:** the import requires the write access of `PropertyWriteAccess` as every write path; a package property restricted to a role the importing person lacks answers 403 naming it (assumption A2).
- **Table `continuum_package_imports` (V71, the next free version after V70):** one row per import: package ID, version, name (the formats of V67), source (`shipped`, `upload`), SHA-256 of the content, the person, the time, the counts as JSON; the latest row per package gives `importedVersion`. `oea_app` may insert and select.
- **Audit (`docs/audit-event-catalog.md`):** `continuum.package-imported`, target `continuum-package` with the package ID, details package ID, version, source, SHA-256, the counts and the batch ID; the entity events of the write path carry the same batch ID. A rejected import by an authorized person is audited independently of the rolled-back transaction (`AuditWriter.appendIndependently`) as `continuum.package-rejected` (named after `metamodel.package-rejected`), severity `warning`, outcome `failure`, details `reason` (`invalid-package`, `update-not-allowed`, `conflict`), `packageId` when known and the number of errors. Previews are not audited; a 413 is not audited (rejected before the body is read).

### D7 – Screen SCR-035

- **Entry:** SCR-034 shows "Import package" for holders of `metamodel:write`; it opens `/continuum/import`, a page of the continuum with "Back to the library".
- **Step 1 – Choose:** "Shipped packages" (cards with name, version, publisher, counts, the source, the badge "Already imported – version X" and the note "Conflicting building blocks are skipped unless you choose Update") with "Preview", and "Upload file" (`.json`, `.yaml`, `.yml`, the limit named).
- **Step 2 – Preview:** the counts per kind, the publisher, the main TRM categories, the source, the imported and the new version; for a rejected file the error table (line, field, message) and "Choose another file".
- **Step 3 – Conflicts** (only with conflicts): a table with name, kind, existing origin and a choice "Skip" (default) or "Update" per row; "Update" is disabled with the reason for a conflict that is not updatable; "Update all updatable" and "Skip all"; the list of building blocks no longer in the package.
- **Step 4 – Result:** the import log as a table per kind, the skipped items with their reason, and "Open library".
- **States:** loading, the 413 message with the limit, the 403 page, a server-side 422 at the import (shown as in step 2; it can name errors the preview could not see, D3 stage B), and the 409 message "The repository changed during the import. Import again."

### D8 – Shipped package `oea-trm` 1.0.0

- **File:** `packages/content/oea-trm.json` (outside `packages/*.json`, so `StarterPackages` does not read it), read by `ContinuumPackages` from `classpath*:packages/content/*.json` at startup and validated by stage A in a test. The backend `pom.xml` copies `../packages` with the include `*.json` only; the include `content/*.json` is added to the same resource, so the file lands at `packages/content/` in the jar.
- **Name:** "OEA Technical Reference Model", publisher "OEA", source: "Structured after the Technical Reference Model of the TOGAF® Standard by The Open Group. Categories, names and descriptions are OEA's own. TOGAF is a registered trademark of The Open Group."
- **Content:** about 40 TRM categories in up to three levels, following the platform service areas of the TOGAF TRM (for example data management, data interchange, user interface, security, network, operating system, system and network management, transaction processing, software engineering, location and directory, graphics and imaging, international operation), each with an own description and evaluation criteria; about 40 generic ABBs (one to three per second-level category, continuum level `foundation`, architecture governance status `proposed`, so that the coverage analysis does not count them as approved), each classified in its category (`classifiedIn` from the ABB to the category), with refinements among them where a specific ABB refines a general one (no cycle). "Maturity Level" is mandatory for an ABB in `oea-starter-continuum` 1.3.0 and is no continuum part, so every ABB sets it by its property definition ID, to `established` (assumption A3). No SBBs, patterns or reference architectures (owner decision 2026-12-16).
- **IDs:** UUID v5 of the package ID and a stable key, as the metamodel packages.
- **Prerequisite:** the parts the package uses, which `oea-starter-continuum` 1.3.0 sets; without them the preview names the unset parts.
- **License:** own content of the repository (AGPL-3.0 / Enterprise like the rest); no third-party text, so `THIRD-PARTY-LICENSES.md` is unchanged (ADR-043).

## API Changes

- New: `listContinuumPackages`, `previewShippedContinuumPackage`, `importShippedContinuumPackage`, `previewContinuumPackage`; `importContinuumPackage` moved to `POST /continuum/packages/import` and implemented (no `x-oea-status`).
- New schemas: `ContinuumContentPackage`, `ContinuumContentElement`, `ContinuumContentConnection`, `ContinuumPackageSummary`, `ContinuumPackagePreview`, `ContinuumPackageConflict`, `ContinuumPackageImportRequest`, `ContinuumPackageImportLog`, `ContinuumPackageError`; the existing problem type `urn:oea:problem:invalid-package` with the members `errors` and `truncated` on these operations; the codes `PACKAGE_UPDATE_NOT_ALLOWED` and `UNSUPPORTED_FILE_TYPE`; 413 `package-too-large` and 409 `conflict` as in D5.
- Removed: `/admin/continuum/import` and its `strategy`.
- Unchanged: `sourcePackage` on entity details, library and catalogs.

## Risks / Trade-offs

- **Large packages in one transaction:** 5000 elements and 20000 connections through the entity write path take time and lock; the limits keep the transaction bounded (target below 60 s for the maximum on the reference hardware), and the shipped package is small. → measured in a test with the maximum package, not asserted in CI.
- **Stateless preview:** the file is sent twice; with the 10 MB limit this is acceptable and avoids staged uploads that need cleanup.
- **Parts instead of metatype IDs:** a package cannot carry values of properties outside the continuum model except by property definition ID, which ties it to the metamodel package that defines them. → acceptable: packages of OEA use the IDs of `oea-starter-continuum`.
- **Line numbers for YAML and JSON:** the location index costs memory proportional to the document; bounded by the size limit.
- **Preview and import can differ:** the preview checks the package (stage A), the import also the repository (stage B), so an import can be rejected after a clean preview, for example by an own refinement that would close a cycle. → accepted: a dry run of all writes for each preview would cost the time and locks of an import; the import names such errors with line and field as the preview does.
- **New internal overloads on `EntityBatch` and `EntityHierarchy`:** a second way to write past `IMPORTED_READ_ONLY`. → bounded by the package ID check, the ArchUnit rule of D6 and tests that an own entity and an entity of another package stay protected during an import.

## Migration Plan

V71 creates `continuum_package_imports`. Existing imported fixtures are test data only; no production entity carries an origin before this change. Rollback: drop the table; imported entities keep their origin.

## Assumptions

- **A1 – Permission:** `metamodel:write` alone for all five operations, as `importMetamodelPackage` and `importStarterPackage`; the built-in role `metamodel-admin` holds it, `enterprise-architect` does not. Kurt (UC-18) needs the role `metamodel-admin`. Confirmed by the owner on 2026-12-16.
- **A2 – Restricted properties:** the import applies the property write access of every write path; it does not bypass a role restriction on a package property.
- **A3 – Content of the shipped ABBs:** continuum level `foundation`, ABB governance status `proposed` (the coverage analysis does not count them as approved), maturity level `established`.
- **A4 – Review date of imported categories:** the import leaves "Last Reviewed" empty, so imported categories count as stale (never reviewed) in the TRM until the organization reviews them. Confirmed by the owner on 2026-12-16.
- **A5 – Conflicts:** skipped connections and children of non-updatable conflicts (D4); an update replaces only locked package content.

## Open Questions

None. The owner answered A1 and A4 on 2026-12-16.
