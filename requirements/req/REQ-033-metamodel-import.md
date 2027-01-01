---
id: REQ-033
title: Import metamodel from file
type: functional
priority: should
status: realized
version: 0.5.1
created: 2026-06-25
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-04
  business_objects:
    - metamodel-configuration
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

# REQ-033: Import metamodel from file

## Statement

The system MUST allow persons with metamodel editor permission to upload a metamodel configuration file (YAML or JSON); the system MUST validate the file before import, show a preview of the changes (diff: new types, conflicts, unchanged types), and import only after explicit confirmation.

## Rationale

Many organizations have existing architecture standards as YAML/JSON documents, or an architect lead prepares the metamodel locally and submits it as a file. The import path is more efficient than manually entering many EntityTypes via the GUI, especially during initial setup. The mandatory diff before import protects against unintentionally overwriting existing configuration.

## Context

YAML is the primary import format (corresponds to the format from §14 of the concept). JSON is an equivalent alternative. ArchiMate XMI is out of scope of this requirement. Besides the package format, the import reads the file of the metamodel export (REQ-058, `oea-metamodel-export`): own content of the source is imported as editable content of the organization, exactly like content created in the target; content of packages stays read-only (owner decision of 2026-12-29). A package the instance lacks is installed from the file (read-only); a package in another version, also an older one, is brought to the version of the file, and the preview names what that deletes (values, viewpoints, diagrams, assignments) and asks for a confirmation. Overwriting an own element changes what the file carries and keeps what only the instance has; the import never deletes own content (that is possible on the screen only). Built-in types cannot be overwritten. An own element whose name an element of a package or of another kind has is not importable until the file is corrected.

## Type-Specific Fields

### For type=functional

**Inputs**:

- File (YAML or JSON); format is detected automatically
- Confirmation by the user after the preview

**Processing**:

1. Upload: accept the file; maximum size is the single instance-wide import limit of REQ-184 (default 10 MB); larger files are rejected with HTTP 413 before parsing
2. Parsing: convert YAML/JSON into an internal data structure with a safely configured parser (no type instantiation, bounded alias expansion and nesting depth, REQ-184); syntax errors → immediate error message
3. Schema validation: mandatory fields present, types correct, cardinality format valid, enum values not empty
4. Diff calculation per entry (types, properties, categories, layers, viewpoints, document collections, additions to packages, the models and packages): matched by ID, then by name; status new, changed (with the changed fields), unchanged or not importable (with the reason, e.g. built-in or other package)
5. The user chooses the entries to import; choosing an entry chooses what it needs; the preselection holds the new entries and the packages that are new or changed
6. Import in one transaction on the previewed state (fingerprint of the preview; otherwise 409 and a new preview) under one batch ID

**Outputs**:

- Preview diff (before the import)
- Summary after import: the entries created and changed by kind, the batch ID, and what was deleted
- Audit log entries for each imported/updated type

**Error Cases**:

- File not parseable (invalid YAML/JSON) → 422 with the line and column of the error
- Schema violation (e.g., missing mandatory field `name`) → list of all validation errors
- All entries of the file are conflicts → import not possible without confirmation; the user must correct the file
- File too large → error message with size limit

## Acceptance Criteria

**AC1**:

- Given: a valid YAML file with 3 new custom EntityTypes
- When: Kurt uploads the file and confirms the preview
- Then: all 3 types are present in the MetamodelConfiguration; the audit log contains 3 entries

**AC2**:

- Given: a YAML file that defines a type with the name `ApplicationComponent` (built-in)
- When: Kurt uploads the file
- Then: the preview shows this entry as red/conflict with "not importable (built-in)"; it cannot be confirmed

**AC3**:

- Given: a syntactically invalid YAML file
- When: Kurt uploads it
- Then: an error message with line and column appears immediately; no preview

**AC4**:

- Given: a valid file with 2 new types and 1 conflicting (overwritable custom type)
- When: Kurt confirms only the 2 new types and skips the conflict
- Then: only the 2 new ones are imported; the existing custom type remains unchanged

**AC5**:

- Given: a JSON file with a structure identical to the YAML variant
- When: Kurt uploads it
- Then: it is handled in the same way (format auto-detected)

**AC6** (Own content is kept):

- Given: an own type of the instance has a property, value, chapter or allowed connection that the file does not have
- When: the type is overwritten
- Then: it stays; fields the file leaves out keep their value; an entry that would take values away is not importable

**AC7** (Package of the file):

- Given: the file holds a package in another version
- When: it is previewed
- Then: both versions, the entities that lose values and the diagrams that are deleted are named, and the import asks for a confirmation

**AC8** (State of the preview):

- Given: the metamodel or the file changed since the preview
- When: the import is sent
- Then: it is rejected with 409, and a new preview is shown

**AC9** (Limits):

- Then: a file has at most 10,000 entries; at most 100 errors are listed, with a note when there are more

**AC10** (Package import):

- Given: a package brings an element whose ID or name belongs to the organization, the software or another package
- When: it is imported
- Then: the whole import is rejected with 409 and lists the conflicts; a re-import updates and removes only content of the same package

**AC11** (Viewpoint dropped by a package):

- Given: a new version of a package no longer has a viewpoint used by 2 diagrams
- When: it is imported
- Then: the viewpoint and both diagrams are deleted and counted, the entities stay

**AC12** (Rejected imports):

- When: an import by an authorized person is rejected
- Then: the audit trail holds it with its reason

## Verification Method

- [x] Method: test (automated)
- [x] Test setup: valid YAML/JSON files; file with built-in conflict; invalid syntax; partial import test
- [x] Measurement tool: test suite of the import module
- [x] Pass criterion: AC1–AC5 green
- [x] Integrated in CI: yes

## Dependencies

- **Prerequisites**: REQ-032 (the import result corresponds to the same schema as the GUI result; both end up in MetamodelConfiguration); REQ-184 (safe parsing and size limit), REQ-185 (bounded evaluation of imported expressions and patterns)
- **Downstream effects**: none of its own; imported types behave like types created via GUI
- **Conflicts**: none known

## Risks of Non-Fulfillment

- Risk 1: Without import, many types must be entered manually via the GUI – time-consuming during initial setup, low to medium severity
- Risk 2: Import without a diff preview could unintentionally overwrite existing configuration, medium severity (mitigated by the mandatory diff)

## Trade-offs

- Partial import (AC4) increases UI complexity (checkboxes per entry) but offers flexible control. Alternative: all-or-nothing → simpler but less flexible. Recommendation: partial import.

## Implementation Notes

- Backend: `POST /metamodel/import/file/preview` (multipart `file`) answers the preview with a fingerprint; `POST /metamodel/import/file` (multipart `file`, `entries`, query `fingerprint`) imports the chosen entries (change us-033-metamodel-file-import, design D8). `POST /metamodel/import` stays the import of a package of the starter format
- YAML parsing: established library (e.g., Jackson `jackson-dataformat-yaml` / SnakeYAML in the Java backend, ADR-012)
- Diff: calculated server-side, not client-side (file is never parsed directly in the browser)

## Implementation

- ADR(s): [ADR-026](../../adrs/ADR-026-external-system-integration.md) §9
- Implemented by: OpenSpec change `us-033-metamodel-file-import` (next to `us-033-import-metamodel`, the package import)
- Tests: `MetamodelFileImportTests`, `MetamodelFileImportExecutionTests`, `MetamodelFilePackageTests`, `MetamodelFileLimitsTests`, `MetamodelFileRoundTripTests`, `RequestSizeLimitTests`, `metamodel-file-import.feature`, `ImportSection.spec.ts`, `fileChoice.spec.ts`
- Verification status: verified

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-25 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-10-13 | requirements-engineer | Security review SEC-21: size limit harmonized with REQ-184 (single configurable limit, default 10 MB); safe parsing referenced |
| 0.3.0 | 2026-12-29 | fullstack-engineer | The import also reads the export file of REQ-058: own content editable, content of packages read-only (owner decision of 2026-12-29) |
| 0.4.0 | 2026-12-29 | fullstack-engineer | Implemented: preview with status per entry and fingerprint, choice of entries, one transaction under one batch ID, packages installed or brought to the version of the file, overwriting keeps what only the instance has (owner decisions of 2026-12-29) |
| 0.5.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `metamodel` added |
| 0.5.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
