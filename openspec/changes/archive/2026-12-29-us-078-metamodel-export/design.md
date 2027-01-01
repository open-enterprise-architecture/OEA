# Design: US-078 Export of the metamodel configuration

## Context

The package format ([ADR-026](../../../../adrs/ADR-026-external-system-integration.md) §9, `MetamodelPackage`) carries the content of one publisher under one `packageId`. The import marks all of it as `imported` and read-only ([ADR-002](../../../../adrs/ADR-002-continuum-repository.md)). An instance holds built-in types, the content of several packages, own content (`scope=organization`) and organization entries on package types ([ADR-049](../../../../adrs/ADR-049-organization-extensions-of-packages.md)). [ADR-032](../../../../adrs/ADR-032-authorization-model.md) gives the package export to `metamodel:write`.

Owner decisions of 2026-12-29:

1. The person chooses the content at the export: the whole metamodel (default) or the own content only.
2. In the target instance the own content of the source is editable like content created there; content of packages stays read-only. This binds the import (US-033); the export only has to carry the origin.
3. The export carries the document collections and the additions to packages; not the visibility of properties.

## Goals / Non-Goals

- Goal: a file from which US-033 can restore the content of the export without guessing.
- Goal: two exports of an unchanged metamodel differ only in the time of the export, so that the file can be compared in Git.
- Non-goal: import, single viewpoints, ZIP, extensions of solutions.

## Decisions

### D1: Own format instead of a package

The file is a `MetamodelExport` with `format: oea-metamodel-export` and `formatVersion: "1.0"`, without `packageId`. A package under the name of the instance would turn everything into the content of one publisher: an import into an instance with the starter package would conflict on every type, and the own types would become read-only, against decision 2. This replaces "the format is the one of the metamodel packages" in the S26 line of the sprint plan.

The elements carry the fields of the package format that an import can use. Derived and read-only fields (`label`, `sqlColumnName`, `version`, `state`, `inheritedFrom`, `effectiveReimportPolicy`, `architectureLayerName`, `configId`) are left out. The package schemas (`MetatypeDetail`, `PropertyDefinitionDetail`, `MetatypePropertyMapping`) require some of them and nest whole definitions, so the export has its own element schemas (D7).

A JSON export file sent to `POST /metamodel/import` is refused with 422 (`packageId` missing, bean validation of `MetamodelPackage`); a YAML file with 415, as that operation takes JSON only.

### D2: Structure

| Field | Content |
|---|---|
| `format`, `formatVersion`, `exportedAt` (UTC), `oeaVersion`, `sourceInstance` (instance slug), `content` | head |
| `packages` | `packageId` and `version` of each package whose content the file carries or refers to, by ID |
| `architectureLayers`, `propertyCategories`, `propertyDefinitions` (with enum values), `metatypes` (with base type, layer, `isConnection`, `isComposition`, `mentionableBeforeGoLive`, connection constraints and mappings), `viewpoints` (with notation, element and connection types, mappings, sizes, `askNewParent`, `defaultRouting`) | each element with its ID, `scope` and, for `imported`, `packageId` |
| `packageAdditions` | per package or built-in metatype with organization mappings: `metatypeId` and these mappings |
| `organizationModel`, `lineageModel`, `continuumModel` | the assigned parts, as in the package format |
| `documentCollections` | name, description, base locale, archive mark, assigned metatypes, chapter templates (`chapterId`, title, prompt, position) and the translations of name, description, titles and prompts per locale |
| `i18nBundles` | package labels by locale and label key (only with `content=all`) |
| `organizationI18nBundles` | organization labels by locale and label key, also those of package and built-in elements |

- Viewpoints have no scope column: a system-defined viewpoint is `imported` with its package, a user-defined one `organization`. There are no built-in viewpoints.
- The label keys are those of `I18nBundle` (ADR-025: metatypes, categories, property definitions, enum values, layers). Document collections have no label keys, so their translations stay in the collection.
- The mappings of a metatype in `metatypes` have the scope of the metatype. Organization mappings on a package or built-in type are found only in `packageAdditions`, in both contents, so that a reader handles one case.
- A mapping carries `id`, `propertyDefinitionId`, `necessity`, `validFrom`, `sortOrder` and the default value. Past and future entries are included; they are part of the configuration (ADR-022). A default value is read only by the export so far; no endpoint writes one that refers to an entity (`default_value_ref`), so that column is not exported.
- References are by ID, and the IDs are those of the source. An ID that is not in the file belongs to one of `packages` or is built-in. US-033 decides what an ID or a name already in use in the target means.
- Only the instance configuration is read: metatypes of solution extensions and everything that refers only to them are left out.

Not exported, as settings of the instance or of security administration (named so that nobody expects them in the file): the lock mode and the rules lock mode, the global and per-metatype re-import setting, "Show parallel changes" per metatype, the global "Ask for a new parent", the visibility of properties, the person metatype and the account mapping, the history visibility, the diagram rendering and spell checking settings. For package and built-in types, `mentionableBeforeGoLive` is carried only with `content=all`, in the element.

### D3: Content `organization`

The file carries the elements with `scope=organization`, `packageAdditions`, the assignments of the three models, the document collections and `organizationI18nBundles`. `packages` lists every package that any reference in the file leads to, directly or by a label or an addition, with the version of its last import. A person thus sees which packages the target instance needs. Built-in elements are not listed: every instance has them.

### D4: Reading and order

One read-only transaction with the isolation `REPEATABLE READ` reads everything (as `DiagramViews` does), so that a change made meanwhile is in the file completely or not at all. Retired property definitions are not part of the metamodel and left out, as in every list; they have no mappings, but a part of the continuum model can still name one: such a part is written as unset, so that every reference resolves.

Lists of named elements are ordered by lower-case name, then ID; mappings by property ID and `validFrom`; chapters by position; IDs and label keys alphabetically. The keys of an object have the order of the schema. REQ-058 asked for alphabetical keys; the reason was a deterministic file, which a fixed order gives as well and with the name before the details.

### D5: Files

- Name `oea-metamodel-<instance slug>-<yyyy-mm-dd>.yaml` or `.json`, date in UTC; `Content-Disposition: attachment`, `Cache-Control: no-store`.
- YAML starts with a comment line: `# OEA metamodel export | instance: … | exported: … | oea-version: …`. The slug matches `^[a-z0-9][a-z0-9-]{1,61}[a-z0-9]$` (`system_settings`), so it cannot end the comment.
- `oeaVersion` is the version of the backend build: the `build-info` goal of the `spring-boot-maven-plugin` (no new dependency) provides `BuildProperties`. The backend knows no version today.
- The API layer maps the result to the generated model `MetamodelExport` and writes it with the Jackson JSON mapper and the Jackson YAML module (`jackson-dataformat-yaml`, already a runtime dependency for reading the contract). YAML strings are quoted, so that `no`, `1.0` or `2026-01-01` stay texts. Map entries are sorted by key, absent optional fields are left out.
- The format is chosen by `format`, not by `Accept`. An unknown `format` or `content` is a 400. Errors are `application/problem+json`, whatever the `Accept` header.

The size is not limited: the metamodel is configuration, bounded by what administrators enter. The largest part is the document collections: at most 50 collections of 100 chapters with prompts of 2000 characters, in up to four locales, some tens of MB. The file is built in memory once per request, which the general rate limit and the few holders of `metamodel:write` keep acceptable. The import has its own limit (REQ-184, default 10 MB); see Risks.

### D6: Permission and audit

`metamodel:write`, as REQ-058 and ADR-032 ask and as for the import. The lock mode of the metamodel does not block the export: nothing is changed. The general rate limit applies (600 per principal and minute); unlike the conformance analysis no own limit, because only metamodel administrators can call it.

The file contains no names of persons, no creators, no editors and no visibility rules. Default values of mappings are configuration written with `metamodel:write`, so the exporting person may see them.

`metamodel.exported` (category `ACCESS`, as `continuum.analysis-exported`) with `format`, `content` and the number of metatypes, property definitions, viewpoints and document collections is written with `AuditWriter.appendIndependently` in its own transaction, as the read-only transaction cannot write, before the file is sent; if it cannot be written, no file is sent. A refused export is audited as every denial.

### D7: Contract

Delta to `api/openapi.yaml`, operation `exportMetamodelPackage`:

- `x-oea-status: planned` and the 501 response are removed; summary and description describe the export.
- Parameters `format` (`yaml`, `json`, default `yaml`) and `content` (`all`, `organization`, default `all`) replace `configId` and `includeI18n`.
- 200 has the headers `Content-Disposition` and `Cache-Control` and two media types, as `exportContinuumAnalysis` and the `contentSchema` of the continuum content packages:

  ```yaml
  application/yaml:
    schema: { type: string, format: binary, contentMediaType: application/yaml, contentSchema: { $ref: '#/components/schemas/MetamodelExport' } }
  application/json:
    schema: { type: string, format: binary, contentMediaType: application/json, contentSchema: { $ref: '#/components/schemas/MetamodelExport' } }
  ```

  The generated Spring method returns `ResponseEntity<Resource>`, so the controller writes the bytes with the comment line; the `$ref` counts as a use for Redocly; the generator still creates the model `MetamodelExport`, and the frontend gets the type in `components` but downloads a blob. A `$ref` directly as the response schema would make the generated method return the model and leave the comment line and the YAML writing to message converters.
- Responses 400, 401, 403, 429 as `application/problem+json`.
- New schemas `MetamodelExport` and its parts, among them `MetamodelExportViewpoint`, which US-079 reuses for the file of a single viewpoint. Strings carry the `maxLength` of their columns, so that US-033 can use the schema as `contentSchema` of its upload without changing it.

### D8: Screen

SCR-030 gets the administration tab "Export" (`/metamodel/export`) directly before "Starter packages", shown only to holders of `metamodel:write`, also for a locked metamodel: a radio group for the content with one line of explanation each, a radio group for the format and the button "Export metamodel". The preselection is everything and YAML. Success names the file; 429 and other failures show a message and download nothing. The download uses a shared helper in `shared/` with `filenameOf` from `features/continuum/api/continuum.ts` and the temporary link of `ExportMenu.vue`; both use it.

### D9: Layers and data model

The stores in `core/metamodel` get the read methods for what they do not return yet (the origin of categories, enum values and layers, labels by scope, default values of mappings, the last version of each package); SQL stays in `core` (ArchUnit `DataAccessRules`). `MetamodelExporter` in `app/metamodel` returns records; the mapping to the generated model and the writing of the files are in `api/metamodel`. No new dependency between feature packages, so `CycleRules` hold. No change of the schema, the data model or the business objects.

### D10: Status of the stories

US-078 stays `in-progress` until US-033 imports the file: its acceptance criterion "can be re-imported" and REQ-058 AC3 are verified then. This change verifies the rest.

## Risks / Trade-offs

- The format is only proven by an import. Until US-033 a test reads the YAML and the JSON back into `MetamodelExport`, compares both and checks that every reference is resolved in the file, in `packages` or as built-in.
- A file above the import limit of REQ-184 (default 10 MB) cannot be imported in one go; only instances with very large document collections reach it. US-033 names the limit in its error.
- Two formats of files exist (package and export). They share the meaning of the element fields; the head tells them apart.
- Per-metatype settings such as "Show parallel changes" and the re-import setting are not moved to the target; the target keeps its defaults.
