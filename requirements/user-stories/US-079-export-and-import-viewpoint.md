---
id: US-079
title: Export and Import a Viewpoint
use_case: UC-04
requirement: REQ-059
priority: should
status: done
story_points: 3
created: 2026-06-26
---

# US-079: Export and Import a Viewpoint

**As** a Lead Enterprise Architect (Kurt, SH-03)  
**I want** to export individual viewpoints as JSON files and import them into other OEA instances,  
**so that** organizational standards for diagram views (e.g. standard landscape map (Bebauungsplan) view) can be shared.

## Acceptance Criteria

- [x] A single viewpoint can be exported via the menu "Export" at each viewpoint in the viewpoint manager (SCR-031), as YAML or JSON
- [x] Export contains: viewpoint metadata, the allowed entity and connection types with their names and packages, the notation mappings and the default sizes
- [x] Import via `POST /api/v1/admin/viewpoints/import` (multipart upload of the YAML or JSON file) with a preview before anything is stored
- [x] On name conflict: the user chooses between overwrite, rename, or cancel
- [x] A viewpoint of a package is exportable; its file is imported as an own viewpoint under another name and is editable (owner decision 2026-12-30, replaces "read-only on import")

## Technical Notes

- `GET /api/v1/admin/viewpoints/{id}/export`
- `POST /api/v1/admin/viewpoints/import/preview` and `POST /api/v1/admin/viewpoints/import`
- Own format `oea-viewpoint-export`, consistent with the metamodel export (US-078) in its header and the origin of the types; only single viewpoints are exported (no ZIP, owner decision 2026-12-30)

## Implementation

- Implemented by: OpenSpec change `us-079-viewpoint-exchange`
- Verification status: verified
