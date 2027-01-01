# US-033: Import of a metamodel file with preview and choice of entries

## Why

S26 ([sprint plan](../../../../docs/sprint-plan.md), milestone v1.x), the second of three changes of UC-04 "exchanging metamodels between instances", after US-078 (export) and before US-079 (single viewpoints). The export file of US-078 cannot be read by any instance yet, and an organization can import only the packages shipped with OEA through the screen. The API takes a package as JSON, without a preview and only as a whole (US-033 AC1–AC5, REQ-033).

## Traceability

| Artifact | Reference |
|---|---|
| User stories | [US-033](../../../../requirements/user-stories/US-033-import-metamodel.md) AC1–AC5; completes [US-078](../../../../requirements/user-stories/US-078-export-metamodel-configuration.md) ("can be re-imported") |
| Requirements | [REQ-033](../../../../requirements/req/REQ-033-metamodel-import.md) AC1–AC5, [REQ-058](../../../../requirements/req/REQ-058-export-metamodel.md) AC3, [REQ-184](../../../../requirements/req/REQ-184-safe-import-parsing.md) AC1, AC2, AC4, REQ-114, REQ-034 |
| Use case | [UC-04](../../../../requirements/use-cases/UC-04-configure-metamodel.md) A1, E1, E2 |
| Sprint | S26, change 2 |
| Owner decisions | 2026-12-29 (US-078): own content of the file is editable in the target, content of packages stays read-only. 2026-12-29 (US-033): a package missing in the target is installed from the file; a package installed in another version is brought to the version of the file; overwriting an own element keeps what the file does not have, deleting is possible only on the screen |
| Screens | SCR-030 (tab "Import") |
| ADRs | [ADR-002](../../../../adrs/ADR-002-continuum-repository.md), [ADR-026](../../../../adrs/ADR-026-external-system-integration.md) §9, [ADR-049](../../../../adrs/ADR-049-organization-extensions-of-packages.md), [ADR-032](../../../../adrs/ADR-032-authorization-model.md), ADR-013 (spec-first) |

### Realigned REQ and US details

- **US-033, REQ-033 `POST /metamodel/import` + `/confirm`:** `POST /metamodel/import/file/preview` and `POST /metamodel/import/file`; the existing JSON import of a package stays (design D8).
- **US-033 AC1 "all 5 as `imported`":** the audit trail names them as imported with one batch ID; their scope is `organization` (owner decision 2026-12-29).
- **REQ-033 "unchanged: same name and same definition":** compared by ID, then by name (design D3).
- **REQ-033 "all entries are conflicts → the user must correct the file":** nothing can be selected, the import stays disabled.
- **UC-04 E2 "`extends` contains an unknown type":** the entry is not importable; the others can be imported.
- **US-033 "Batch UUID ... used for all audit entries":** also the packages installed from the file carry it; `metamodel_package_imports.batch_id` is unique per package and batch (design D11).

## What Changes

- A person with `metamodel:write` uploads a YAML or JSON file, an export of US-078 or a metamodel package, and sees a preview of its entries: new, changed, unchanged or not importable with the reason.
- The person chooses the entries. New entries and packages are preselected, changed own entries are not. Entries that need each other are chosen together.
- Own content becomes editable content of the organization. Overwriting changes and adds; it never deletes an element, a property, a value, an allowed connection or entity data, and a field the file leaves out keeps its value.
- Packages in the file are installed, or brought to the version of the file. The preview names the values, viewpoints, diagrams and organization mappings that this deletes, computed without a trial import, and the import asks for a confirmation.
- The import is one transaction with one batch ID in the audit trail. It works in the lock mode `import-only`.
- The export file additionally names the publisher of each package, which the installation needs.

Not part of this change: the file of a single viewpoint (US-079), deleting elements that the file does not have, extensions of solutions, ArchiMate XMI.

## Capabilities

### New Capabilities

- `metamodel/metamodel-file-import`: reading, preview, choice, import and audit of a metamodel file, and its tab on SCR-030.

### Modified Capabilities

- `metamodel/metamodel-export`: the file names the publisher of each package.
- `metamodel/lock-mode`: the import of a metamodel file stays possible in `import-only`.
- `metamodel/configuration-screen`: a locked metamodel offers the tabs "Import" and "Starter packages".
- `metamodel/package-import`: a package uploaded as a file may be YAML.
- `metamodel/change-history`: a file import is one batch and part of the kind of imports.

## Impact

- `api/openapi.yaml`: two operations and their schemas, `publisher` in `MetamodelExportPackage` (design D8).
- Backend: `app/metamodel`, `api/metamodel`, stores in `core/metamodel`; the safe reader moves from `app/continuum` to `app/shared`; `PackageImporter` is split into check and install and reused inside the import; the request size limit covers the two paths. No new dependency.
- Schema: in `V1__schema.sql` the unique constraint of `metamodel_package_imports.batch_id` becomes unique per batch and package (no migration, nothing is in operation).
- Frontend: tab "Import" on SCR-030 with its story, the labels of the change history, `en.json`, `de.json`.
- Documentation: REQ-033, REQ-058, US-033, US-078, UC-04 (open question on the partial import), ADR-026 §9, `docs/audit-event-catalog.md`, `docs/data-model.puml`, `business-objects/metamodel-configuration.md`, user manual, `docs/screens/SCREENS.md`.
