## ADDED Requirements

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
