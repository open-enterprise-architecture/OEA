# continuum/technology-diversity Specification

## Purpose

The technology diversity of the conformance analysis (UC-20 section 3, US-120 AC1, AC2): per TRM category the distinct SBBs in use over its subtree, the preferred standard and the classified entities, the marker "Standardization potential" on leaf categories, the missing standards, the category detail and the section "Technology diversity" on SCR-036.

## Requirements

### Requirement: Diversity per TRM category

`getContinuumDiversity` SHALL list per TRM category, in the scope of the coverage analysis, the distinct active SBBs used by entities classified in it or a subcategory, the classified entities and the preferred standard. Only a leaf category SHALL show "Standardization potential", at 2 or more SBBs; a parent SHALL show its totals without it.

Trace: US-120 AC1, REQ-120 AC1, UC-20 section 3, A4, owner decision 2026-12-16

#### Scenario: Standardization potential

- **GIVEN** "Container Orchestration" has 3 classified entities that are instances of "EKS", "AKS" and "On-prem Kubernetes"
- **WHEN** Kurt opens the technology diversity
- **THEN** "Container Orchestration" shows 3 SBBs in use and "Standardization potential"

#### Scenario: Boundary of the potential

- **GIVEN** the leaf categories "Messaging" has entities using 1 distinct SBB, and "Databases" entities using 2
- **WHEN** Kurt opens the technology diversity
- **THEN** "Messaging" has no potential, and "Databases" has it

#### Scenario: Subcategories count

- **GIVEN** "Data Management" has the subcategories "Relational" with an instance of "PostgreSQL" and "Document" with an instance of "MongoDB"
- **WHEN** Kurt opens the technology diversity
- **THEN** "Data Management" shows 2 SBBs in use and 2 classified entities, and each subcategory 1

#### Scenario: Parent without badge

- **GIVEN** "Data Management" has the leaf subcategories "Relational" with an instance of "PostgreSQL" and "Document" with an instance of "MongoDB"
- **WHEN** Kurt opens the technology diversity
- **THEN** "Data Management" shows 2 SBBs in use without "Standardization potential", is not counted with potential and is not in the view `potential`

#### Scenario: Same SBB counted once

- **GIVEN** two entities classified in "Relational" are both instances of "PostgreSQL"
- **WHEN** Kurt opens the technology diversity
- **THEN** "Relational" shows 1 SBB in use and 2 classified entities

#### Scenario: Deleted connection

- **GIVEN** the instance-of connection of the only "MongoDB" user is deleted
- **WHEN** Kurt opens the technology diversity
- **THEN** "MongoDB" is no longer counted

#### Scenario: Retired in the scope

- **GIVEN** the active solution "Mongo Exit" of "Target 2027" retires the only entity using "MongoDB"
- **WHEN** Kurt filters the diversity by "Target 2027"
- **THEN** "MongoDB" is not counted, and without the filter it is

### Requirement: Missing standards

The diversity SHALL list the categories without an active preferred standard as "Missing standards". The view SHALL show by default those with at least one classified entity in the subtree, and with `missingStandards=all` all of them; the summary SHALL count both.

Trace: US-120 AC2, REQ-120 AC2, UC-20 section 3, owner decision 2026-12-16

#### Scenario: Only categories in use

- **GIVEN** "Messaging" has no preferred standard and 2 classified entities, and "Graphics" has no preferred standard and none
- **WHEN** Kurt opens "Missing standards"
- **THEN** "Messaging" is listed and "Graphics" is not, and the counts read 1 in use and 2 in total

#### Scenario: All categories

- **WHEN** Kurt selects "All" for "Missing standards"
- **THEN** "Messaging" and "Graphics" are both listed

#### Scenario: Standard set

- **WHEN** Kurt sets "RabbitMQ" as preferred standard of "Messaging"
- **THEN** "Messaging" is no longer a missing standard

### Requirement: Category detail grouped by SBB

`getContinuumDiversityDetail` SHALL list the SBBs in use in the subtree of a category, at most 50 with the count, each with its role in the category (preferred, accepted, deprecated, not listed), its governance status readable without an override role and its entities, at most 200 with the count, and the classified entities without product. An unknown, non-category or retired ID SHALL answer 404.

Trace: UC-20 A3, US-120, REQ-120

#### Scenario: Entities grouped by SBB

- **GIVEN** in "Container Orchestration" 2 entities use "On-prem Kubernetes" and 1 uses "EKS", the preferred standard
- **WHEN** Kurt opens the detail of "Container Orchestration"
- **THEN** "On-prem Kubernetes" is shown as not listed with 2 entities, followed by "EKS" as preferred with 1 entity

#### Scenario: Entity limit per SBB

- **WHEN** 200 entities use one SBB of the category, and then 201
- **THEN** the detail lists 200 with the count 200, and then 200 with the count 201

#### Scenario: SBB limit

- **WHEN** 50 SBBs are in use in the category, and then 51
- **THEN** the detail lists 50 with the count 50, and then 50 with the count 51

#### Scenario: Restricted governance status

- **GIVEN** Michael reads the governance status of "EKS" only through an override role
- **WHEN** Michael opens the detail of "Container Orchestration"
- **THEN** "EKS" is listed with its status restricted, and no `property-override-access` event is written

#### Scenario: Not a category

- **WHEN** Kurt requests the detail of an application component
- **THEN** the answer is 404

### Requirement: Diversity filters, limits and access

The diversity SHALL filter by view (all, potential, missing standards) and a category name part of 0–100 characters, list at most 5000 categories of the view in tree order with `truncated`, keep the summary over all categories, and name unset TRM parts in `missingParts`. It SHALL need `entity:read`, write and audit nothing and stay out of the web portal; invalid parameters SHALL answer 400.

Trace: US-120, REQ-120, UC-20 BR-01, A4

#### Scenario: Name limit

- **WHEN** Kurt filters by a name part of 100 and of 101 characters
- **THEN** the first is answered with 200 and the second with 400

#### Scenario: View value

- **WHEN** Kurt requests the view `potential` and the view `hotspots`
- **THEN** the first is answered with 200 and the second with 400

#### Scenario: Summary independent of the view

- **GIVEN** 3 of 10 categories are leaf categories with standardization potential
- **WHEN** Kurt requests the view `potential` with the name part "Data"
- **THEN** the summary still counts 10 categories and 3 with potential

#### Scenario: Category limit

- **WHEN** the TRM holds 5000 categories, and then 5001
- **THEN** the diversity lists 5000 with `truncated` false, and then 5000 with `truncated` true

#### Scenario: Parts unset

- **GIVEN** the continuum model has `classifiedIn` unset
- **WHEN** Kurt opens the technology diversity
- **THEN** no category is listed, and `missingParts` names `classifiedIn`

#### Scenario: Without entity:read

- **WHEN** a person with only `portal:read` requests the diversity
- **THEN** the answer is 403

### Requirement: Section "Technology diversity" on SCR-036

SCR-036 SHALL show the section "Technology diversity" with the counts of potential and missing standards as filters, the categories as an indented table with SBBs in use, preferred standard, classified entities and the amber badge "Standardization potential" on leaf categories, the select "Missing standards" (In use or All), and the category detail with links to the entities.

Trace: US-120 AC1, AC2, UC-20 section 3, A3

#### Scenario: Potential highlighted

- **WHEN** Kurt opens "Conformance analysis" with the leaf category "Container Orchestration" using 3 SBBs
- **THEN** its row shows the badge "Standardization potential"

#### Scenario: Detail with links

- **WHEN** Kurt opens "Container Orchestration" and chooses an entity
- **THEN** the details of that entity open

#### Scenario: Empty TRM

- **GIVEN** no TRM category exists
- **WHEN** Kurt opens "Conformance analysis"
- **THEN** the section shows "No TRM categories yet. Configure them in the Technical Reference Model." with a link to the TRM
