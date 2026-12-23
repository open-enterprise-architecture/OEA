# Spec Delta

## MODIFIED Requirements

### Requirement: Details panel

Selecting a shape or edge on the page of a diagram SHALL show the details of its entity in the properties panel, with name, description, metatype and values in the form of its metatype. Holders of `entity:write` SHALL change what they may write; each change SHALL be sent as an operation when its field is left, with missing mandatory values marked. Changes of others SHALL show in the open panel. Readers SHALL see it read-only.

Trace: UC-10 step 6, US-074, US-162 AC2, AC9, US-170, SCR-010, SCR-021, owner decisions 2026-11-19, 2026-11-20, 2026-12-23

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
