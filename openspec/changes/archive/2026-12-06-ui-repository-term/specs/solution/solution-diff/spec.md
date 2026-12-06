## MODIFIED Requirements

### Requirement: Drift markings on the screen

A field changed in the catalog since capture SHALL read "Changed in the repository since capture" with an icon, and an entity no longer in the catalog SHALL read "No longer in the repository" in its current column.

Trace: REQ-041 Processing, owner decisions 2026-11-13 and 2026-12-06

#### Scenario: Drift shown

- **GIVEN** an entry field is marked as changed in the catalog since capture
- **WHEN** SCR-062 shows it
- **THEN** the field carries the text "Changed in the repository since capture" with an icon

#### Scenario: Entity no longer in the catalog shown

- **GIVEN** an entry is marked as no longer in the catalog
- **WHEN** SCR-062 shows it
- **THEN** its current column reads "No longer in the repository"
