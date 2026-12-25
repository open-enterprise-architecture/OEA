# Delta: metamodel/labels

## ADDED Requirements

### Requirement: Enumeration values in every view

The bundle SHALL also hold the label of an enumeration value under its property and stored value. Every view of the client and the web portal that shows an enumeration value SHALL show this label, and the stored value where none is known. Requests and stored data SHALL keep the stored value.

Trace: issue #475, US-140, REQ-152, ADR-025, owner decision 2026-12-25, design D9

#### Scenario: Properties panel

- **GIVEN** the German label of `active` is "Aktiv"
- **WHEN** Kurt, with the language German, selects "SAP ERP" and opens the list of its status
- **THEN** value and options show "Aktiv" as in the catalog, and saving sends `active`

#### Scenario: History

- **WHEN** Kurt compares two versions of "SAP ERP" with a changed status
- **THEN** both values show their German labels

#### Scenario: Value no longer in the metamodel

- **WHEN** a version holds a value that was removed from the enumeration
- **THEN** the stored value shows

#### Scenario: Changed label

- **WHEN** an administrator changes the German label of `active`
- **THEN** the open views show the new label without a reload

#### Scenario: New enumeration value

- **GIVEN** an administrator adds the value `retired` with the German label "Ausgemustert" by a package import
- **WHEN** Kurt has the properties of "SAP ERP" open
- **THEN** its status list offers "Ausgemustert" without a reload

#### Scenario: Maintenance

- **WHEN** an administrator reads or sets the labels of a locale
- **THEN** the key under property and stored value is neither listed nor accepted
