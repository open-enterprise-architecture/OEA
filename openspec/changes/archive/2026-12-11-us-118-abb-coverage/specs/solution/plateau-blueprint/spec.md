## MODIFIED Requirements

### Requirement: Target of a plateau

`getPlateauBlueprint` SHALL answer for plateau readers the blueprint and its active ABBs and patterns, each at most 200 by name with their number, and per ABB and in total whether it is covered in the plateau (null when realized), creating nothing. Without blueprint or with a deleted one the lists SHALL be empty; an unknown plateau 404.

Trace: US-110 AC1, US-118, UC-11 A2, UC-20 A4

#### Scenario: ABBs and patterns as target

- **GIVEN** "Target 2027" has the blueprint "Cloud-Native Platform", composed of three ABBs and one pattern
- **WHEN** Michael, holding `solution:write`, reads the target of "Target 2027"
- **THEN** the answer lists the three ABBs and the pattern with the numbers 3 and 1, and no entity is created

#### Scenario: Target beyond 200

- **GIVEN** the blueprint of "Target 2028" is composed of 200 ABBs, and that of "Target 2029" of 201
- **WHEN** Michael reads both targets
- **THEN** the first lists 200 ABBs with the number 200, and the second 200 with the number 201

#### Scenario: Deleted blueprint

- **GIVEN** the blueprint of "Target 2027" is deleted
- **WHEN** Michael reads the target
- **THEN** the lists are empty, and no name of the reference architecture is answered

#### Scenario: Without permission

- **WHEN** a person with only `entity:read` reads the target of "Target 2027"
- **THEN** the answer is 403

#### Scenario: Coverage of the target ABBs

- **GIVEN** the blueprint of "Target 2027" is composed of "API Gateway" and "Identity Provider", "CRM" conforms to "API Gateway", and the active solution "CRM Replacement" of "Target 2027" retires "Legacy IAM", the only instance of an SBB implementing "Identity Provider"
- **WHEN** Michael reads the target of "Target 2027"
- **THEN** "API Gateway" is covered, "Identity Provider" is not, and the covered count is 1

#### Scenario: Unapproved target ABB

- **GIVEN** the target ABB "Event Mesh" of "Target 2027" is `proposed` and "Orders" conforms to it
- **WHEN** Michael reads the target
- **THEN** "Event Mesh" is covered

#### Scenario: Realized plateau

- **GIVEN** "Baseline 2026" is realized and has a blueprint
- **WHEN** Michael reads its target
- **THEN** the ABBs are listed without coverage, and the covered count is null

### Requirement: Blueprint on the screen "Plateaus"

SCR-065 SHALL offer in "New plateau" and "Edit" of every plateau not realized the field "Blueprint" (approved reference architectures, "Clear"). A plateau SHALL show "Blueprint: <name>", its badges and in "Target building blocks" the ABBs with "Covered" or "Gap", the patterns and, with `entity:read`, "Open in conformance analysis".

Trace: US-110 AC1, US-118, UC-11 A2, A3

#### Scenario: Blueprint chosen in the dialog

- **WHEN** Kurt opens "New plateau", chooses the status "Target", types "Cloud" in "Blueprint", chooses "Cloud-Native Platform" and saves
- **THEN** the plateau "Target 2027" shows "Blueprint: Cloud-Native Platform"

#### Scenario: Only approved ones offered

- **WHEN** Kurt types "Platform" in "Blueprint"
- **THEN** "Cloud-Native Platform" is offered, and the proposed "Draft Platform" is not

#### Scenario: Target building blocks

- **WHEN** Michael opens "Target building blocks" of "Target 2027"
- **THEN** "ABBs (3) – 2 covered" and "Patterns (1)" are listed, each ABB with "Covered" or "Gap", and choosing "Show details" on "API Gateway" opens its details

#### Scenario: No longer approved

- **GIVEN** the blueprint of "Target 2027" was set to `deprecated`
- **WHEN** Kurt opens "Plateaus"
- **THEN** "Target 2027" shows the blueprint with the badge "No longer approved"

#### Scenario: Blueprint field for a baseline

- **WHEN** Kurt opens "Create initial baseline"
- **THEN** the dialog offers the field "Blueprint"

#### Scenario: Names without entity:read

- **GIVEN** Michael holds `solution:write` and not `entity:read`
- **WHEN** he opens "Target building blocks" of "Target 2027"
- **THEN** the names of the blueprint and of its ABBs and patterns are shown, and no property value of them

#### Scenario: Open in conformance analysis

- **GIVEN** Kurt holds `entity:read` and `plateau:write`
- **WHEN** he chooses "Open in conformance analysis" in "Target building blocks" of "Target 2027"
- **THEN** "Conformance analysis" opens with the scope "Target 2027"

#### Scenario: No link without entity:read

- **GIVEN** Michael holds `solution:write` and not `entity:read`
- **WHEN** he opens "Target building blocks" of "Target 2027"
- **THEN** the badges "Covered" and "Gap" are shown, and "Open in conformance analysis" is not
