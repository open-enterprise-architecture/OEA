# Proposal

## Why

S21 change 2 ([sprint plan](../../../../docs/sprint-plan.md)), UC-18. The Enterprise Continuum, the TRM and the coverage analysis exist (S20, S21 change 1), but every building block and every TRM category has to be created by hand. The origin marking with its write protection (`continuum/imported-building-blocks`) is built and tested with fixtures, yet no operation sets it. The planned operation `importContinuumPackage` (`/admin/continuum/import`, SCR-035 as a legacy mockup) models a metamodel-style upload with a strategy `replace` that the owner never asked for.

The owner decided on 2026-12-14 that OEA ships its own TRM taxonomy, structured after the TOGAF TRM with the source named, instead of the TOGAF 10 TRM content of The Open Group (US-112). On 2026-12-16 the owner decided that the shipped package brings the TRM categories and generic ABBs, and that a building block a newer package version no longer contains stays imported and unchanged.

## Traceability

| Artifact | Reference |
|---|---|
| User stories | [US-112](../../../../requirements/user-stories/US-112-activate-builtin-packages.md) AC1–AC3, [US-113](../../../../requirements/user-stories/US-113-package-file-upload.md) AC1–AC3, [US-114](../../../../requirements/user-stories/US-114-atomic-import-conflict-handling.md) AC1–AC3 |
| Requirements | [REQ-112](../../../../requirements/req/REQ-112-activate-builtin-packages.md), [REQ-113](../../../../requirements/req/REQ-113-package-file-upload.md), [REQ-114](../../../../requirements/req/REQ-114-atomic-import-conflict-handling.md), [REQ-111](../../../../requirements/req/REQ-111-continuum-scope-protection.md), [REQ-184](../../../../requirements/req/REQ-184-safe-import-parsing.md) |
| Use cases | [UC-18](../../../../requirements/use-cases/UC-18-import-continuum-package.md) basic flow, A1, A2, E1, E2, BR-01 to BR-04 |
| Business objects | [architecture-building-block](../../../../business-objects/architecture-building-block.md), [solution-building-block](../../../../business-objects/solution-building-block.md), [architecture-pattern](../../../../business-objects/architecture-pattern.md), [reference-architecture](../../../../business-objects/reference-architecture.md), [trm-category](../../../../business-objects/trm-category.md), [entity](../../../../business-objects/entity.md) |
| Sprint | S21, change 2 (after 1 `us-115-trm-categories`; then 3 `us-120-technology-diversity`, 4 `us-150-four-eyes-approval`) |
| Owner decisions | 2026-12-14: own TRM taxonomy instead of the TOGAF 10 TRM; 2026-12-16: the shipped package brings the TRM categories and generic ABBs; a building block that a newer package version no longer contains stays imported and unchanged |
| Screens | SCR-035 (new story, `legacy-mockup` → `implemented`), SCR-034 (the action "Import package") |
| ADRs | [ADR-002](../../../../adrs/ADR-002-continuum-repository.md), [ADR-049](../../../../adrs/ADR-049-organization-extensions-of-packages.md), ADR-013 (spec-first), ADR-031 (screens), ADR-043 (licenses of shipped content) |

### Realigned REQ and US details

- **US-112 AC1, REQ-112 AC1 "TOGAF 10 TRM with 47 ABBs, 38 TRM categories, 12 patterns":** the shipped package is "OEA Technical Reference Model" (`oea-trm`) with OEA's own TRM categories and generic ABBs, structured after the TOGAF TRM with the source named (owner decisions 2026-12-14 and 2026-12-16); the preview shows its own counts (design D8).
- **REQ-112 "`POST /api/continuum/packages/{packageId}/activate`":** the operations are `listContinuumPackages`, `previewShippedContinuumPackage`, `importShippedContinuumPackage`, `previewContinuumPackage` and `importContinuumPackage` under `/continuum/packages` (design D5).
- **REQ-112 "`scope=built-in`", REQ-113 AC3, UC-18 "`scope=imported`, `sourcePackage`":** an imported building block carries the origin of `continuum/imported-building-blocks` (package ID, version and name); there is no separate `scope` field (S20 change 5b).
- **REQ-114 "Update only for `scope=imported` from the same `sourcePackage`":** "Update" is offered for a conflicting element that is active and imported from the same package; it replaces the package content and keeps the organization's values, own connections and documentation (ADR-049, design D4).
- **UC-18 A1 step 3 "only for building blocks not changed organization-specifically":** the package content of an imported building block cannot be changed by the organization (`IMPORTED_READ_ONLY`), so every active building block of the same package can be updated (design D4).
- **REQ-113 "JSON Schema or Zod":** the package is validated against the schema `ContinuumContentPackage` of the contract and then against the rules of the write path, reusing its checks: the preview reports the rules checkable on the package, the import also those that depend on the repository (design D3).
- **UC-18 A3 "package deactivation":** not part of US-112 to US-114 and not part of this change.

### Planned contract operations

- `importContinuumPackage` (`/admin/continuum/import`, multipart with `strategy` `merge`/`replace`) is replaced by the five operations of design D5; the operation ID `importContinuumPackage` moves to `POST /continuum/packages/import`.

## What Changes

- **Content package format (D1):** a JSON or YAML file with package ID, version, name, publisher, source, and the sections `elements` and `connections`. Elements and connections carry stable UUIDs, stored as the external IDs of the entities, and name their continuum model part (`abb`, `sbb`, `pattern`, `referenceArchitecture`, `trmCategory`; `refines`, `implements`, `composedOf`, `relatedTo`, `classifiedIn`, `preferredStandard`, `acceptedAlternative`, `deprecatedOption`), so a package works against every instance whose continuum model sets those parts.
- **Safe parsing and validation (D2, D3):** the import limit of REQ-184 before parsing (413), YAML without anchors, aliases and tags, bounded depth and counts, the schema, and then the rules of the write path (metatype rules, mandatory properties, the refinement cycle with its description, the TRM rules), reused from `EntityValidator`, `MetatypeRules` and `TrmRules`. A rejected package answers 422 `invalid-package` with a list of errors `{line, field, code, message}`, and nothing is stored.
- **Conflicts (D4):** an element or connection whose external ID exists already is a conflict, listed in the preview with "Skip" as default. "Update" is offered only for active content of the same package. Elements a newer version no longer contains stay unchanged and are listed in the import log.
- **Atomic import (D6):** one transaction, all writes through the in-transaction writes of `EntityBatch` and `EntityHierarchy` with one batch ID and the origin set by an internal `PackageWrite` that no API path can reach, rolled back as a whole on any error; one audit event `continuum.package-imported` with a batch ID, `continuum.package-rejected` for a rejected import; the import log with counts per kind.
- **Operations (D5):** the list of shipped packages with preview and "Already imported", the preview of a shipped or uploaded package, and the import of each, all with `metamodel:write`.
- **Shipped package `oea-trm` 1.0.0 (D8):** OEA's own TRM categories and generic ABBs in `packages/content/`, with the source and the trademark notice.
- **Screen SCR-035 (D7):** "Import package" on SCR-034 opens `/continuum/import` with the steps Choose, Preview, Conflicts and Result.

## Capabilities

### New Capabilities

- `continuum/content-packages`: the format, the validation, the conflicts, the atomic import, the operations, the shipped package and SCR-035.

### Modified Capabilities

- `continuum/imported-building-blocks`: the origin marking is set by the content import (the only writer), and an update by a newer package version is not a write of the organization.

## Impact

- **Contract:** `listContinuumPackages`, `previewShippedContinuumPackage`, `importShippedContinuumPackage`, `previewContinuumPackage`, `importContinuumPackage` (moved); the schemas `ContinuumContentPackage`, `ContinuumContentElement`, `ContinuumContentConnection`, `ContinuumPackageSummary`, `ContinuumPackagePreview`, `ContinuumPackageConflict`, `ContinuumPackageImportRequest`, `ContinuumPackageImportLog`, `ContinuumPackageError`; the existing problem type `invalid-package` with `errors` and `truncated`, the codes `PACKAGE_UPDATE_NOT_ALLOWED` and `UNSUPPORTED_FILE_TYPE`; the first `multipart/form-data` operations; `/admin/continuum/import` removed.
- **Packages and database:** `packages/content/oea-trm.json`, copied into the jar by a new include in `backend/pom.xml`; migration V71 `continuum_package_imports` (the imports per package, for "Already imported").
- **Backend:** `io.oea.app.continuum.ContinuumPackages` (list, preview, import), a parser `ContinuumPackageReader` (JSON and YAML, locations), the validation, the conflict detection, overloads of `EntityBatch` and `EntityHierarchy` with a `PackageWrite`, `EntityStore.markOrigin`, an ArchUnit rule, `io.oea.core.continuum.ContinuumPackageStore`, `ContinuumController`, the size limits of the new paths in `RequestSizeConfiguration` (filter and multipart).
- **Frontend:** `features/continuum/pages/ContinuumImportPage.vue` with the route `/continuum/import`, the action on SCR-034, the story SCR-035.
- **Docs:** manual en/de (`manual/administration/continuum-packages.md` and `manual/de/administration/continuum-packages.md` new, the sidebar, links from `usage/continuum.md` and `administration/metamodel-packages.md`, the setting row in `administration/operations.md`), `docs/audit-event-catalog.md`, SCREENS.md (SCR-034, SCR-035), the business objects and `docs/data-model.puml` (the package import table), US-112/113/114 and REQ-112/113/114 status notes, `THIRD-PARTY-LICENSES.md` unchanged (own content).
