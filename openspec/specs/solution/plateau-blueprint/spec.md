# solution/plateau-blueprint Specification

## Purpose

The blueprint of a plateau: an approved reference architecture chosen at plateau creation or edit, kept as a link with its state when it changes later, and its ABBs and patterns shown as the target of the plateau on SCR-065 without creating entities.

## Requirements

### Requirement: Choose a blueprint

`createPlateau` and `updatePlateau` SHALL take a `blueprintId` for any plateau that is not realized, the baseline included: an active reference architecture whose governance status is the approved value, readable by the writer without an override role when written. Otherwise 422 SHALL name `blueprintId`, and nothing SHALL be stored. Only the link SHALL be stored; no entity SHALL be created.

Trace: US-110 AC1, REQ-110 AC1, UC-11 A2, A3, UC-17 A2, owner decision 2026-12-11

#### Scenario: Approved reference architecture as blueprint

- **GIVEN** the reference architecture "Cloud-Native Platform" has the status `approved`
- **WHEN** Kurt creates the target plateau "Target 2027" with "Cloud-Native Platform" as blueprint
- **THEN** the answer is 201 with the blueprint "Cloud-Native Platform" in the state `approved`, and no entity is created

#### Scenario: Reference architecture not approved

- **WHEN** Kurt creates a target plateau with the `proposed` reference architecture "Draft Platform", the `deprecated` "Legacy Platform", the ABB "API Gateway", a deleted reference architecture or an unknown ID as blueprint
- **THEN** each request is rejected with 422 naming `blueprintId` and the detail "The blueprint must be an approved reference architecture.", and no plateau is created

#### Scenario: Blueprint on a baseline

- **WHEN** Kurt creates the initial baseline with the approved blueprint "Cloud-Native Platform", and later changes it to "Banking Core Platform"
- **THEN** both answers carry the chosen blueprint in the state `approved`

#### Scenario: Blueprint of a realized plateau

- **GIVEN** "Baseline 2026" was realized by the go-live of its successor
- **WHEN** Kurt clears its blueprint
- **THEN** the request is rejected with 422 "Realized plateau is read-only", and the blueprint stays

#### Scenario: Blueprint changed and cleared

- **GIVEN** "Target 2027" has the blueprint "Cloud-Native Platform"
- **WHEN** Kurt changes it to the approved "Banking Core Platform", and then clears it
- **THEN** both answers are 200, the second without blueprint, and each is audited as `plateau.updated` naming `blueprint`

#### Scenario: Status not readable

- **GIVEN** the governance status of "Cloud-Native Platform" is readable by the role `governance-reader` only, and Kurt reads it only through an override role
- **WHEN** Kurt chooses it as blueprint
- **THEN** the request is rejected with 422 naming `blueprintId`, and no `property-override-access` event is written

#### Scenario: Invalid blueprint ID

- **WHEN** Kurt sends the blueprint IDs 1 and 0
- **THEN** the first is checked as an entity ID, and 0 is rejected with 400

#### Scenario: Without plateau:write

- **WHEN** Michael, holding `solution:write` only, sets a blueprint on "Target 2027"
- **THEN** the answer is 403, and nothing changes

#### Scenario: Continuum model incomplete

- **GIVEN** the approved value of the continuum model is unset
- **WHEN** Kurt creates a target plateau with "Cloud-Native Platform" as blueprint
- **THEN** the request is rejected with 422 naming `blueprintId`

### Requirement: Blueprint after changes of the reference architecture

A plateau SHALL keep its blueprint when the reference architecture is no longer approved or is deleted, and through its go-live. The plateau SHALL carry the state of the blueprint: `approved`, `not-approved`, `deleted` (without name) or `unknown` (status not readable without an override role, or a part unset). An unchanged blueprint SHALL NOT be checked again.

Trace: US-110 AC1, REQ-110, reference architecture BR-04, owner decision 2026-12-11

#### Scenario: Blueprint deprecated

- **GIVEN** "Target 2027" has the blueprint "Cloud-Native Platform"
- **WHEN** Kurt sets the status of "Cloud-Native Platform" to `deprecated`
- **THEN** "Target 2027" carries the blueprint in the state `not-approved`, and renaming "Target 2027" is answered with 200

#### Scenario: Blueprint deleted and restored

- **GIVEN** "Target 2027" has the blueprint "Cloud-Native Platform"
- **WHEN** "Cloud-Native Platform" is deleted, and later restored
- **THEN** "Target 2027" first carries the blueprint in the state `deleted` without name, and then in the state `approved` with its name

#### Scenario: Plateau goes live

- **GIVEN** "Target 2027" succeeds the baseline and has the blueprint "Cloud-Native Platform"
- **WHEN** "Target 2027" goes live
- **THEN** the new baseline "Target 2027" keeps the blueprint

#### Scenario: Restricted status in the state

- **GIVEN** the governance status of "Cloud-Native Platform" is readable by the role `governance-reader` only
- **WHEN** Michael, without that role, reads "Target 2027"
- **THEN** the blueprint is named in the state `unknown`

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
