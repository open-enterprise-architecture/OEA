# continuum/sbb-governance Specification

## Purpose

The governance notices of solution building blocks: the notice "Product in use is prohibited – migration required" on entities that are an instance of a prohibited SBB (SCR-012, catalog marker, SCR-051), without leaking restricted values, and the warning for an SBB without ABB reference in the form "New building block", SCR-012 and SCR-034.

## Requirements

### Requirement: Prohibited notice in the entity details

An active entity that is the source of an active instance-of connection of the continuum model to an active entity with the prohibited governance status SHALL show "Product in use is prohibited – migration required" with these products, at most 20 named and their number, in SCR-012 and SCR-051, never on diagram shapes. The notice SHALL NOT block a write.

Trace: US-108 AC2, REQ-108 AC2, UC-17 step "prohibited", owner decision 2026-12-10

#### Scenario: Entity using a prohibited product

- **GIVEN** the application component "HR Portal" is connected to the SBB "Oracle 11g" by "Instance Of"
- **WHEN** Kurt sets the governance status of "Oracle 11g" to `prohibited`, and Michael opens the details of "HR Portal"
- **THEN** the tab "Overview" shows "Product in use is prohibited – migration required" naming "Oracle 11g"

#### Scenario: Notice in the portal

- **GIVEN** "HR Portal" is an instance of the prohibited SBB "Oracle 11g"
- **WHEN** a portal reader opens "HR Portal" in the web portal
- **THEN** the entity view shows "Product in use is prohibited – migration required" naming "Oracle 11g"

#### Scenario: Status changed back

- **GIVEN** "HR Portal" shows the notice for "Oracle 11g"
- **WHEN** Kurt sets the governance status of "Oracle 11g" to `deprecated`
- **THEN** the details of "HR Portal" show no notice

#### Scenario: Instance-of connection deleted

- **GIVEN** "HR Portal" is an instance of the prohibited SBB "Oracle 11g"
- **WHEN** the connection "HR Portal instance of Oracle 11g" is deleted
- **THEN** the details of "HR Portal" show no notice

#### Scenario: Products beyond 20

- **GIVEN** one entity is an instance of 20 prohibited SBBs and another of 21
- **WHEN** Michael opens the details of both
- **THEN** the first names 20 products with the number 20, and the second names 20 with the number 21

#### Scenario: Continuum model part unset

- **GIVEN** the prohibited value of the continuum model is unset
- **WHEN** Michael opens the details of "HR Portal"
- **THEN** no notice is shown

#### Scenario: No notice on diagram shapes

- **WHEN** Michael opens a diagram that shows "HR Portal"
- **THEN** its shape carries no notice

#### Scenario: Write not blocked

- **WHEN** Kurt renames "HR Portal" while it uses the prohibited SBB "Oracle 11g"
- **THEN** the change is stored

### Requirement: Prohibited marker in catalogs

A catalog row whose entity uses a prohibited product SHALL carry `prohibitedProductInUse` and show a marker with the text of the notice, in the catalogs of the work area and of the web portal, under the same rules as the notice.

Trace: US-108 AC2, REQ-108 AC2, owner decision 2026-12-10

#### Scenario: Marker in the catalog

- **GIVEN** "HR Portal" is an instance of the prohibited SBB "Oracle 11g", and "CRM" of the approved SBB "PostgreSQL"
- **WHEN** Michael opens the catalog of application components
- **THEN** the row of "HR Portal" shows the marker "Product in use is prohibited – migration required", and the row of "CRM" does not

#### Scenario: Marker in the portal catalog

- **WHEN** a portal reader opens the shared catalog of application components in the web portal
- **THEN** the row of "HR Portal" shows the marker

### Requirement: Notice under read restrictions

The notice and the marker SHALL count a product only when the reader may read its governance status without an override role, and never a deleted product or a deleted connection. A status read through an override role SHALL NOT count and SHALL NOT be audited; the number SHALL count only the products that are shown.

Trace: REQ-160, REQ-127, REQ-128, US-108 AC2

#### Scenario: Restricted governance status

- **GIVEN** "SBB Governance Status" is readable by the role `enterprise-architect` only, and "HR Portal" is an instance of the prohibited SBB "Oracle 11g"
- **WHEN** a viewer without that role opens the details of "HR Portal" and the catalog of application components
- **THEN** neither shows a notice or a marker, and a holder of `enterprise-architect` sees both

#### Scenario: Override role

- **WHEN** a holder of an override role, without `enterprise-architect`, opens the details of "HR Portal"
- **THEN** no notice is shown, and no `property-override-access` event is written for the governance status of "Oracle 11g"

#### Scenario: Partly restricted products

- **GIVEN** "HR Portal" is an instance of the prohibited SBBs "Oracle 11g" and "Sybase 15", and the viewer may read the status of "Sybase 15" only
- **WHEN** the viewer opens the details of "HR Portal"
- **THEN** the notice names "Sybase 15" only, with the number 1

#### Scenario: Deleted product

- **GIVEN** "HR Portal" is an instance of the prohibited SBB "Oracle 11g"
- **WHEN** "Oracle 11g" is deleted, and Kurt, holding `entity:restore`, opens the details of "HR Portal"
- **THEN** no notice is shown, and "Oracle 11g" is not named

### Requirement: Warning for an SBB without ABB reference

An active SBB of the continuum model, or a subtype, that is the source of no active implements connection to an active entity SHALL show "SBB without ABB reference is only a product catalog entry" permanently in SCR-012 and as a marker on its card in SCR-034, while the SBB and implements parts are set. Saving SHALL NOT be blocked.

Trace: US-108 AC3, REQ-108 AC3, UC-17 E3, owner decision 2026-12-11

#### Scenario: SBB without ABB in the details

- **GIVEN** Kurt created the SBB "Legacy FTP Server" without implemented ABB
- **WHEN** Michael opens its details
- **THEN** the tab "Overview" shows "SBB without ABB reference is only a product catalog entry"

#### Scenario: ABB reference added later

- **GIVEN** the SBB "Legacy FTP Server" shows the warning
- **WHEN** Kurt connects it to the ABB "File Transfer" by "Implements"
- **THEN** its details and its card show no warning

#### Scenario: ABB reference deleted

- **GIVEN** the SBB "Keycloak" implements only "Enterprise IAM"
- **WHEN** "Enterprise IAM" is deleted
- **THEN** the details of "Keycloak" show the warning

#### Scenario: Not an SBB

- **WHEN** Michael opens the details of the ABB "Identity Provider", which no SBB implements
- **THEN** no warning is shown

#### Scenario: Implements part unset

- **GIVEN** the implements part of the continuum model is unset
- **WHEN** Michael opens the details of the SBB "Legacy FTP Server"
- **THEN** no warning is shown
