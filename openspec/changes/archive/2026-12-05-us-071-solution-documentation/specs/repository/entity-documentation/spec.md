## ADDED Requirements

### Requirement: Versions from a solution

A chapter version written by a go-live SHALL name the solution, keep the last author of the solution chapter as its author, and be listed and restored like every other version. The audit SHALL name the person who took the solution live.

Trace: REQ-206, owner decision 2026-12-05

#### Scenario: Version from a go-live

- **WHEN** "CRM Renewal" goes live with a change of "Quality Goals" saved by Michael, and Kurt takes it live
- **THEN** the new version of "Quality Goals" has Michael as its author and names "CRM Renewal", and the audit names Kurt

#### Scenario: Restore before the go-live

- **WHEN** Anna restores the version of "Quality Goals" before the go-live
- **THEN** a new version holds that content, as for every restore
