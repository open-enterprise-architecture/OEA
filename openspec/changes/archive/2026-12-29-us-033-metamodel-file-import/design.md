# Design: US-033 Import of a metamodel file

## Context

US-078 writes `MetamodelExport` files with the origin of every element. `PackageImporter` imports a `MetamodelPackage` in one transaction: it is all or nothing, never touches the content of others and replaces its own package content. The continuum import (US-112) has the pattern for uploads: a multipart file, a stateless preview, the file sent again with the choice, and a rejection audited after the rollback.

Owner decisions of 2026-12-29:

1. Own content of the file becomes editable content of the target; content of packages stays read-only.
2. A package that the target does not have is installed from the file.
3. A package that the target has in another version is brought to the version of the file, also an older one; the option named that this can remove properties with their values.
4. Overwriting an own element keeps what only the target has. Deleting is possible only on the screen.

OEA is in operation nowhere: no older files, clients or data are served, and a schema change goes into `V1__schema.sql` (AGENTS.md, ADR-015).

## Goals / Non-Goals

- Goal: export → import into an empty instance → export gives the same file, apart from the head.
- Goal: a person sees before the import what changes and what is lost.
- Non-goal: deleting, merging field by field, extensions of solutions, single viewpoints (US-079).

## Decisions

### D1: Files

One multipart part `file`, `.json`, `.yaml` or `.yml`; the format is chosen by the extension as for content packages. The kind of the file is chosen by its content: `format: oea-metamodel-export` with `formatVersion: "1.0"` is an export; a document with `packageId` is a `MetamodelPackage`, for which every rule of `importMetamodelPackage` holds (shape assignments and `strategy: replace` are 422); anything else is rejected with 422. Another `formatVersion` is rejected and named.

Reading is that of `ContinuumPackageReader` (REQ-184): no anchors, aliases, tags or merge keys, one document, no duplicate keys, nesting of at most 20 (`MAX_DEPTH`), the size limit `oea.metamodel.import.max-size` (default 10 MB). The reader and its error record move without a change of behavior to `io.oea.app.shared`, which both features may use: `app/continuum` depends on `app/metamodel` already, so a use of `app/continuum` from `app/metamodel` would be a cycle (`CycleRules`); `app/shared` has no dependency on a feature. Errors carry line, pointer, code and message, at most 100, with `truncated` for more. A syntax error names line and column.

Size: the two paths are added to `RequestSizeConfiguration` with the upload limit of the continuum paths (the import limit plus `UPLOAD_ENVELOPE_BYTES`, 1 MB, for the envelope and the other parts); the multipart resolver limits every part to the import limit. A declared length above the limit is answered 413 `package-too-large` by the filter, a larger file part by `MaxUploadSizeExceededException`, both before parsing. The filter and the multipart parsing run before the authorization interceptor, so an oversized request is 413 even without `metamodel:write` (D8).

Schema limits are those of the contract (`MetamodelExport` as `contentSchema`: lengths, enumerations, 20 layers, 50 collections, 100 chapters per collection, 500 types and 1000 mappings and sizes per viewpoint). Lists without a limit in the contract take that of the package format (`PackageValidator.MAXIMUM_ELEMENTS`, 10,000): categories, property definitions, metatypes, mappings per metatype, viewpoints and additions. A file has at most 10,000 entries (D2), so that every file that can be previewed can be imported as a whole within the choice of D8.

### D2: Entries

The preview consists of entries; each can be chosen as a whole:

| Kind | Entry |
|---|---|
| `package` | one per package of `packages` whose content the file carries (only with `content=all`) |
| `architectureLayer`, `propertyCategory`, `propertyDefinition` (with its enumeration values), `metatype` (with its mappings and constraints), `viewpoint` | one per element with `scope=organization`, with its organization labels |
| `documentCollection` (with chapters and translations) | one per collection; collections have no scope and are always own content |
| `packageAddition` | one per package or built-in type with organization mappings |
| `packageLabels` | the organization labels of package and built-in elements, one entry |
| `organizationModel`, `lineageModel`, `continuumModel` | one each if a part is set |

The key of an entry is its kind and the ID in the file (`metatype:<uuid>`, `package:<packageId>`, the kind alone for the single ones); it has at most 80 characters. Built-in elements are no entries: every instance has them, and a reference to a built-in ID the target lacks is `missing-reference`. A package file has exactly one entry. With `content=organization` the file carries no package content: `packages` only names what the own content refers to (D3, `missing-reference`).

### D3: Comparison

The preview reads in one read-only transaction (`REPEATABLE READ`, as the export) and takes no lock.

An element of the file is matched with the target by its ID, otherwise by its name as its uniqueness rule compares it: metatypes by `lower(name)` in the instance configuration (a name of an extension is reason `extension`), property definitions and categories by `lower(name)`, retired property definitions included, layers by `lower(btrim(name))`, viewpoints and collections by `lower(name)`, chapters by `chapterId`. Matched by name, the target keeps its ID and every reference of the file is translated to it. New elements keep the ID of the file, so that a second import finds them again.

- Enumeration values are matched by their text within the property, because entity values store the text (`entity_property_values.value_enum`). A value whose ID matches a target value with another text is not a rename: the target value stays, the file's value is added. A file value whose ID is taken gets a new ID, and every reference to it (continuum model, labels) is translated.
- Mappings are matched by metatype, property and `validFrom` (the unique key). A new mapping whose ID is taken gets a new ID; nothing refers to mapping IDs. New chapters get new template IDs, as on the screen.
- A new property definition gets its storage column from `StorageNames.forNewProperty`, as on the screen; a matched one keeps its column.

| Status | Condition |
|---|---|
| `new` | no match |
| `unchanged` | a match with `scope=organization` (a collection: any match), and importing it would change nothing |
| `changed` | a match with `scope=organization` that the import would change; `changedFields` names what |
| `blocked` | not importable, with a reason |

Reasons: `built-in`, `other-package` (the ID or name belongs to package content that the file does not own in the same way), `name-taken` (ID and name match two different elements, and the file does not rename the holder of the name), `retired` (the ID or name belongs to a retired property definition), `extension` (the ID or name belongs to a metatype of a solution extension), `missing-reference` (a reference leads neither to the target nor to an importable entry; the message names it and, for an export of the own content only, the packages of the file with their versions), `would-delete` (D5), `other-kind` (connection or element differs), `data-type-in-use`, `composition-taken`, `permission` (D5, viewpoints), `invalid` (a rule of the editing services is violated by the merged result). An entry that needs a blocked one is blocked with `missing-reference`.

A name held in the target by another element that the file renames is no conflict: both entries require each other (D4), and the import releases the names before it writes them (D7).

Packages: `new` when never imported, `unchanged` when the target has the same version, `changed` when it has another one; `installedVersion` and `version` are named. A package whose definition (D6) fails `PackageValidator`, conflicts with content of others or fails a check of `PackageImporter` (base types, connections, composition, layer limit, viewpoint types) is `blocked` with those conflicts and errors; the checks run read-only for every package entry, new or changed.

### D4: Choice

`requires` lists the keys of the entries an entry directly needs: an entry E needs an entry F when E refers to an element that the target does not have, or has in a form E cannot use, and that only F brings or changes. Examples: a new own type needs its new property definitions, its new base type and the package that brings a referred element (type, property, layer) the target lacks; a package needs another package whose type its viewpoints show; two elements that swap names need each other. References in both directions put both into each other's `requires`, so cycles are allowed. `requires` is computed per entry from the file and the target and does not depend on the choice.

Preselected (`selected`) are `new` entries and packages with the status `new` or `changed` (decision 3). `changed` own entries are not preselected: overwriting is a decision per entry (US-033 AC4). `unchanged` and `blocked` entries cannot be chosen.

The import takes the list of the chosen keys. The server computes the plan again and checks that the choice is closed under `requires`. A key that is unknown, unchanged or blocked, or a choice that lacks a required entry, is a 422 naming the keys, and nothing is stored. Checks over the whole result (D7) can still reject a choice whose entries are each importable.

### D5: What overwriting does

The fields of the file win; what only the target has stays (decision 4). A field the file leaves out keeps the value of the target: the export leaves out absent optional fields, and the file does not carry everything (a default value that refers to an entity, the visibility of properties), so a missing field is never read as a removal. Every check of the editing service runs on the merged result.

- metatype: name, abbreviation, layer, base type, order, composition mark and mentionable flag as in the file. Allowed sources and targets are united per direction; an empty direction allows any metatype, so it stays empty when either side is empty, and a constraint is never taken away. Mappings are matched by property and `validFrom` and get necessity, order and default value of the file; additional ones stay.
- property definition: name, data type, category, limits and pattern as in the file; enumeration values as in D3, with the order of the file; additional ones stay with their order. Reference properties are not supported for own content (`PropertyDefinitions`), so an own reference property is `invalid`.
- viewpoint: name, description, notation, routing and "ask for a new parent" as in the file; element and connection types are united, mappings and sizes are added or replaced per type, additional ones stay. The merged viewpoint is checked like an edit: types of the instance, `ViewpointMappings` for the notation (also for the target's own types under a new notation), `ViewpointSizes`, and at most 500 element types, 500 connection types, 1000 mappings and 1000 sizes. Viewpoints need `viewpoint:manage` on the screen (ADR-032), which the role `metamodel-admin` does not hold; an own viewpoint entry is therefore `blocked` with `permission` for a person without it. Package viewpoints are installed with `metamodel:write`, as by the package import.
- document collection: name, description, base locale texts, translations and archive mark as in the file; the import writes an archived collection directly and is not bound by "unarchive first" of the screen. Chapters are matched by `chapterId` and get title, prompt and position of the file; additional ones stay behind those of the file in their order, and positions are numbered densely (the position constraint is deferred). Assigned types are united, at most 200.
- layers: name and position; categories: name, description and position. Labels: set, never removed. Models: the parts set in the file, checked like an edit of the model; the others stay.

An own entry never deletes data:

- a new base type under which the type would lose an inherited property (`MetamodelEffects.lost` not empty), whether entities have values or not, is `would-delete`; the change is made on the screen, which asks for the decisions of the solutions (US-154);
- a data type change while values exist is `data-type-in-use`; a change away from `enum` would delete the enumeration values and is `would-delete`.

A changed necessity takes effect as after an edit: entities that miss a mandatory property are marked, marks of a property that is no longer mandatory are cleared.

### D6: Packages

The importer builds a `PackageDefinition` from the elements of a package in the file: its layers, categories, property definitions with values, metatypes with mappings, constraints and base types, viewpoints, and as labels the keys of `i18nBundles` whose element belongs to the package (metatype, category, property, layer, or an enumeration value of its property). The publisher comes from `MetamodelExportPackage.publisher`, `strategy` is `merge`, the model parts are empty: model assignments are entries of their own (D2), so `fillUnset` fills nothing.

Nothing that `PackageImporter` stores is missing from the file: mappings of a package carry no default value (a package mapping with one is `invalid`), `mentionableBeforeGoLive` is set by the first import only, as for a package. The definition can hold more than the package version it names: metatypes and property definitions that an earlier version had stay in the source instance with the package as origin and are in the file. They are installed as well and stay in the target as in the source, which keeps the round trip; a later import of the real package keeps them in the same way.

`PackageImporter` is split without a change of behavior of `importPackage`:

- `check(definition)`: `PackageValidator`, conflicts, base types, connections, composition, layer limit and viewpoint types, read-only and without audit; it serves the preview and the file import.
- `install(principal, definition, batchId)`: the writes, the effects and the audit events `metamodel.package-imported` and `metamodel.metatype-imported` with the given batch ID, without `metamodel.package-rejected`.
- `importPackage` keeps its contract: check, rejection audit, `install` with a new batch ID.

All rules of a re-import hold: package mappings, layers and viewpoints that the file does not have are removed, with the values of the properties and the diagrams of the viewpoints; organization additions stay or go by the re-import setting (ADR-049); metatypes and property definitions stay.

The preview names per `changed` package, as decision 3 asks: the entities that lose values, the deleted viewpoints and diagrams, the removed organization mappings and the metatypes that lose their layer. A new package deletes nothing. The import asks for a confirmation when one of them is not zero (D10).

The numbers are computed, not taken from a dry run of the import. A dry run in a rolled-back transaction would hold the row of `audit.chain_head` (locked `FOR UPDATE` by the audit trigger) from the first `AuditWriter.append` until the rollback, and with it every audited write of the instance; it would lock and version every entity that loses a value (`PropertyValueStore.removeValues`) and the diagrams of deleted viewpoints; an SQL error would abort the transaction for the following packages; and a `metamodel.package-rejected` of a later package, written with `appendIndependently` in a new transaction, would wait for the chain row the suspended transaction of the same thread holds, without deadlock detection. Live events, the person link trigger and the permission cache are no reason: they act after the commit or before it and do nothing on a rollback.

The computation uses the functions of the import, so that preview and import agree on the same state:

- the effective mappings after the package step come from the function of `MetamodelEffects.snapshot`, made a pure method over mapping rows and base types, applied to the target's rows with the package rows of the package replaced by those of the file and the organization rows removed where the re-import setting is `remove`;
- the entities that lose a value are counted per lost pair of metatype and property with a read query on the predicate of `PropertyValueStore.removeValues`;
- deleted viewpoints are the package viewpoints the file lacks, their diagrams those that are not deleted (`Diagrams.countsPerViewpoint`); removed organization mappings and metatypes that lose a layer are counted with the queries `PackageImporter` uses.

The import returns the numbers that actually took effect; they can be higher than the preview when entities changed in between, which the fingerprint does not cover (D7).

### D7: Import

One transaction under the lock of the instance configuration. The plan is computed again after the lock and compared with the fingerprint. Then, in this order:

1. `PackageImporter.check` for every chosen package, before the first write;
2. `PackageImporter.install` for every chosen package, with the batch ID of the file;
3. the snapshot of `MetamodelEffects` for the own content, taken after the last package, so that the effects of a package are applied once, by its install;
4. the names of all changed own elements that the file renames are released (set to their ID, as `releaseNames` does for package layers), so that a swap does not meet itself in the unique indexes, which are not deferred;
5. layers, categories, property definitions with values, metatypes (rows, then base types, constraints and mappings), additions, viewpoints, collections, models, labels;
6. the checks over all: one mapping per base type chain, no cycle, no property taken from a type (`MetamodelEffects.lost`), at most 20 layers and 50 collections (archived ones included), one composition, the limits of D5; then `MetamodelEffects.apply` once for the own content, and the layers are numbered densely, where a layer the import wrote takes its position from the file and every other keeps its own.

A violated check rolls everything back and is a 422 naming the entry. No step writes an independent audit event while the transaction runs: the rejection is audited after the rollback (D9).

The preview returns `fingerprint`, a SHA-256 in lower-case hex over the file and, per entry, its key, status, changed fields and required keys, the ID of its match and the version of the matched element (metatypes, property definitions, categories, viewpoints, collections, layers, models), what the instance holds of the element now (its fields as the export writes them, and the labels the file would write) and, for a package, the installed version. The import computes it again under the lock; another value is a 409 (`preview-outdated`), nothing is stored and the screen offers a new preview. So an edit of a matched element by another person after the preview is never overwritten unseen. The numbers of D6 are not part of it, because they change with every edit of an entity.

The own content is written with the checks of the editing services (names, lengths, references, notation and sizes), not with the services themselves, which draw new IDs, refuse the lock mode `import-only`, need the version of each element and audit each element. Checks used by both are moved to shared methods, not copied. Versions of changed elements grow as after an edit (`MetamodelVersions`, viewpoint and collection versions), so an open form of another person notices the change (BR-31). A mapping in effect gets its `applied_at` as when it is created on the screen.

The lock mode does not block the import: it is the way to change a locked metamodel (REQ-035). The author is the importing person. `metamodel:write` is held by persons only (the role `system-admin` does not have it, ADR-032); a principal without a person is refused with 403 before reading, as `Viewpoints` and `OrganizationModels` do.

### D8: Contract

- `previewMetamodelFile`: `POST /metamodel/import/file/preview`, multipart `file`; 200 `MetamodelFilePreview` (`kind` `export` or `package`, `sourceInstance`, `exportedAt`, `oeaVersion`, `content`, `fingerprint`, `counts` by status, `entries` with `key`, `kind`, `id`, `name`, `status`, `reason`, `message`, `changedFields`, `requires`, `selected`, and for packages `version`, `installedVersion` and `losses`).
- `importMetamodelFile`: `POST /metamodel/import/file`, multipart `file`, `entries` (a JSON array of keys, `encoding` `application/json`, 1 to 10,000 items, each at most 80 characters with the pattern of a key), `fingerprint` (`^[0-9a-f]{64}$`, `maxLength` 64); 200 `MetamodelFileImportResult` (`batchId`, numbers of created and updated entries by kind, `entitiesWithRemovedValues`, `entitiesMarked`, `viewpointsDeleted`, `diagramsDeleted`).
- Both: tag `Metamodel Packages`, `x-oea-authorization` with `metamodel:write`; 401, 403, 413, 422, 429 as `application/problem+json`; the import also 409. The order of the answers is 401, 413, 403, 422, 409: the size filter and the multipart parsing run before the authorization interceptor (D1).
- Problem types: 413 `package-too-large` (the limit is the import limit of packages), 422 `invalid-metamodel-file` with `errors` (`line`, `field`, `code`, `message`) and `truncated`, the codes naming reading, schema, choice (`INVALID_CHOICE` with the keys) and checks (`INVALID_ENTRY` with the key); 409 `preview-outdated`.
- `MetamodelExportPackage.publisher` (required, at most 200 characters).

`contentSchema` of `file` is one of `MetamodelExport` and `MetamodelPackage`. The generated Spring interface takes `MultipartFile file, List<String> entries, String fingerprint`, as for `update` of the continuum import; a violated limit of a part is answered as a 422 of the same shape (`ContractViolationResponse`). Every string of the request body carries `maxLength` (`check_openapi_conventions.py`). The JSON operation `importMetamodelPackage` stays for clients with a package.

### D9: Audit

- `metamodel.file-imported` (`change`, `info`, `success`), target `metamodel` `instance`, with `batchId`, `kind`, `sourceInstance` (also as `name`, so that the change history names it), `content`, the numbers by kind and action, `entitiesWithRemovedValues`, `entitiesMarked`, `viewpointsDeleted` and `diagramsDeleted`.
- Per created or changed own metatype `metamodel.metatype-imported` with the same batch ID and `action`, without `packageId` (US-033 AC1). Other own elements have no event of their own, as at a package import ("a layer written by an import has no event of its own"); the numbers are in `metamodel.file-imported`.
- Per package `metamodel.package-imported` and its `metamodel.metatype-imported` events, written by `install` with the batch ID of the file; filled or changed models as today.
- A rejected import (422 after reading, 409) writes `metamodel.file-rejected` (`change`, `warning`, `failure`) with `reason` (`invalid-file`, `invalid-choice`, `invalid-entry`, `preview-outdated`) and the number of errors, in its own transaction after the rollback, as `continuum.package-rejected`. A 413, a denial (`authz.denied`) and the preview write no event.

Change history (US-034): the kind `package` gets the pattern `metamodel.file-%` next to `metamodel.package-%` and `metamodel.metatype-imported`, and its label becomes "Imports"; `ChangesSection` gets labels for both events. Filtering by the batch shows the file, its packages and its types. The own types imported from a file are listed as imported.

### D10: Screen

SCR-030 gets the administration tab "Import" (`/metamodel/import`) between "Export" and "Starter packages", for holders of `metamodel:write`, also for a locked metamodel:

1. Choose a file (button and drop area) – the preview is loaded at once. Errors are listed with line and message.
2. The preview: source, date and version; the entries grouped by kind with a checkbox, name, status as text and icon (not by color alone: new green, changed amber, unchanged gray, not importable red) and the reason or the changed fields; a filter by status; "all" and "none" per group. Choosing an entry chooses what it requires, transitively; removing one removes what requires it, and a status line says which. Package entries name both versions and what is deleted.
3. "Import N entries"; disabled with none chosen. With data to be deleted a dialog names the numbers and asks again.
4. The result with the numbers; the metamodel in the client is loaded again. After `preview-outdated` a message and the new preview; the choice is kept where it is still possible.

### D11: Layers, schema and data model

`MetamodelFileImporter` in `app/metamodel` (plan and execution on records), the reading of the file in `app/shared` (D1), the mapping of the contract in `api/metamodel`, SQL in `core/metamodel`. No dependency between feature packages is added (`CycleRules`, `LayerRules`).

Schema: `metamodel_package_imports.batch_id` is `UNIQUE`, but the packages of one file share its batch ID (US-033 AC1). In `V1__schema.sql` the constraint becomes `UNIQUE (batch_id, package_id)`; no migration is added (nothing is in operation). `docs/data-model.puml` and `business-objects/metamodel-configuration.md` follow, with the note that `scope=organization` content can come from a file.

### D12: Decisions taken in the implementation

Decisions of the implementation that deviate from the text above or fill a gap; each is checked by a test.

1. **No `uniqueItems` on `entries`.** The generator turns it into a `Set`, which the generated interface cannot take as a `List<String>`. A key chosen twice is a 422 `INVALID_CHOICE` of the server (`MetamodelFileImportTests`); the contract says so in the description of the field.
2. **The reader keeps its class names in `app/shared`.** `ContinuumPackageReader` and `ContinuumPackageRejectedException` moved there unchanged; only their imports changed, so the continuum tests stay as they are. A rename to a neutral name is a later clean-up.
3. **Contract violations of `entries` and `fingerprint` are not audited.** They come from a client that does not follow the contract, not from a file, and answer 422 `invalid-metamodel-file` before the import runs. `metamodel.file-rejected` is written for a file that cannot be read (`invalid-file`), a choice that misses a need (`invalid-choice`), an entry that fails a check of the import (`invalid-entry`) and an outdated preview (`preview-outdated`). The preview audits nothing.
4. **The limits of 20 layers and 50 collections hold in the preview and at the end of the import.** The preview blocks the entries beyond the limit one by one (the first ones that fit stay importable), and the import checks the numbers again after all writes, so that two concurrent changes cannot exceed them.
5. **The same 422 `invalid-metamodel-file` also answers `previewMetamodelFile` for a request that violates the contract**, because the contract-violation check of the handlers requires the documented status for every operation with a body.
6. **A syntax error gives the column in its message**, as the continuum import does; the error object of the contract has `line` only.
7. **`PackageImporter.check` has no `@Transactional`.** It runs in the transaction of its caller; a rejection thrown through a transactional proxy would mark that transaction rollback-only even where the preview catches it and goes on with the next package. `install` and `importPackage` keep their propagation.
8. **A mapping with a default value in a package of the file is `invalid`.** A package cannot carry default values (`PackageValidator`); the preview shows it as an entry that cannot be imported instead of failing at the import.
9. **The state of a model part follows the validation of the screen.** A part that would break a rule of the models (for example a `belongsTo` that does not allow the new unit type as target) is rejected with 422 by the import as the screen does; the preview cannot foresee it for every combination. The rejection is an `INVALID_ENTRY` naming the model and is audited like every other.
10. **The preview compares with the whole file, the import checks the chosen part.** The preview assumes that every entry is chosen. A type whose new base type gets a property (or its own base) in the same file requires that base type. What remains possible with a part of the entries is found by the checks of step 6 and rejected, so that a choice never deletes values (owner decision of 2026-12-29).
11. **The preview counts the types that only the instance has.** Their mappings, and the additions to package types, take part in the check that a property occurs once in a base type chain.
12. **An element occurs once in a file.** An ID that occurs twice is a 422 `DUPLICATE_ID`; a name that two elements of one kind share makes both `name-taken`, and two marked compositions are `composition-taken`.
13. **A name taken by a write without the lock of the metamodel** (a viewpoint) between the check and the import violates a unique index; the import answers 409 `preview-outdated` and rolls back.
14. **A missing reference names the packages of the file that the instance lacks.** A file with own content only does not say to which package an ID belongs, so the message lists the packages the file refers to that the instance does not have in that version.

## Risks / Trade-offs

- The import holds the lock of the metamodel and, from the first audit event on, the audit chain for its duration; a file with large packages blocks other audited writes for that time. It is bounded by the 10 MB of the file and the 10,000 entries.
- Two instances that created the same type independently have different IDs; matching by name joins them, and the preview shows the changed fields before anything is overwritten.
- An own type that cannot take its new base type without a loss is blocked, although the rest of the entry could be imported. The reason says how to proceed.
- A field the file leaves out keeps the target's value; a removal in the source (an abbreviation, a category) does not reach the target. This follows decision 4.
- The numbers of a package loss are computed beside the import; a test asserts that they equal the numbers of the import for every kind of loss.
- The plan is computed twice (preview and import). It is bounded by the 10 MB of the file.
