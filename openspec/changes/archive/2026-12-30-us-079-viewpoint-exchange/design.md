# Design: US-079 Export and import of a single viewpoint

## Context

US-078 and US-033 carry viewpoints within the file of the whole metamodel. `MetamodelExportViewpoint` was written as the element of the single file as well. Reading (`ContinuumPackageReader`, bean validation of the contract model, lines of the errors), the union on overwriting (`MetamodelFilePlanner.viewpoints`) and the size limit of uploads exist and are reused.

Owner decisions are listed in the proposal. OEA is in operation nowhere: no older files or clients are served.

## Decisions

### D1: File

An own format, as the metamodel export has (it is not the package format US-079 names: a package installs read-only content and has no place for the origin of a single own element):

- `format: oea-viewpoint-export`, `formatVersion: "1.0"`, `exportedAt`, `oeaVersion`, `sourceInstance`
- `packages`: the packages the viewpoint and its types come from (`MetamodelExportPackage`)
- `viewpoint`: `MetamodelExportViewpoint`
- `metatypes`: every type the viewpoint uses with `id`, `name`, `isConnection`, `scope` (`MetamodelScope`: `built-in`, `imported`, `organization`) and, for `imported`, `packageId`; at most 1000 (500 element and 500 connection types), each ID once. It serves matching by name and readable errors; a type ID that is not in the list is matched by ID only and named by its ID. The kind of a type is where the viewpoint uses it; an entry whose `isConnection` contradicts this, or an ID used as element and as connection type, is a reading error (422 `INVALID_VALUE`).

Name of the file: `oea-viewpoint-<name>-<yyyy-mm-dd>.<ext>` with the name in lower-case ASCII (accents removed, every other run of characters a hyphen, cut to at most 60 characters, hyphens at both ends removed after the cut), the ID when nothing is left. YAML is written as by the metamodel export (quoted strings, comment line). REQ-059 names the viewpoint ID; it is a UUID today and unreadable.

### D2: Operations

| Operation | Path | Answer |
|---|---|---|
| `exportViewpoint` | `GET /admin/viewpoints/{id}/export?format=yaml\|json` | 200 file; 400, 403, 404 |
| `previewViewpointFile` | `POST /admin/viewpoints/import/preview`, part `file` | 200 `ViewpointFilePreview` |
| `importViewpointFile` | `POST /admin/viewpoints/import`, parts `file`, `mode`, `name`, `targetId`, `targetVersion` | 201 (created) or 200 (overwritten) `ViewpointConfig` |

The paths follow the existing resource `/admin/viewpoints`, not `/metamodel/viewpoints` of the story. All need `viewpoint:manage`: it is the permission of the viewpoint manager (ADR-032); `metamodel:write` alone exports viewpoints with the metamodel. A principal without a person is refused with 403 on the import, before the file is read, because it is the author of the write (as `MetamodelFileImporter.requirePerson`); export and preview need no person, as the metamodel export and preview. The lock mode does not apply, as for every write of viewpoints. The literal paths `/import` and `/import/preview` take only `POST`, which `/{id}` does not offer, and Spring prefers literal segments anyway.

`mode` is `create` or `overwrite`. `name` (1–255, optional, stripped; blank after stripping is 422 `INVALID_VIEWPOINT`) belongs to `create` and replaces the name of the file; `targetId` and `targetVersion` (integer ≥ 1) belong to `overwrite` and are required there. A part outside its contract, or one that does not fit the mode, is a 422 naming the part (`ContractViolationResponse` shape `METAMODEL_FILE`, as the choice of US-033); it is checked before the file is read and not audited, as the contract violations of US-033. A name of 256 characters is therefore 422 here, not the 400 of `createViewpoint`.

Errors: 413 `package-too-large`; 422 with the problem of the metamodel file import (type `invalid-metamodel-file`, schema `MetamodelFileProblem`; a viewpoint file is a file of the metamodel, so no new problem type), with the further codes `UNKNOWN_TYPE` (one error per missing type, field `/metatypes/<i>` or, for a type not in the list, the pointer of its use), `INVALID_VIEWPOINT` (field `/viewpoint`, the message of the checks) and `READ_ONLY_VIEWPOINT` (overwriting a package viewpoint); 409 `viewpoint-name-taken` with `suggestedName` (new schema `ViewpointNameTakenProblem` and exception), 409 `preview-outdated` (the handler of `MetamodelFileRejectedException`; its detail names the viewpoint, not the metamodel). Order: 401, 413, 403, 422, 409, as US-033 D1: the size filter and the multipart parsing run before the authorization interceptor. Both upload paths get the limit of uploads in `RequestSizeConfiguration` (`/api/v1/admin/viewpoints/import/preview`, `/api/v1/admin/viewpoints/import`).

### D3: Matching

Names are compared stripped and in lower case (`Locale.ROOT`), as the unique index `viewpoints_name_unique` on `lower(name)` of stripped names and the planner of US-033.

- Types: by ID among the metatypes of the instance configuration with the same kind; otherwise by name with the same kind. A target type is matched at most once: one found by name that another type of the file already takes by ID or by name is missing, so that two types never become one. Types of solution extensions do not count.
- Existing viewpoint: the own one with the ID of the file, otherwise the viewpoint holding the name of the file. An ID held by a package viewpoint alone is no conflict, because the import gets a new ID.
- Overwriting is possible if the existing one is own, no other viewpoint holds the name of the file, and the merged result is valid. Otherwise the preview gives the reason.
- Proposed name: `<name> (2)`, `(3)` …, the first free one among all viewpoints, the name cut so that the result has at most 255 characters.

The preview has `importable` (no missing type and a valid viewpoint), the types with `match` (`id`, `name`, `missing`), `existing` (ID, name, version, package, diagrams, changed fields, `overwritable`, reason) and `suggestedName` when the name is taken.

### D4: Storing

One transaction, computed again from the file; nothing of the preview is trusted. The import is a new service in `app/metamodel` with a `TransactionTemplate`, as `MetamodelFileImporter`, not a `@Transactional` method: `viewpoint.imported` is appended inside the write transaction; a rejection (`MetamodelFileRejectedException`, the 409 exceptions, `DuplicateKeyException`) is caught outside it, after the rollback, and only then audited with `appendIndependently`. Never inside the write transaction: the audit chain head is locked until commit, so a `REQUIRES_NEW` append after an append of the same request would wait for itself. The type matching is not part of the version check: types renamed between preview and import can lead to another match by name, which the answer shows.

- Checks: those of the union below with an empty target, so that create and overwrite check alike (name 1–255, at least one element type, 500/500 types, 1000/1000 mappings and sizes, kinds, `ViewpointMappings`, `ViewpointSizes`), as 422 `INVALID_VIEWPOINT`. A taken name is not the 422 of `Viewpoints.checked` but 409 `viewpoint-name-taken`.
- `create`: the ID of the file if the scope there is `organization` and the ID is free, else a new one (an ID of a package viewpoint would block a later installation of that package, BR-12). `ViewpointStore.insert` answers `false` on any conflict: if the name is taken by then, 409 `viewpoint-name-taken`; otherwise the ID was taken meanwhile, 409 `preview-outdated`.
- `overwrite`: row lock, then the existing viewpoint of D3 must be `targetId` in `targetVersion`, else 409 `preview-outdated`. A package viewpoint is 422 `READ_ONLY_VIEWPOINT`, a name held by a third viewpoint 409 `viewpoint-name-taken`, an invalid union 422 `INVALID_VIEWPOINT`. The union is that of US-033 D5 (`MetamodelFilePlanner.Plan.viewpoints` with `viewpointProblem` and the field diff). It moves to a class both use, which takes the file viewpoint with IDs already translated to the instance, the target or none, and the kinds of the instance types, and returns the fields and the changed fields or the problem; the metamodel import keeps its behavior. No difference: 200 without a write and without an event.
- A unique index violated by a concurrent write (`DuplicateKeyException`, caught outside the transaction) is answered as 409 `viewpoint-name-taken`.

A copy of a package viewpoint under its original name in an instance without that package makes a later import of the package conflict by name (409 naming it); the copy is then renamed on the screen. This follows from the owner decision.

### D5: Audit

`viewpoint.exported` (`access`, format, name; in its own transaction before sending, as `metamodel.exported`), `viewpoint.imported` (`change`; `name`, `notation`, `action` `created` or `overwritten`, `fields`, `fileName` cut to 255 characters, `sourceInstance`, and the package of origin), `viewpoint.import-rejected` (`change`, `warning`, `failure`; `reason` `invalid-file`, `unknown-type`, `invalid-viewpoint`, `read-only-viewpoint`, `name-taken`, `preview-outdated`; in its own transaction after the rollback, see D4; a file that cannot be read is audited by the controller after the rejection, as `importMetamodelFile`). A 413, a denial, a contract violation of the parts, an overwrite without a difference and the preview write none. `viewpoint.imported` replaces `viewpoint.created` and `viewpoint.updated` for the import (MODIFIED "Audit of viewpoints"). No code reads `viewpoint.*` events today: the metamodel change log reads `metamodel.%` only, recent changes (US-172) and the history (US-034) read entity versions; so only the audit event catalog and the contract descriptions change.

### D6: Screen

Each row of SCR-031 gets the icon button "Export" with a menu "YAML" and "JSON", in both groups. "Import viewpoint" stands beside "New viewpoint" and opens a dialog: choose a file (button and drop area as on the tab "Import"); preview with name, notation, source, numbers of types, the types matched by name and the missing ones; on a conflict two radio buttons without a preselection. Overwriting an identical viewpoint is not offered; the dialog says that both are the same. Errors are listed with their line. After the import the list is loaded again and a message names the viewpoint.

The viewpoint import answers a metamodel export with a hint to the tab "Import". The reverse is only a changed message: the metamodel import already rejects a viewpoint file with 422 `UNKNOWN_FILE` ("Safe reading of a metamodel file" holds); its message names the viewpoint import for the format `oea-viewpoint-export`.

### D7: Decisions taken in the implementation

- The export reuses `MetamodelExporter.snapshot()` (one consistent view, REPEATABLE_READ) and takes the viewpoint and its types from it; only the writing of the file and the audit event are new.
- The preview schema has four additions the design did not list: `types[].match.byName` (the type was found by name), `types[].packageVersion`, `message` (the first rule a not importable viewpoint breaks) and `existing.message` with `existing.reason` (`read-only`, `name-taken`, `invalid`, `missing-type`), so that the dialog can name the reason in words.
- A required part that is missing (for example `mode`) is a 400 `validation-failed` naming the part (the generated interface and the existing handler of missing parameters), not the 422 of the other contract violations of the parts. A part outside its contract or one that does not fit the mode is a 422 as designed, not audited.
- A union can never reach 1001 mappings or sizes: 500 element and 500 connection types cap both at 1000, and 501 types of a kind are rejected first. The tests therefore cover 1000 mappings and sizes (accepted) and 501 types of either kind (rejected, `INVALID_VIEWPOINT`); the reading of a file with 1001 entries is covered by the reading tests.
- An overwrite locks the target row first and computes the comparison afterwards, so that the version check and the union see the same state. A `DuplicateKeyException` of a parallel write is caught outside the transaction and answered as 409 `viewpoint-name-taken`; the rejection event is written after the rollback, because `appendIndependently` inside a transaction that appended already waits on the audit chain.
- No list of a file may hold an empty item (`null`): 422 `INVALID_VALUE` naming it. The check is in the shared binding, so the metamodel file import, which answered such a file with 500, rejects it as well.
- At most 100 missing types are listed in the 422, with `truncated` for more, as for every other error; the preview lists all.
- The preview, the reading and the import share one `ViewpointFilePlanner`, so they cannot disagree about the matching.
- The viewpoint file read by the metamodel import is answered with `UNKNOWN_FILE` whose message names "Import viewpoint" in the section Viewpoints; the check of the metamodel import and its tests are otherwise unchanged.

## Risks / Trade-offs

- A viewpoint with one missing type is not imported at all (REQ-059, BR-08). The metamodel import brings types and viewpoint together.
- A removal in the source does not reach the target on overwriting; it is made on the screen (owner decision 2026-12-29).
