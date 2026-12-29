# metamodel/metamodel-export Delta

## ADDED Requirements

### Requirement: Publisher of each package

The export file SHALL name the publisher of each listed package beside its ID and version, so that the import can install the package from the file.

Trace: REQ-058, US-033, owner decision 2026-12-29

#### Scenario: Publisher of a starter package

- **GIVEN** `oea-starter-togaf-classic` is imported
- **WHEN** the metamodel is exported
- **THEN** `packages` names its ID, its version and its publisher as recorded at the last import
