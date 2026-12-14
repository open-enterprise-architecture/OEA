# continuum/trm-deviation Specification

## Purpose

Defines the notice and catalog marker "Deviation from TRM standard" for entities that are classified in a TRM category and use a product that is neither its preferred standard nor an accepted alternative.

## Requirements

### Requirement: Deviation notice in the entity details

An active entity classified in an active category with a preferred standard or an accepted alternative SHALL deviate there when it is an instance of an active SBB that is neither of them. SCR-012 and SCR-051 SHALL show "Deviation from TRM standard" with these categories, at most 20 named and their number, never on diagram shapes and never blocking a write.

Trace: US-116 AC1, REQ-116 AC1 (realigned), UC-19 step 10, owner decision 2026-12-14

#### Scenario: Instance of a product not listed

- **GIVEN** "Database Management" has the preferred standard "PostgreSQL 17", and "HR Portal" is classified in it and an instance of "MongoDB 7"
- **WHEN** Michael opens the details of "HR Portal"
- **THEN** the tab "Overview" shows "Deviation from TRM standard" naming "Database Management"

#### Scenario: Deprecated option deviates

- **WHEN** "HR Portal" is an instance of "Oracle 11g", a deprecated option of "Database Management"
- **THEN** the details of "HR Portal" show the deviation notice

#### Scenario: Preferred standard and accepted alternative conform

- **GIVEN** "MySQL 8" is an accepted alternative of "Database Management"
- **WHEN** "HR Portal" is an instance of "PostgreSQL 17", and "CRM", also classified in the category, an instance of "MySQL 8"
- **THEN** neither shows a deviation notice

#### Scenario: Preferred standard set later

- **GIVEN** "HR Portal" is classified in "Database Management", which has no assignment, and an instance of "MongoDB 7"
- **WHEN** Kurt sets the preferred standard "PostgreSQL 17" of "Database Management"
- **THEN** "HR Portal" shows the deviation notice, which it did not before

#### Scenario: Category with deprecated options only

- **GIVEN** "Messaging" has only the deprecated option "ActiveMQ 5", and "Order Service" is classified in it and an instance of "ActiveMQ 5"
- **WHEN** Michael opens the details of "Order Service"
- **THEN** no deviation notice is shown

#### Scenario: Classification or instance deleted

- **GIVEN** "HR Portal" shows the deviation for "Database Management"
- **WHEN** the "Classified In" connection is deleted, or the "Instance Of" connection to "MongoDB 7"
- **THEN** the notice disappears

#### Scenario: Categories beyond 20

- **GIVEN** one entity deviates in 20 categories and another in 21
- **WHEN** Michael opens the details of both
- **THEN** the first names 20 categories with the number 20, and the second names 20 with the number 21

#### Scenario: Notice in the portal

- **WHEN** a portal reader opens "HR Portal" in the web portal
- **THEN** the entity view shows "Deviation from TRM standard" naming "Database Management"

#### Scenario: Parts unset

- **GIVEN** the classified-in part of the continuum model is unset
- **WHEN** Michael opens the details of "HR Portal"
- **THEN** no deviation notice is shown

#### Scenario: No notice on diagram shapes and no block

- **WHEN** Michael opens a diagram that shows "HR Portal", and Kurt renames "HR Portal"
- **THEN** its shape carries no notice, and the rename is stored

### Requirement: Deviation marker in catalogs

A catalog row whose entity deviates from the TRM standard SHALL carry `trmDeviation` and show a marker with the text of the notice, in the catalogs of the work area and the web portal and in dashboard tables, under the same rule; join result rows and connections SHALL carry `false`.

Trace: US-116 AC1, REQ-116 AC1, owner decision 2026-12-14

#### Scenario: Marker in the catalog

- **GIVEN** "HR Portal" deviates in "Database Management", and "CRM" is an instance of the preferred standard
- **WHEN** Michael opens the catalog of application components
- **THEN** the row of "HR Portal" shows the marker "Deviation from TRM standard", and the row of "CRM" does not

#### Scenario: Marker in the portal catalog

- **WHEN** a portal reader opens the shared catalog of application components
- **THEN** the row of "HR Portal" shows the marker

### Requirement: Deviation for every reader

The deviation SHALL depend on active entities and connections only, not on property values; it SHALL be the same for every reader with the read permission and write no audit event.

Trace: REQ-160, REQ-127, US-116 AC1

#### Scenario: Restricted governance status

- **GIVEN** "SBB Governance Status" is readable by the role `enterprise-architect` only
- **WHEN** a viewer without that role opens the details of "HR Portal"
- **THEN** the deviation notice names "Database Management", and no `property-override-access` event is written

#### Scenario: Deleted product

- **WHEN** "MongoDB 7" is deleted
- **THEN** "HR Portal" shows no deviation for it
