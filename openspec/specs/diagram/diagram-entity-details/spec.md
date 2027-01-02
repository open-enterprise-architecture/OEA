# diagram/diagram-entity-details Specification

## Purpose

Defines the details of an entity shown in a diagram: reading them, searching reference targets, changing entities together with the diagram, the version check of interactive entity edits, and the details panel of the canvas (SCR-021).

## Requirements

### Requirement: Read the details of a shown entity

A principal with `entity:read` SHALL read an entity shown by a shape or edge: name, description, metatype, version, values (unreadable ones redacted), per property whether it may be read and changed, and missing mandatory properties. Otherwise, or for a deleted entity or diagram, the answer SHALL be 404.

Trace: REQ-236, UC-10 step 6, US-074, REQ-160, owner decisions 2026-11-19 and 2026-11-20, diagram/diagram-connections

#### Scenario: Details of a shown entity

- **GIVEN** "Order to Cash" shows "SAP ERP" with the values "Status" = "active" and "Investment" = 5 000 000
- **WHEN** Franz, holding `entity:read`, reads the details of "SAP ERP" in "Order to Cash"
- **THEN** he gets name, description, metatype, version and both values, each marked as not changeable for him

#### Scenario: Restricted value

- **GIVEN** "Investment" is readable only for the role `finance`
- **WHEN** Franz, without that role, reads the details of "SAP ERP"
- **THEN** "Investment" is redacted

#### Scenario: Connection shown by an edge

- **GIVEN** "Order to Cash" has an edge of the connection "SAP ERP → CRM Cloud"
- **WHEN** Franz reads the details of "SAP ERP → CRM Cloud" in "Order to Cash"
- **THEN** he gets its name, description, metatype, version and values

#### Scenario: Entity not shown

- **WHEN** Franz reads the details of an entity that has no shape and of a connection that has no edge in "Order to Cash"
- **THEN** each response is 404

### Requirement: Reference targets for the details

A principal with `entity:read` SHALL search, for a reference property, the entities that are not deleted and have its referenced metatype, by name, in pages. A property definition that is not a reference property SHALL answer 422 naming it.

Trace: REQ-236, UC-10 step 6, US-074, repository/entity-write (property values checked against the mapped definitions)

#### Scenario: Reference targets

- **GIVEN** "Hosted on" references "Technology Component", and "Linux Cluster" and "SAP ERP" exist
- **WHEN** Anna searches the reference targets of "Hosted on" with "Lin"
- **THEN** she gets "Linux Cluster" and not "SAP ERP"

#### Scenario: Not a reference property

- **WHEN** Anna searches the reference targets of "Status", an enum property
- **THEN** the response is 422 naming the property

### Requirement: Change entities with the diagram

A diagram save or an operation of the session SHALL change entities shown by a shape or edge (name, description, values; not endpoints) and set values of new entities and connections, written like every entity write – checked, mandatory values required, blocked by open issues, versioned, audited. The changes of one batch on one entity SHALL be one entity write.

Trace: REQ-236, UC-10 step 6, US-074, US-162, repository/entity-write, owner decisions 2026-11-19, 2026-11-20, 2026-12-17

#### Scenario: Value completed

- **GIVEN** "Invoice Approval" is incomplete because "Process Owner" has no value
- **WHEN** Anna enters "Process Owner" in the details panel and leaves the field
- **THEN** one batch is sent, "Invoice Approval" has the value in a new version, audited as an entity change, and its shape is no longer marked as incomplete

#### Scenario: Mandatory value still missing

- **GIVEN** "Invoice Approval" is incomplete
- **WHEN** an API call saves the layout with a change of only its description, and an operation changes only its description
- **THEN** the save is rejected with 422 `MANDATORY_MISSING` and the operation with `MANDATORY_MISSING`, and nothing changes

#### Scenario: Mandatory value removed

- **GIVEN** "Order Handling" has the mandatory value "Process Owner"
- **WHEN** Anna clears "Process Owner" in the details panel
- **THEN** the operation is rejected with `MANDATORY_MISSING`, and the value stays

#### Scenario: New entity with values

- **WHEN** Anna places a new "Business Process" "Invoice Approval" and enters "Process Owner" in the details panel
- **THEN** "Invoice Approval" is created incomplete and then has the value in one batch, and is not incomplete

#### Scenario: Restricted property

- **GIVEN** "Investment" is writable only for the role `finance`
- **WHEN** an API call by Anna, without that role, changes "Investment" of "SAP ERP" with the diagram, and Anna sends the same change as an operation
- **THEN** the response is 403 and the operation is rejected with `forbidden`, and nothing changes

#### Scenario: Entity with an open issue

- **GIVEN** "SAP ERP" has an unresolved open issue of a solution
- **WHEN** Anna changes "SAP ERP" with the diagram
- **THEN** the change is rejected with `entity-blocked` naming "SAP ERP" and its open issue, and nothing changes

#### Scenario: Connection changed

- **WHEN** Anna changes the description of the connection "SAP ERP → CRM Cloud" shown by an edge
- **THEN** the connection has the description in a new version, audited as an entity change

#### Scenario: Entity not shown

- **WHEN** an API call or an operation changes an entity that has no shape and no edge in the diagram
- **THEN** the save answers 422 naming the change and the operation is rejected, and nothing changes

#### Scenario: Limits

- **WHEN** an API call carries 500 entity changes, then 501, a name of 255 and of 256 characters, a description of 2000 and of 2001 characters, and an expected version of 1 and of 0
- **THEN** 500, the name of 255, the description of 2000 and the expected version 1 are accepted, and the others are rejected with 400, and nothing changes

### Requirement: Entity version check for interactive edits

An entity change saved through `saveDiagramView` SHALL be written only if the entity still has the version read; otherwise the save SHALL be rejected with 409 `entity-version-conflict` naming every such entity with its current version, and nothing SHALL change. An operation of the session SHALL follow the merge per attribute instead. The batch API SHALL keep writing without a version check.

Trace: REQ-236, #69, repository/entity-write, owner decision 2026-11-19, US-162

#### Scenario: Changed meanwhile

- **GIVEN** an API client read "SAP ERP" at version 4, and a batch changed it to version 5
- **WHEN** the client saves the layout with a change of "SAP ERP" at version 4
- **THEN** the response is 409 `entity-version-conflict` naming "SAP ERP" with the current version 5, and nothing changes

#### Scenario: Operation in the session

- **GIVEN** Anna's canvas shows "SAP ERP" at version 4, and Kurt renamed it to version 5
- **WHEN** Anna changes "Status" of "SAP ERP" in the details panel
- **THEN** the change is applied, and "SAP ERP" has Kurt's name and Anna's status

#### Scenario: Batch unchanged

- **GIVEN** "SAP ERP" has version 5
- **WHEN** a batch updates "SAP ERP" without a version
- **THEN** the update is written as before

### Requirement: Details panel

Selecting a shape or edge of a diagram SHALL show its entity in the properties panel: name, description, metatype and the values in the form of its metatype. Holders of `entity:write` SHALL change what they may write; a change SHALL be sent when its field is left. Missing mandatory values SHALL be marked. Changes of others SHALL show. Readers SHALL see it read-only.

Trace: REQ-236, UC-10 step 6, US-074, US-162 AC2, AC9, US-170, owner decisions 2026-11-19, 2026-11-20, 2026-12-23

#### Scenario: Edit and save

- **WHEN** Anna selects "SAP ERP", changes "Status" to "retiring" and leaves the field
- **THEN** the change is saved, and the panel shows the new version

#### Scenario: Change of another participant

- **WHEN** Kurt renames "SAP ERP" while Anna has its panel open
- **THEN** Anna's panel shows the new name

#### Scenario: Edge selected

- **WHEN** Anna selects the edge of "SAP ERP → CRM Cloud"
- **THEN** the panel shows the connection with its metatype and values, editable for her

#### Scenario: Mandatory marked

- **WHEN** Anna selects the incomplete "Invoice Approval"
- **THEN** the panel marks "Process Owner" as required and missing

#### Scenario: Version conflict

- **GIVEN** Kurt changed "SAP ERP" in the diagram after Anna's canvas read it
- **WHEN** Anna changes "Status" of "SAP ERP" in the panel
- **THEN** no version conflict is shown; the change is applied per attribute and Kurt's change stays

#### Scenario: Reader

- **WHEN** Franz, holding only `entity:read`, selects "SAP ERP"
- **THEN** the panel shows its values without input fields

#### Scenario: Input kept while another object is selected

- **GIVEN** Anna entered a description for the incomplete "Invoice Approval", which is marked "Not saved yet"
- **WHEN** she clicks "SAP ERP" in the explorer and then the shape "Invoice Approval" again
- **THEN** the panel shows "SAP ERP" and then "Invoice Approval" with her input

#### Scenario: Panel collapsed

- **GIVEN** Anna collapsed the properties panel
- **WHEN** she selects a shape, and then chooses "Details" in its context menu
- **THEN** the panel stays collapsed on the selection and expands on "Details"

### Requirement: Mandatory connection in the details panel

The details panel of the canvas SHALL offer the missing mandatory connections of the selected entity as the properties panel does. Inputs of an entity that lacks one SHALL stay on the page until the connection exists, as for a mandatory value. An entity created on the canvas without one SHALL be created and its shape marked as incomplete.

Trace: US-069 AC7, REQ-066 AC5, design D6

#### Scenario: New entity

- **WHEN** Kurt creates "SAP ERP" on the canvas, whose type needs a domain
- **THEN** it exists, its shape names "Belongs To → Domain", and the panel offers the connection

#### Scenario: Connection added

- **WHEN** he adds the connection to "Sales" in the panel
- **THEN** the mark disappears without the domain being on the diagram

#### Scenario: Description before the connection

- **WHEN** he changes the description first and then adds the connection
- **THEN** the description is saved after the connection exists
