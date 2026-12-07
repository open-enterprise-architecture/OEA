## ADDED Requirements

### Requirement: Chapter references in solution copies

A chapter reference SHALL resolve to the corresponding chapter in every copy of its document: the solution copy of a repository document, the copy from a predecessor-plateau solution, the repository after the go-live and after the plateau go-live, including chapters created in a solution. A chapter reference alone SHALL NOT cause a documentation conflict.

Trace: US-131 AC2–AC4, REQ-134, REQ-206

#### Scenario: Reference in the solution copy

- **GIVEN** the repository chapter "Context" of "CRM" refers to "Building block view"
- **WHEN** Michael starts the documentation of "CRM" in the solution "CRM Renewal"
- **THEN** the reference in the solution chapter "Context" shows "Building block view" and selects the solution chapter

#### Scenario: Chapter created in a solution

- **GIVEN** Michael adds the chapter "Risks" in "CRM Renewal" and refers to it from "Context"
- **WHEN** "CRM Renewal" goes live
- **THEN** the repository chapter "Context" shows the reference "Risks" as a link to the repository chapter "Risks"

#### Scenario: Plateau copy

- **GIVEN** a solution of plateau 1 adds the chapter "Risks" and refers to it, and a solution of plateau 2 copies that document
- **WHEN** plateau 1 and then plateau 2 go live
- **THEN** the reference resolves in the plateau-2 copy and in the repository after each go-live

#### Scenario: No conflict from references

- **GIVEN** the solution copy of "Context" is unchanged and contains a reference
- **WHEN** "CRM Renewal" goes live
- **THEN** no documentation conflict is reported for "Context"
