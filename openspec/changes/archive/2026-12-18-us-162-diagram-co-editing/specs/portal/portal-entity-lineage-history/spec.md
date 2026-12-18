## ADDED Requirements

### Requirement: Diagram session groups in the portal

The history in the portal SHALL name the diagram session group of each version as the app does, without the diagram, and the tab "History" SHALL show consecutive versions of one group as one expandable entry with author, time span and "N versions".

Trace: US-162 AC6, SCR-051, owner decision 2026-12-17, design D7

#### Scenario: Group in the portal

- **WHEN** a portal reader opens the history of "ERP" with a group of 2 versions by Kurt
- **THEN** the response names the group with 2 versions and no diagram, and the tab shows one entry "2 versions" without a diagram name
