# portal/portal-release Specification

## Purpose

Defines who releases the repository and the sticky notes of its diagrams for the web portal, and what the portal shows without the release.

## ADDED Requirements

### Requirement: Setting of the release

A holder of `settings:manage` SHALL read and change whether the web portal shows the repository and whether it shows the sticky notes of its diagrams. A new instance SHALL release the repository and not the notes. A change SHALL need the version read before and SHALL be audited with old and new values; a write without a change SHALL keep the version and audit nothing.

Trace: US-186 AC1, AC6, AC7, REQ-242 AC3, AC5, design D1, D5

#### Scenario: New instance

- **WHEN** Max reads the setting of a new instance
- **THEN** the repository is released and the notes are not

#### Scenario: Changed

- **WHEN** Max ends the release of the repository with the current version
- **THEN** the version grows, and `settings.portal-release-changed` holds the old and the new values

#### Scenario: Outdated or missing version

- **WHEN** Max writes with an outdated version, and then without one
- **THEN** the answers are 412 and 428, and nothing changes

#### Scenario: Without permission

- **WHEN** Kurt without `settings:manage` reads or changes the setting
- **THEN** the answer is 403, and nothing changes

### Requirement: Portal without the release

While the repository is not released, every list of the web portal SHALL be empty and every single object of it SHALL answer 404, for every caller, before anything is read. The operations of the work area SHALL NOT be affected.

Trace: US-186 AC2, AC3, REQ-242 AC1, design D2

#### Scenario: Not released

- **GIVEN** the repository is not released
- **WHEN** Petra, who holds only `portal:read`, and Kurt, who also holds `entity:read`, open the portal
- **THEN** both see no catalog, no dashboard and no folder, and the addresses of a catalog, a dashboard, an entity and a diagram in the portal answer 404

#### Scenario: Work area

- **GIVEN** the repository is not released
- **WHEN** Kurt opens a catalog in the application
- **THEN** he sees it as before

#### Scenario: Released again

- **WHEN** Max releases the repository again
- **THEN** the same addresses show their content

### Requirement: Open pages follow the release

A change of the release SHALL be announced so that open pages of the portal read again without a reload. While the repository is not released, a holder of `portal:read` without `entity:read` SHALL receive no hints about changes and SHALL NOT join the presence of an entity, a catalog or a dashboard.

Trace: US-186 AC5, REQ-198, REQ-197, design D4

#### Scenario: Home page open

- **GIVEN** Petra has the home page of the portal open
- **WHEN** Max ends the release
- **THEN** her lists become empty without a reload

#### Scenario: No hints

- **GIVEN** the repository is not released
- **WHEN** Kurt changes "SAP ERP"
- **THEN** Petra's browser hears nothing of it, and the browser of a holder of `entity:read` does

### Requirement: Section "Web portal" on SCR-038

The system settings SHALL show a holder of `settings:manage` the section "Web portal" with a switch for the repository and one for the sticky notes. The switch for the notes SHALL be disabled while the repository is not released and keep its value. "Save" SHALL be enabled after a change only; an outdated state SHALL offer to reload.

Trace: US-186 AC1, AC6, REQ-242, design D1

#### Scenario: Notes need the repository

- **GIVEN** both switches are on
- **WHEN** Max switches the repository off and saves
- **THEN** the switch for the notes is disabled and still on, and both values are stored

#### Scenario: Outdated

- **WHEN** Max saves after somebody else has changed the setting
- **THEN** a dialog offers "Reload", which shows the stored values
