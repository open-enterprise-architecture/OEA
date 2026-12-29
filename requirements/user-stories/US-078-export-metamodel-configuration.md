---
id: US-078
title: Export Metamodel Configuration
use_case: UC-04
requirement: REQ-058
priority: should
status: in-progress
story_points: 3
created: 2026-06-26
---

# US-078: Export Metamodel Configuration

**As** a Lead Enterprise Architect (Kurt, SH-03)  
**I want** to export the current metamodel configuration as a JSON or YAML file,  
**so that** I can import it into another OEA instance, back it up, or version it with the team.

## Acceptance Criteria

- [x] "Export metamodel" button available in the MetamodelConfiguration UI (SCR-030, tab "Export")
- [x] Export contains all EntityTypeDefinitions (incl. scope, extends, properties); the person chooses everything or the own content only
- [x] Export contains all connection types and the document collections (and the additions to packages, the viewpoints and the model assignments)
- [x] Format: JSON and YAML selectable
- [x] Every element carries its scope; built-in and imported types are included with `content=all` and read-only in the target
- [ ] The exported file can be re-imported via US-033: own content as editable, content of packages as read-only (open until US-033 imports the own format; until then a test reads the file back into the format)
- [x] File name: `oea-metamodel-{instance-slug}-{date}.json` (or `.yaml`)

## Technical Notes

- `GET /api/v1/metamodel/export?format=json|yaml&content=all|organization`
- ADR-002: the export carries the scope of every element; the own format `oea-metamodel-export` replaces the package format for this file (change us-078-metamodel-export)
