# Spec Delta

## MODIFIED Requirements

### Requirement: Work in progress is kept

A view SHALL NOT read again while a dialog is open, a save runs or a dashboard is being arranged; it SHALL read once when that ends. A hidden browser tab and a page in a tab of the work area that is not in view SHALL NOT read and SHALL read once when they come into view. A failed background read SHALL leave the shown data in place.

Trace: US-167 AC5, design D7, US-173 AC3, design D7 of us-173-work-area-tabs

#### Scenario: Arranging widgets

- **GIVEN** Kurt arranges the widgets of a dashboard
- **WHEN** an entity changes that a widget counts
- **THEN** his arrangement stays, and the figures update after he ended the edit mode

#### Scenario: Many changes

- **WHEN** 50 changes that concern a catalog are committed within 2 seconds
- **THEN** the open catalog reads at most twice

#### Scenario: Tab of the work area in the background

- **GIVEN** a catalog is open in a tab that is not in view
- **WHEN** 20 changes that concern it are committed, and Kurt then activates the tab
- **THEN** the catalog read nothing meanwhile, and reads once when it is shown
