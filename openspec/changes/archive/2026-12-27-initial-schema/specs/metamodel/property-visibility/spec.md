## MODIFIED Requirements

### Requirement: Visibility modes of a property definition

Every property definition SHALL have the visibility mode `public` (the default), `role-restricted` or `connection-scoped`. `role-restricted` SHALL need at least one read role, and every write role SHALL be a read role. `connection-scoped` SHALL need a connection metatype as scoping type. The fields of other modes SHALL stay empty, and roles SHALL be existing authorization roles.

Trace: US-124 AC1–AC4, REQ-124

#### Scenario: New property is public

- **WHEN** a metamodel administrator creates a property definition
- **THEN** its visibility mode is `public` with no roles and no scoping type

#### Scenario: Role-restricted without read role

- **WHEN** a security administrator sets `investmentCost` to `role-restricted` without a read role
- **THEN** the change is rejected with 422 naming `readRoles`, and the property stays `public`

#### Scenario: Write role that is no read role

- **WHEN** a security administrator sets read roles `enterprise-architect` and write roles `metamodel-admin`
- **THEN** the change is rejected with 422 naming `writeRoles`

#### Scenario: Connection-scoped without connection metatype

- **WHEN** a security administrator sets `securityClassification` to `connection-scoped` with the element metatype `Application` as scoping type, or with none
- **THEN** the change is rejected with 422 naming `scopingConnectionType`

#### Scenario: Existing properties

- **WHEN** the visibility of the properties of an instance is read before anybody changed it
- **THEN** every property is `public`
