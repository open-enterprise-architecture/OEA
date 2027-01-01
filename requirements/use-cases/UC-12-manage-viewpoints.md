---
id: UC-12
title: Create and Manage Viewpoints
status: implemented
priority: must
target_release: v1.0
complexity: medium
version: 0.4.1
created: 2026-06-27
last_updated: 2027-01-01
primary_actor: SH-03
secondary_actors:
  - SH-04
references:
  business_objects:
    - viewpoint
    - metamodel-configuration
    - person
    - authorization-role
  requirements:
    - requirements/req/REQ-059-viewpoint-import-export.md
  user_stories:
    - requirements/user-stories/US-079-export-and-import-viewpoint.md
    - requirements/user-stories/US-090-viewpoint-crud.md
    - requirements/user-stories/US-091-viewpoint-notation-mapping.md
    - requirements/user-stories/US-092-system-viewpoint-readonly.md
  concept:
    - concept/30-dynamics/12-domain-views.md
  related_use_cases:
    - UC-04
    - UC-05
---

# UC-12: Create and Manage Viewpoints

## Diagram

```plantuml
@startuml UC-12-Viewpoint
left to right direction
skinparam actorStyle awesome

actor "Kurt\n(Lead EA)" as Kurt
actor "Michael\n(Solution Architect)" as Michael

rectangle "OEA – Manage Viewpoints" {
  usecase "Create User-defined\nViewpoint" as UC_Create
  usecase "Edit Viewpoint\n(EntityTypes / Notation)" as UC_Edit
  usecase "Export Viewpoint\n(JSON)" as UC_Export
  usecase "Import Viewpoint\n(JSON)" as UC_Import
  usecase "Delete Viewpoint" as UC_Delete
  usecase "View System Viewpoints\n(read-only)" as UC_System
}

Kurt --> UC_Create
Kurt --> UC_Edit
Kurt --> UC_Export
Kurt --> UC_Import
Kurt --> UC_Delete
Kurt --> UC_System
Michael --> UC_System

UC_Create ..> UC_Edit : <<extend>>
@enduml
```

## Goal in Context

OEA delivers a set of system-defined viewpoints (ArchiMate 3, UML, BPMN 2.0). However, every organization has specific perspectives that cannot be represented in standard viewpoints — for example a "Cloud Security View", a "Domain Overview" or a customer-specific BPMN layout. The Lead Enterprise Architect must be able to create and configure such user-defined viewpoints and export or import them if needed, without duplicating the metamodel.

A viewpoint defines: which entity and connection types may appear in diagrams of this type, which notation is used (ArchiMate 3, UML or BPMN 2.0) and how the elements are rendered by default (notation element, size).

## Persona and Story

**Primary Actor**: [Kurt – Lead Enterprise Architect](../../business-analysis/stakeholders/SH-03-kurt-lead-enterprise-architect.md)

**Other Stakeholders**: [Michael – Solution Architect](../../business-analysis/stakeholders/SH-04-michael-solution-architect.md) (uses viewpoints in UC-05; no active step in this UC)

**Story**: As a Lead Enterprise Architect, I want to define architecture views that show exactly the entity types and the notation that are relevant for our organization — so that diagrams are created consistently and do not have to be configured anew each time.

## Trigger

1. Kurt wants to introduce a new, organization-specific architecture view
2. An imported set of viewpoints is to be adopted for the instance (import flow)
3. An existing user-defined viewpoint must be adapted (new EntityTypes have been added to the metamodel)
4. A user-defined viewpoint is no longer needed and is to be deleted

## Preconditions

- [ ] Kurt is logged in (UC-01) and holds `viewpoint:manage` (for example with the role `enterprise-architect`)
- [ ] The instance's MetamodelConfiguration contains the EntityTypes and ConnectionTypes to be used in the new viewpoint (UC-04)
- [ ] For the import flow: a YAML or JSON file of an exported viewpoint is available

## Postconditions

### On Success (create)

- A new `ViewpointDefinition` entry with `viewpointType=user-defined` exists in the MetamodelConfiguration
- The viewpoint is immediately selectable for new diagrams
- `createdBy` and `createdAt` are set

### On Failure

- No new object was persisted; existing viewpoints unchanged
- Error message with a concrete hint (validation error, permission, import conflict)

## Basic Flow

*Default case: Kurt creates a new user-defined viewpoint.*

1. **Kurt**: navigates to the metamodel configuration → section "Viewpoints" (`/settings/metamodel/viewpoints`)
2. **System**: shows all viewpoints in two groups:
   - System-defined viewpoints (read-only; marked with an icon)
   - User-defined viewpoints (editable, deletable)
3. **Kurt**: clicks "Create new viewpoint"
4. **System**: opens creation form with:
   - Name (mandatory field; max. 255 characters; must be unique within the instance)
   - Description (optional; max. 1000 characters)
   - Notation (selection: generic, `ArchiMate 3`, `UML`, `BPMN 2.0`; default generic), "Ask 'New parent?'" and the course of new connections
5. **Kurt**: fills in the basic fields and clicks "Next"
6. **System**: shows the type selection page:
   - List of all EntityTypes from the MetamodelConfiguration (built-in + custom), grouped by ArchitectureLayer (if configured)
   - List of all connection types (`isConnection=true`)
   - Kurt selects via checkbox which ones should be allowed in this viewpoint
7. **Kurt**: selects EntityTypes and ConnectionTypes and clicks "Next"
8. **System**: shows the notation mapping page for each selected EntityType:
   - Per type: dropdown for `notationElement` (filtered by selected notation; shows only matching prefix elements)
   - Fields for the default size in pt: width and height per EntityType, a length per connection type (empty: 90 × 30 pt and 90 pt)
   - Optional: `visualHint` (color or icon override)
   - System-defined types already have default mappings prefilled; custom types receive a fallback mapping
9. **Kurt**: reviews and adjusts mappings
10. **Kurt**: clicks "Save viewpoint"
11. **System**: validates (BR-01 to BR-07); saves the viewpoint; shows success message
12. **System**: new viewpoint appears in the list of user-defined viewpoints

## Alternative Flows

### A1 – Edit existing user-defined viewpoint

1. **Kurt**: clicks a user-defined viewpoint in the viewpoint list → "Edit"
2. **System**: opens edit form with prefilled values (identical structure to the creation flow)
3. **Kurt**: adjusts EntityTypes, ConnectionTypes or notation mappings
   - Note: if an EntityType used in existing diagrams is removed from `allowedEntityTypes`, the system shows a warning with the number of affected diagrams (no block, information only)
4. **Kurt**: saves; system validates and persists
5. Existing diagrams that use this viewpoint are revalidated the next time they are opened (BR-05)

### A2 – Delete user-defined viewpoint

1. **Kurt**: clicks a user-defined viewpoint → "Delete"
2. **System**: checks whether the viewpoint is used by existing diagrams
   - If yes: warning "N diagrams will be deleted" (owner decision 2026-11-19)
   - If no: direct confirmation
3. **Kurt**: confirms the deletion
4. **System**: removes the viewpoint together with its diagrams, deleted ones included, and audits each of them; the entities stay

### A3 – Export a viewpoint (REQ-059, US-079)

1. **Kurt**: opens the menu "Export" at a viewpoint in the viewpoint overview (own or of a package) and chooses "YAML" or "JSON"
2. **System**: generates the file of this one viewpoint in the format `oea-viewpoint-export` – the viewpoint with its notation mappings and sizes, and the name, kind and package of every type it uses – and starts the download

The export of several viewpoints at once is the export of the metamodel with the own content (UC-04, REQ-058).

### A4 – Import a viewpoint (REQ-059, US-079)

1. **Kurt**: clicks "Import viewpoint" and chooses a YAML or JSON file
2. **System**: reads the file safely and shows a preview: the viewpoint, the types it uses and how each is matched in the instance (by ID, by name, or missing), and an existing viewpoint of the same ID or name
   - Missing types (BR-08): the preview names all of them with their packages; "Import" stays disabled; no partial import
3. **Kurt**: if no viewpoint of the name exists, presses "Import". Otherwise he chooses between overwriting the own viewpoint (the preview names the changed fields and the diagrams that stay), importing under another name (prefilled with a free name) and cancelling
4. **System**: stores the viewpoint as an own, editable viewpoint (`user-defined`, without a package, also when the file comes from a viewpoint of a package); overwriting takes the fields of the file and keeps what only the instance has; a viewpoint of a package is never overwritten

## Exception Flows

### E1 – Name not unique

- Condition: Chosen name already exists in the MetamodelConfiguration (BR-01)
- Expected reaction: Inline validation error on the name field; saving blocked
- Resumption: Kurt chooses a different name

### E2 – EntityType not present in MetamodelConfiguration

- Condition: Kurt tries to reference an EntityType that does not (or no longer) exist in the MetamodelConfiguration (can occur during import, BR-03/BR-08)
- Expected reaction: Validation error with list of missing IDs; no partial import
- Resumption: Kurt creates the EntityType via UC-04 or adjusts the import file

### E3 – Notation element prefix does not match the notation (BR-07)

- Condition: Kurt selects a `notationElement` with the wrong prefix (e.g., `bpmn:Task` in an ArchiMate viewpoint)
- Expected reaction: Dropdown shows only elements of the selected notation; free-text input is rejected with a validation error on save
- Resumption: Kurt selects a matching notation element

### E4 – Attempt to delete a system-defined viewpoint

- Condition: Kurt tries to delete a viewpoint with `viewpointType=system-defined` (BR-02)
- Expected reaction: Delete button not visible / disabled for system-defined viewpoints
- Resumption: not necessary; UI prevents the action

### E5 – Missing permission

- Condition: Logged-in person does not hold `viewpoint:manage`
- Expected reaction: 403 Forbidden; create/edit/delete not accessible
- Resumption: Person contacts the admin (UC-02)

## Data Flow

| Step | Data | Direction | Remark |
|---|---|---|---|
| 2 | Viewpoint list (id, name, notation, viewpointType) | System → Kurt | Two groups: system-defined, user-defined |
| 4–5 | Name, description, notation | Kurt → System | Basic fields |
| 6–7 | allowedEntityTypes[], allowedConnectionTypes[] | Kurt → System | Checkbox selection from MetamodelConfiguration |
| 8–9 | notationMappings[] (entityTypeId, notationElement, visualHint), sizes[] (metatypeId, width and height or length, in pt) | Kurt → System | Per selected EntityType |
| 11 | ViewpointDefinition (complete) | System internal | Persisted in MetamodelConfiguration |
| A3 | YAML or JSON export (one viewpoint with the types it uses) | System → File | Download |
| A4 | YAML or JSON import + preview | File → System | No partial import on validation error |

## Involved Business Objects

| Business Object | Operation | Note |
|---|---|---|
| [viewpoint](../../business-objects/viewpoint.md) | create, update, delete | Core object; only user-defined editable |
| [metamodel-configuration](../../business-objects/metamodel-configuration.md) | read, update | Viewpoints are part of the MetamodelConfiguration |
| [person](../../business-objects/person.md) | read | `createdBy`; permission check |
| [authorization-role](../../business-objects/authorization-role.md) | read | `viewpoint:manage` required |

## Acceptance Criteria

- [ ] User-defined viewpoint can be created with name, notation, allowedEntityTypes, allowedConnectionTypes
- [ ] Notation mappings configurable per EntityType (notationElement, visualHint) and default sizes in pt per EntityType and connection type
- [ ] Dropdown for notationElement shows only elements of the selected notation (BR-07)
- [ ] E1: Duplicate name is rejected with an inline error (BR-01)
- [ ] System-defined viewpoints are neither editable nor deletable (BR-02); buttons disabled
- [ ] A1: Existing user-defined viewpoint editable; warning when removing a used EntityType
- [ ] A2: Deletion with warning for used viewpoints; confirmation required
- [ ] A3: Export produces a valid YAML or JSON file of the chosen viewpoint
- [ ] A4: Import matches all types of the file against the MetamodelConfiguration (BR-08); no partial import on error; preview before adoption; the result is an own viewpoint
- [ ] E5: Without `viewpoint:manage`, no access to create/edit/delete (403)

## Out of Scope

- **Creating/editing diagram instances**: diagrams are instances of a viewpoint; their management is a separate UC (not yet created)
- **Adapting system-defined viewpoints**: deliberately not provided (BR-02); operator creates user-defined viewpoints as replacement/supplement
- **Viewpoint inheritance**: a viewpoint cannot inherit from another; types are always selected explicitly
- **Extending notation elements**: the notation element catalog (ArchiMate 3, UML, BPMN 2.0) is fixed in v1.0; extension is a v2.0 topic

## Realignment

- 2026-11-19, OpenSpec change `s17-viewpoint-default-sizes` (owner decisions 2026-11-19): step 8 – the default size no longer belongs to the notation mapping. A viewpoint stores per allowed metatype an optional default size in pt (width and height for an EntityType, a length for a connection type), also without a mapping; without one an element shape is 90 × 30 pt and a connection 90 pt, whatever the notation element. SCR-031 offers the size fields in an own table with these values as placeholders; the sizes of the element catalog are no longer defaults.

- 2026-11-17, OpenSpec change `us-090-viewpoints` (owner decisions 2026-11-17): viewpoints are generic for now – the basic flow and A1, A2 without the notation steps (steps 4 notation, 8, 9): a viewpoint names the allowed element and connection metatypes of the instance; it needs `viewpoint:manage`, and the metamodel lock does not apply; the section "Viewpoints" of the metamodel page is SCR-031 at `/metamodel/viewpoints`. Notations, notation mappings, system-defined viewpoints and the diagram counts follow with the diagrams; export and import (A3, A4) are not implemented yet.
- 2026-11-17, OpenSpec change `us-091-viewpoint-notations` (owner decisions 2026-11-17, later the same day): the notation steps follow before the diagrams. Step 4 offers the notations `generic`, `archimate3`, `uml` and `bpmn2`; `generic` is the default, and viewpoints created before have it. Steps 8–9: the notation mapping is optional – per allowed entity or connection type an element of the shipped catalog (`listNotationElements`: ArchiMate 3.2, the UML component and class elements, the BPMN 2.0 core elements, and `generic:Box` and `generic:Arrow`, which fit every notation), a default size of 1–2000 and a visual hint `#rrggbb`; an unmapped type renders as the generic element. Keys carry the prefix `archimate:`, `uml:` or `bpmn:`. E3: a key of another notation, an unknown key or a shape of the wrong kind is rejected with 422 naming `mappings`, and changing the notation clears the elements that no longer fit. Step 2, E4: system-defined viewpoints come from metamodel packages (the starter package carries "Application Landscape" and "Technology Landscape"), are imported with `metamodel:write` alone and are read-only (422 `read-only-viewpoint`); SCR-031 shows them in their own group without "Edit" and "Delete". A4 is realized only as the package section `viewpoints` of the metamodel package import (UC-04): a re-import updates and deletes only the viewpoints of the same package, and an ID or name of an organization viewpoint or of another package is a conflict (409). The export (A3) and the import of viewpoint files outside packages are not implemented; the diagram counts (A1 step 3, A2 step 2) and the revalidation of diagrams (BR-05) follow with the diagrams.
- 2026-11-19, OpenSpec change `us-074-diagrams` (owner decisions 2026-11-19): the diagram counts follow with the diagrams. A1 step 3: removing an allowed type from a viewpoint that diagrams use warns "N diagrams affected" without blocking; until diagrams have shapes N is the number of diagrams of the viewpoint. A2 steps 2–4: deleting a viewpoint warns "N diagrams will be deleted", and after the confirmation the viewpoint and its diagrams are deleted in one transaction, each diagram audited, while the entities stay – the diagrams no longer keep a reference to a deleted viewpoint. The same applies to a package re-import that drops a system-defined viewpoint (A4; `diagramsDeleted` in the result). Reading, listing, creating and updating viewpoints return `diagramCount`.
- 2026-12-30, OpenSpec change `us-079-viewpoint-exchange` (owner decisions 2026-12-30): A3 exports one viewpoint, own or of a package, as YAML or JSON through the menu "Export" at each viewpoint of SCR-031 (the selection dialog and the export of several viewpoints are dropped; the metamodel export with the own content carries them all). A4 imports the file of such a viewpoint through "Import viewpoint" with a preview; the import always creates an own, editable viewpoint, also from the file of a viewpoint of a package (name taken: another name is needed), and a viewpoint of a package is never overwritten. E2: all missing types are named with their packages.

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.4.1 | 2027-01-01 | requirements-engineer | Status raised to `implemented` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
