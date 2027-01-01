---
id: REQ-059
title: Import and export viewpoints
type: functional
priority: should
status: realized
version: 0.5.1
created: 2026-06-26
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-04
  business_objects:
    - viewpoint
    - metamodel-configuration
  business_rules: []
  stakeholders:
    - SH-03
    - SH-06
    - SH-07
  concept:
    - concept/40-extensibility/14-extensibility.md
    - concept/30-dynamics/12-domain-views.md
  adrs: []
supersedes: []
superseded_by: []
---

# REQ-059: Import and export viewpoints

## Statement

The system MUST enable persons with the permission `viewpoint:manage` to export a single viewpoint, own or of a package, as a YAML or JSON file and to import such a file as an own, editable viewpoint; before anything is stored the system MUST show a preview and MUST match every type the file uses against the types of the target instance by ID and by name, and an import with a missing type MUST be rejected as a whole with all missing types named.

## Rationale

Viewpoints encapsulate visual knowledge (which types, which representation, which default sizes). This knowledge should be reusable between teams, between OEA instances and in a viewpoint catalog (community library). The file names the types the viewpoint uses with their names and packages, so that it can be matched in another instance and a missing type is named in words.

## Context

- The file has its own format `oea-viewpoint-export` (`formatVersion` `1.0`) with the origin of the file (`exportedAt`, `oeaVersion`, `sourceInstance`), the packages, the viewpoint with all its fields (including the notation mappings with their elements and visual hints and the default sizes in pt) and the types it uses (`id`, `name`, `isConnection`, `scope`, `packageId`).
- Own viewpoints and viewpoints of packages can be exported. The import creates an own viewpoint in any case (owner decision 2026-12-30, replaces the former rule that a viewpoint of a package is read-only on import): `viewpointType` and `sourcePackage` of the file are not taken over, so a viewpoint of a package can be imported under another name and edited.
- The ID of the file is kept if no viewpoint holds it; otherwise the import creates a new ID.
- Only single viewpoints are exported; the ZIP of all own viewpoints is dropped (owner decision 2026-12-30). The export of the metamodel with the own content carries all own viewpoints with the types they need (REQ-058).
- The import does not check the semantics of the `notationElement` values beyond the rules of a viewpoint (prefix of the notation, sizes, limits).

## Type-Specific Fields

### Export

**Inputs**:

- Viewpoint ID, format `yaml` or `json`

**Processing**:

1. Read the viewpoint and the types it uses in one consistent view
2. Serialize as YAML or JSON with the header comment (export timestamp, OEA version, source instance)
3. Write the audit event `viewpoint.exported` before the file is sent

**Outputs**:

- File download; filename: `oea-viewpoint-{name}-{yyyy-mm-dd}.{yaml|json}` with the name in lower-case ASCII (the ID when nothing is left)

**Error Cases**:

- Viewpoint not found → HTTP 404
- No permission → HTTP 403
- Unknown format → HTTP 400

### Import

**Inputs**:

- Viewpoint file (multipart upload, `file`) and for the import the choice: `mode` `create` (optional `name`, 1 to 255 characters) or `overwrite` (`targetId` and `targetVersion`)

**Processing**:

1. Accept the file; maximum size is the single instance-wide import limit of REQ-184 (default 10 MB); larger files → HTTP 413 before parsing
2. Parsing with the safely configured reader (REQ-184); syntax and schema errors → HTTP 422 with up to 100 errors with line and field; the file of a metamodel export is answered with a hint to the import of the metamodel
3. Preview: types matched by ID, then by name with the same kind; missing types; the existing viewpoint of the same ID or name with the fields an overwrite would change; a free name when the name is taken. Nothing is stored
4. Type validation: a missing type → HTTP 422 `UNKNOWN_TYPE`, one error per missing type; no partial import (BR-08 of the viewpoint)
5. Conflict: the person chooses between overwriting an own viewpoint (fields of the file are taken, what only the instance has stays), importing under another name and cancelling; a viewpoint of a package is never overwritten
6. Persist in one transaction; audit event `viewpoint.imported`

**Outputs**:

- HTTP 201 with the created viewpoint, or 200 with the overwritten one

**Error Cases**:

- Missing types → HTTP 422 `UNKNOWN_TYPE` with all missing types
- Invalid viewpoint (no element type, more than 500 types of a kind, invalid mapping) → HTTP 422 `INVALID_VIEWPOINT`
- Overwriting a viewpoint of a package → HTTP 422 `READ_ONLY_VIEWPOINT`
- Name taken → HTTP 409 `viewpoint-name-taken` with a free name; viewpoint changed since the preview → HTTP 409 `preview-outdated`
- File too large → HTTP 413
- Invalid YAML or JSON → HTTP 422 with line/column information

## Acceptance Criteria

**AC1** (Export single viewpoint):

- Given: Own viewpoint `Cloud Security View` with 4 entity types and 3 notation mappings
- When: Kurt exports this viewpoint as YAML
- Then: the file contains all fields of the viewpoint including the notation mappings and the sizes, and the 4 types with their names

**AC2** (Roundtrip):

- When: Kurt imports the exported file into another instance (all types present) or into the same instance after deleting the viewpoint
- Then: HTTP 201; the viewpoint exists with the same ID and an identical configuration; a new export equals the first one

**AC3** (Missing types):

- Given: the file uses the types `Security Zone` and `Firewall`, which the target instance lacks
- When: Kurt imports the file
- Then: HTTP 422; each missing type is named with its package; no viewpoint is created

**AC4** (Name conflict):

- Given: the target instance already has an own viewpoint with the name of the file
- When: Kurt chooses the file
- Then: the preview offers overwriting (naming the changed fields and the diagrams) and another name (prefilled `<name> (2)`); the import without a choice is HTTP 409 with the proposed name; no import without an explicit choice

**AC5** (Viewpoint of a package):

- Given: the file of a viewpoint of a package
- When: Kurt imports it under another name
- Then: HTTP 201; the viewpoint is `user-defined`, has no package and can be edited; the viewpoint of the package is unchanged

**AC6** (dropped): the bulk export of all own viewpoints as a ZIP is not part of the requirement (owner decision 2026-12-30).

**AC7** (Same type once):

- When: two types of the file fit one type of the instance
- Then: the one with the same ID is matched, the other one is missing; a type of the other kind never fits

**AC8** (Overwriting):

- When: an own viewpoint is overwritten
- Then: the allowed types are united (at most 500 per kind), and what only the instance has stays; without a difference neither version nor audit changes

## Verification Method

- [x] Method: test (automated)
- [x] Test setup: Instance with known viewpoints; the viewpoint removed for the roundtrip; test file with missing types; test file with a name conflict
- [x] Measuring tool: Test suite of the import/export module
- [x] Pass criterion: AC1–AC5 green
- [ ] Integrated in CI: yes, as soon as implementation exists

## Dependencies

- **Prerequisites**: viewpoint.md v0.2.0 (ID-based referencing as a stable foundation); REQ-033 (import pattern for diff + confirmation; viewpoint import is stricter: no partial import); REQ-184 (safe parsing, size limit; viewpoint files from a community library are untrusted input)
- **Downstream effects**: Enables a community library for viewpoints (e.g., ArchiMate standard viewpoints importable from an external source)
- **Conflicts**: none known

## Risks of Non-Fulfillment

- Risk 1: Viewpoint knowledge is instance-bound and not reusable; every team redefines representation standards
- Risk 2: During metamodel migration (EntityType renaming), viewpoints cannot be ported if there is no ID-based referencing

## Implementation Notes

- Export: `GET /admin/viewpoints/{id}/export?format=yaml|json` (operation `exportViewpoint`)
- Preview: `POST /admin/viewpoints/import/preview` (operation `previewViewpointFile`); import: `POST /admin/viewpoints/import` (operation `importViewpointFile`, multipart)
- All three need `viewpoint:manage`; the lock mode of the metamodel does not apply
- Matching and validation server-side; no client-side pre-parsing

## Implementation

- ADR(s): [ADR-002](../../adrs/ADR-002-continuum-repository.md) (package content is read-only), [ADR-032](../../adrs/ADR-032-authorization-model.md)
- Implemented by: OpenSpec change `us-079-viewpoint-exchange` (AC1 to AC5; AC6 dropped by owner decision 2026-12-30) and, for the import of viewpoints in metamodel packages, `us-091-viewpoint-notations` (package section `viewpoints`, audited in `metamodel.package-imported`)
- Tests: `ViewpointExportTests`, `ViewpointFilesTests`, `ViewpointFileReadingTests`, `ViewpointFilePreviewTests`, `ViewpointFileImportTests`, `viewpoint-exchange.feature`, `ViewpointExchange.spec.ts`
- Verification status: verified

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-26 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-10-13 | requirements-engineer | Security review SEC-21: size limit harmonized with REQ-184 (was 256 KB); safe parsing referenced |
| 0.3.0 | 2026-11-17 | Change us-091-viewpoint-notations | Import of viewpoints in metamodel packages implemented; export and standalone import not |
| 0.4.0 | 2026-12-30 | Change us-079-viewpoint-exchange | Own file format `oea-viewpoint-export`, preview, match by ID and name, import as an own viewpoint also from a package (owner decision 2026-12-30), AC5 replaced, AC6 (ZIP) dropped; operations under `/admin/viewpoints` |
| 0.5.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `metamodel` added |
| 0.5.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
