# US-078: Export of the metamodel configuration

## Why

S26 ([sprint plan](../../../../docs/sprint-plan.md), milestone v1.x), the first of three changes of UC-04 "exchanging metamodels between instances"; then US-033 (import of an own file) and US-079 (single viewpoints). An organization with several OEA instances cannot move its metamodel from one to another, back it up outside the database or keep it in Git (US-078, REQ-058). The contract has the operation `exportMetamodelPackage` as planned, but the package format describes the content of one publisher: it knows neither the origin of an element nor what an organization added to the types of a package.

## Traceability

| Artifact | Reference |
|---|---|
| User stories | [US-078](../../../../requirements/user-stories/US-078-export-metamodel-configuration.md); prepares [US-033](../../../../requirements/user-stories/US-033-import-metamodel.md) AC1–AC4 and [US-079](../../../../requirements/user-stories/US-079-export-and-import-viewpoint.md) |
| Requirements | [REQ-058](../../../../requirements/req/REQ-058-export-metamodel.md) AC1, AC2, AC4, AC5; AC3 with US-033; [REQ-033](../../../../requirements/req/REQ-033-metamodel-import.md), [REQ-059](../../../../requirements/req/REQ-059-viewpoint-import-export.md), REQ-175 (audited exports), REQ-184 (import limit) |
| Use case | [UC-04](../../../../requirements/use-cases/UC-04-configure-metamodel.md) |
| Sprint | S26, change 1 |
| Owner decisions | 2026-12-29: content chosen at the export (all by default, or own content with the packages it needs); in the target own content is editable, package content stays read-only; document collections and additions to packages are exported, the visibility of properties is not |
| Screens | SCR-030 (tab "Export") |
| ADRs | [ADR-002](../../../../adrs/ADR-002-continuum-repository.md), [ADR-026](../../../../adrs/ADR-026-external-system-integration.md) §9, [ADR-049](../../../../adrs/ADR-049-organization-extensions-of-packages.md), [ADR-032](../../../../adrs/ADR-032-authorization-model.md), [ADR-025](../../../../adrs/ADR-025-i18n-strategy.md), ADR-013 (spec-first) |

### Realigned REQ and US details

- **REQ-058 "same format as the import format", sprint plan S26 "the format of the metamodel packages":** an own format `oea-metamodel-export` (design D1); US-033 imports it.
- **REQ-058 `includeBuiltins`, AC5:** the parameter `content` with `all` and `organization` (owner decision 2026-12-29, design D3).
- **REQ-058 "key order alphabetical":** the order of the schema, lists sorted (design D4).
- **REQ-058 `{instanceId}`, US-078 `{instance-slug}`:** the instance slug (design D5).
- **REQ-058 "streaming recommended":** the file is built in memory (design D5).
- **US-078 "connection types and arc42Collections", "creationSteps":** connection metatypes and document collections; creation steps do not exist.
- **US-078 "built-in types included but marked as immutable":** with `content=all`, marked by `scope` (design D2).
- **Contract `exportMetamodelPackage` (planned):** implemented with `format` and `content` instead of `configId` and `includeI18n` (design D7).

## What Changes

- `GET /metamodel/export` is implemented: a download as YAML (default) or JSON for holders of `metamodel:write`.
- The person chooses the content (owner decision 2026-12-29): `all` (default), the whole metamodel with the origin of every element, or `organization`, only the own content with the list of the packages it needs.
- The file has its own format `oea-metamodel-export`: the element definitions with their origin, the additions to package types (property mappings, necessity overrides, labels) and the document collections (owner decision 2026-12-29). Settings of the instance and of security administration are not exported (design D2).
- SCR-030 gets the tab "Export" with the choice of content and format.
- The export is audited as `metamodel.exported`.

Not part of this change: the import of the file with preview and choice of entries (US-033, next change), the export of a single viewpoint (US-079), the visibility of properties (owner decision 2026-12-29), extensions of solutions.

## Capabilities

### New Capabilities

- `metamodel/metamodel-export`: content, format, permission and audit of the export, and its tab on SCR-030.

### Modified Capabilities

None. The import of packages stays as it is; it refuses a JSON export file with 422 until US-033.

## Impact

- `api/openapi.yaml`: `exportMetamodelPackage` implemented (design D7): parameters `format` and `content`, YAML and JSON as binary with `contentSchema`, new schema `MetamodelExport` and its parts.
- Backend: `app/metamodel`, `api/metamodel`, read methods in `core/metamodel`; `build-info` of the `spring-boot-maven-plugin` for the OEA version; no new dependency, no change of the schema.
- Frontend: tab on SCR-030 with its story, shared download helper, `en.json`, `de.json`.
- Documentation: REQ-058, US-078, US-033 and REQ-033 (decision on the import), ADR-026 §9, `docs/audit-event-catalog.md`, user manual, `docs/screens/SCREENS.md`, sprint plan.
