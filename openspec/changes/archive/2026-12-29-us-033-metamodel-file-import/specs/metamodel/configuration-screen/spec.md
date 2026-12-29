# metamodel/configuration-screen Delta

## MODIFIED Requirements

### Requirement: Lock mode in the configuration

Under settings, an administrator SHALL see and switch whether the instance metamodel is locked (`import-only`). While it is locked, the configuration SHALL show a notice that points to the imports and SHALL offer no action that changes metamodel content, except the tabs "Import" and "Starter packages".

Trace: US-035 AC1, AC3, REQ-035, US-033, owner decision 2026-11-04

#### Scenario: Locked metamodel

- **GIVEN** the instance metamodel is locked
- **WHEN** an administrator opens the metamodel configuration
- **THEN** all metatypes are shown with a notice about the lock mode and the imports, no action to create, change or delete is offered, and the tabs "Import" and "Starter packages" are offered

#### Scenario: Unlocking

- **WHEN** an administrator switches the lock mode off under settings
- **THEN** the actions to create, change and delete are offered again
