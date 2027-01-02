# repository/mandatory-connections Specification

## Purpose

What a missing mandatory connection means for entities: the marking as incomplete, and the checks of changes, batches and deletions.

## Requirements

### Requirement: Incomplete without a mandatory connection

The system SHALL treat an active entity without an active connection that fulfils a rule of its type or base types as incomplete: the details, the diagram and the message log (as error) SHALL name the missing connection. A subtype of the connection type and of the other end SHALL fulfil the rule. A rule SHALL NOT change or delete existing entities.

Trace: US-189 AC2, REQ-243 AC2, design D6

#### Scenario: New rule on existing entities

- **GIVEN** "SAP ERP" has no domain and "CRM" belongs to "Sales"
- **WHEN** "Belongs To → Domain" becomes mandatory for its type
- **THEN** no entity gets a new version, "SAP ERP" is marked with "Belongs To → Domain" and listed in the message log, and "CRM" is not

#### Scenario: Wrong direction or type

- **WHEN** "SAP ERP" is the target of a "Belongs To", or the source of one to an entity that is not a domain
- **THEN** it stays incomplete

#### Scenario: Connection added

- **WHEN** the connection to a domain is created
- **THEN** the creation is accepted and "SAP ERP" is no longer marked

### Requirement: Changes require the mandatory connection

The system SHALL reject the change of an entity that lacks a mandatory connection after the step with `MANDATORY_CONNECTION_MISSING` naming the connection, in the batch, the change of a single entity and the save of a diagram. A connection added in the same step SHALL count. An entity created on the canvas, by a content package, a restore or a go-live MAY be incomplete.

Trace: US-189 AC3, REQ-243 AC1, design D3

#### Scenario: Description of an incomplete entity

- **WHEN** Maria changes the description of "SAP ERP", which has no domain
- **THEN** the change is rejected with 422 naming "Belongs To → Domain" and nothing is written

#### Scenario: Together in a diagram

- **WHEN** a diagram save changes the description and draws the connection to "Sales"
- **THEN** both are saved

#### Scenario: New on the canvas

- **WHEN** a new application is saved on a diagram without a domain
- **THEN** it is created and its shape is marked as incomplete

### Requirement: Mandatory connections in the batch

An item of the batch whose entity lacks a mandatory connection after the batch SHALL be an error `MANDATORY_CONNECTION_MISSING`, and the entity SHALL NOT be written. A connection of the same batch SHALL count only when it is written. With `atomic=true` the error SHALL reject the whole batch. The dry run SHALL answer the same.

Trace: US-189 AC4, REQ-243 AC1, design D4

#### Scenario: With and without connection

- **WHEN** a batch holds "SAP ERP" with a connection to "Sales" and "CRM" without one
- **THEN** "SAP ERP" and its connection are created, and "CRM" is an error and not written

#### Scenario: Faulty connection

- **WHEN** the only connection of "SAP ERP" in the batch names an unknown target
- **THEN** the entity and the connection are errors and neither is written

#### Scenario: Entities that need each other

- **GIVEN** an application needs a domain and a domain needs an application
- **WHEN** a batch holds one of each and their connection
- **THEN** all three are created

#### Scenario: Atomic

- **WHEN** the batch with "CRM" is sent with `atomic=true`
- **THEN** it is rejected with 422 naming `entities[1]`, and nothing is written

### Requirement: The last mandatory connection stays

The system SHALL reject a deletion, with 422 `MANDATORY_CONNECTION_MISSING` naming the entity and the rule, when an entity that stays would lose its last connection that fulfils a rule, also when the connection goes with the entity at its other end or with a cleared parent. The preview of the deletion SHALL answer the same. A connection replaced in one save SHALL be accepted.

Trace: US-189 AC5, REQ-243 AC3, design D5

#### Scenario: One of two, then the last

- **GIVEN** "SAP ERP" belongs to "Sales" and "Finance"
- **WHEN** the first connection is deleted, and then the other
- **THEN** the first deletion is accepted and the second rejected

#### Scenario: Deleting the domain

- **WHEN** "Finance" is deleted while it is the only domain of "SAP ERP"
- **THEN** preview and deletion are rejected naming "SAP ERP" and the rule

#### Scenario: Deleting the application

- **WHEN** "SAP ERP" is deleted
- **THEN** it is deleted with its connections

#### Scenario: Retired by a solution

- **WHEN** a go-live retires "Finance"
- **THEN** the go-live succeeds and "SAP ERP" is marked as incomplete

### Requirement: Candidates of a mandatory connection

`searchEntities` with `mandatoryConnectionId` SHALL return the active entities that can fulfil the rule at the other end: of the type of the rule or its subtypes, and allowed by the connection type. With `match=exact` the name SHALL be equal ignoring case. An unknown rule, or a rule together with `metatypeId`, SHALL be answered with 422.

Trace: US-069 AC3, AC6, REQ-066 AC2, design D2

#### Scenario: Domains only

- **GIVEN** the rule "Belongs To → Domain" and "Subdomain" as subtype of "Domain"
- **WHEN** the candidates with "sal" are searched
- **THEN** the domain "Sales" and the subdomain "Sales Europe" are returned, and the application "Salesforce" is not

#### Scenario: Any type

- **GIVEN** a rule without a type at the other end
- **WHEN** the candidates are searched
- **THEN** only entities of types that the connection type allows there are returned

#### Scenario: Exact name

- **WHEN** "sales" is searched with `match=exact`
- **THEN** "Sales" is returned and "Sales Europe" is not

### Requirement: Add a missing connection in the properties panel

The details SHALL name the unfulfilled rules in `missingConnections`. The properties panel SHALL offer a holder of `entity:write` a search of the candidates and "Add connection" per missing rule, and SHALL write the connection at once. It SHALL offer nothing for a deleted entity and in the state of a solution.

Trace: US-069 AC3, REQ-243 AC2, design D6

#### Scenario: Complete an entity

- **GIVEN** "SAP ERP" lacks "Belongs To → Domain"
- **WHEN** Kurt chooses "Sales" and "Add connection" in the panel
- **THEN** the connection exists and the panel no longer marks the entity as incomplete

#### Scenario: Rejected

- **WHEN** the connection is rejected because "Sales" was deleted meanwhile
- **THEN** the panel shows the reason and the entity stays marked

#### Scenario: Reader

- **WHEN** a person without `entity:write` opens the panel
- **THEN** the missing connection is named without an input
