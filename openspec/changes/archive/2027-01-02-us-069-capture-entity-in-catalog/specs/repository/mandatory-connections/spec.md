## ADDED Requirements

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
