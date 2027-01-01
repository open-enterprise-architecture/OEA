---
id: REQ-058
title: Export metamodel configuration
type: functional
priority: should
status: realized
version: 0.4.1
created: 2026-06-26
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-04
  business_objects:
    - metamodel-configuration
    - viewpoint
  business_rules: []
  stakeholders:
    - SH-03
    - SH-06
  concept:
    - concept/40-extensibility/14-extensibility.md
  adrs: []
supersedes: []
superseded_by: []
---

# REQ-058: Export metamodel configuration

## Statement

The system MUST enable persons with metamodel editor permission to download the MetamodelConfiguration of their own instance as a YAML file or JSON file, as the whole metamodel or as the own content only; the file MUST name the origin of every element, so that the import according to REQ-033 of another OEA instance restores own content as editable and content of packages as read-only.

## Rationale

Organizations with multiple OEA instances (e.g., a corporate standards instance + a project instance) must be able to transfer metamodels between instances. The export also serves for versioning and backing up the metamodel configuration outside the database (Git repo, document management).

## Context

The file is an own format (`oea-metamodel-export`, version 1.0), not a metamodel package: a package carries the content of one publisher under one `packageId` and the import marks all of it read-only. The export carries:

- layers, categories, property definitions with enum values, entity types and connection types with their mappings (past and future entries included, default values as text), constraints, composition and mentionable flags
- viewpoints with notation, element and connection types, mappings, default sizes and routing (cf. REQ-059)
- the additions an organization made to the types of packages (`packageAdditions`)
- the assignments of the organization, lineage and continuum model
- the document collections with their chapter templates and translations
- the labels (translations) of the elements
- the `packages` the content comes from or refers to, with their version

Not in the file: the content of solution extensions, retired property definitions, persons, creators and the visibility of properties, and the settings of the instance (lock mode, re-import settings, diagram and spell checking settings).

The person chooses the content: `all` (default; every element with its scope and, for imported ones, its package) or `organization` (own elements, additions, model assignments, document collections and organization labels, with the list of the packages that the file refers to). A reference leads to an ID in the file, to one of `packages` or to a built-in element.

## Type-Specific Fields

### For type=functional

**Inputs**:

- Format selection: YAML (default) or JSON
- Content: `all` (default) or `organization`

**Processing**:

1. Read the instance's current MetamodelConfiguration from the database
2. Serialize into the chosen format (YAML/JSON); the order of lists and keys is fixed (named elements by name, then ID; keys in the order of the schema), so that two exports of an unchanged metamodel differ only in the export time
3. Insert a header comment with export timestamp, OEA version and instance slug (YAML); the same values are fields of the file (JSON and YAML)
4. Deliver as a file download

**Outputs**:

- File download; filename: `oea-metamodel-{instance-slug}-{yyyy-mm-dd}.yaml` (or `.json`)
- HTTP header: `Content-Disposition: attachment`

**Error Cases**:

- No permission → HTTP 403
- Unknown `format` or `content` → HTTP 400 (`application/problem+json`)
- The audit event `metamodel.exported` cannot be written → HTTP 500, no file
- Internal serialization errors → HTTP 500 with log entry (no stack trace in the response)

## Acceptance Criteria

**AC1** (Export as YAML):

- Given: Kurt has metamodel editor permission; instance has 5 custom EntityTypes, 2 ArchitectureLayers, 3 viewpoints
- When: Kurt exports as YAML
- Then: Download starts; YAML contains all 5 custom EntityTypes, 2 ArchitectureLayers, 3 viewpoints with notationMappings and default sizes

**AC2** (Export as JSON):

- Given: Same configuration as AC1
- When: Kurt exports as JSON
- Then: Download starts; JSON is structurally equivalent to the YAML version

**AC3** (Roundtrip compatibility; verified with REQ-033):

- When: Kurt imports the exported YAML file into another OEA instance via REQ-033
- Then: Own types are imported as editable, content of packages as read-only (diff shows: X new types, 0 syntax errors). Verified by the round-trip test of the import (`MetamodelFileRoundTripTests`: export, delete, import, export again; the two exports are equal apart from the head)

**AC4** (Without permission):

- Given: Franz has no metamodel editor permission
- When: Franz calls the export endpoint
- Then: HTTP 403; no download

**AC5** (own content only):

- When: Kurt exports with `content=organization`
- Then: The file contains only own elements, the additions to packages, the model assignments, the document collections and the organization labels; no element of a package or built-in; `packages` lists the packages it refers to

**AC6** (Locked metamodel):

- Given: the instance is `import-only`
- When: the metamodel is exported
- Then: the file is downloaded

**AC7** (One state):

- When: the metamodel changes during the export
- Then: the file shows the state before or after the change, never a part of it

**AC8** (Audit):

- When: an export is made
- Then: `metamodel.exported` names format, content and the numbers of the elements

## Verification Method

- [x] Method: test (automated)
- [x] Test setup: Instance with known configuration; export roundtrip test (export → import into clean instance → comparison)
- [x] Measuring tool: Test suite of the export module
- [x] Pass criterion: AC1–AC5 green
- [ ] Integrated in CI: yes, as soon as implementation exists

## Dependencies

- **Prerequisites**: REQ-033 (import; export format must be import-compatible)
- **Downstream effects**: Combined with REQ-033, this enables metamodel versioning in Git
- **Conflicts**: none known

## Risks of Non-Fulfillment

- Risk 1: Metamodel transfer between instances is only possible manually (high effort with many custom types)
- Risk 2: No external backup of the metamodel outside the database

## Implementation Notes

- Backend: `GET /metamodel/export?format=yaml&content=all` (operation `exportMetamodelPackage`, change us-078-metamodel-export)
- The file is built in memory once per request (the metamodel is configuration, bounded by what administrators enter); the audit event is written before the file is sent
- Header comment: `# OEA Metamodel Export | instance: {id} | exported: {ISO8601} | oea-version: {version}`

## Implementation

- ADR(s): [ADR-026](../../adrs/ADR-026-external-system-integration.md) §9
- Implemented by: OpenSpec changes `us-078-metamodel-export` (AC1, AC2, AC4, AC5) and `us-033-metamodel-file-import` (AC3)
- Tests: `MetamodelExportTests`, `MetamodelExportFilesTests`, `MetamodelExportStoreTests`, `MetamodelFileRoundTripTests` (AC3), `metamodel-export.feature`, `ExportSection.spec.ts`
- Verification status: verified

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-26 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-12-29 | fullstack-engineer | Own format with the origin of every element instead of the package format; `content=all\|organization` instead of `includeBuiltins`; fixed order of lists and keys; instance slug in the file name; document collections, additions to packages, viewpoints; settings of the instance left out (owner decisions of 2026-12-29) |
| 0.3.0 | 2026-12-29 | fullstack-engineer | AC3 verified by the round-trip test of the import (change us-033-metamodel-file-import); the publisher of every package is part of the file (`publisher`, at most 200 characters) |
| 0.4.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `metamodel` added |
| 0.4.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
