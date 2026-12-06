# platform/api-contract Specification

## Purpose

Defines how the published API contract states the implementation status of its operations and how the instance answers operations that the contract describes but the release does not implement yet.

## Requirements

### Requirement: Implementation status in the contract

Every operation of the contract that the release does not implement SHALL be marked as planned, and every operation the release implements SHALL NOT be marked; an instance whose implemented operations and planned markers disagree SHALL NOT start.

Trace: REQ-158, retrospective A1

#### Scenario: Planned marker matches the implementation

- **WHEN** the instance starts with a contract in which every unimplemented operation is marked as planned and no implemented operation is
- **THEN** the instance starts

#### Scenario: Implemented operation still marked as planned

- **WHEN** the instance starts with a contract that marks an implemented operation as planned
- **THEN** the instance does not start and names the operation

#### Scenario: Unimplemented operation without planned marker

- **WHEN** the instance starts with a contract in which an unimplemented operation is not marked as planned
- **THEN** the instance does not start and names the operation

### Requirement: Answer of planned operations

A planned operation SHALL be authenticated and authorized like an implemented one, and a request that passes both SHALL be answered with 501 and the problem type `urn:oea:problem:not-implemented` without changing any state.

Trace: REQ-187, REQ-158, retrospective A1

#### Scenario: Authorized call of a planned operation

- **WHEN** a principal with the permission declared by a planned operation calls it
- **THEN** the response is 501 with the problem type `urn:oea:problem:not-implemented`

#### Scenario: Planned operation without session

- **WHEN** a caller without session calls a planned operation that is not public
- **THEN** the response is 401

#### Scenario: Planned operation without permission

- **WHEN** a principal without the permission declared by a planned operation calls it
- **THEN** the response is 403

### Requirement: Implementation status of the security schemes

Every security scheme of the contract that the release does not accept SHALL be marked as planned, and every scheme the release accepts SHALL NOT be marked; an instance whose accepted schemes and planned markers disagree SHALL NOT start. A request that presents only the credentials of a planned scheme SHALL be answered like an unauthenticated request.

Trace: REQ-158, REQ-176; API-1 of the architecture review 2026-11

#### Scenario: Markers match the accepted schemes

- **WHEN** the instance starts with a contract in which only the session cookie scheme is unmarked and the bearer, client-credentials and basic schemes are marked as planned
- **THEN** the instance starts

#### Scenario: Accepted scheme marked as planned

- **WHEN** the instance starts with a contract that marks the session cookie scheme as planned
- **THEN** the instance does not start and names the scheme

#### Scenario: Planned scheme without marker

- **WHEN** the instance starts with a contract in which the bearer scheme is not marked as planned
- **THEN** the instance does not start and names the scheme

#### Scenario: Credentials of a planned scheme

- **WHEN** a request to an operation that requires authentication carries only `Authorization: Bearer <token>` and no session cookie
- **THEN** it is answered with 401 like an unauthenticated request

#### Scenario: Contract check in CI

- **WHEN** a security scheme carries an `x-oea-status` other than `planned`
- **THEN** the contract check fails and names the scheme

### Requirement: One domain tag per operation

Every operation of the contract SHALL carry exactly one tag, declared in the tag list of the contract, and every declared tag SHALL name a business domain and have at least one operation; the tag `Admin` SHALL NOT exist. A contract that violates this SHALL fail the convention check. Changing the tag of an operation SHALL NOT change its path, operationId, schemas, authorization or answer.

Trace: REQ-158, REQ-196 AC3, ADR-013

#### Scenario: Operation with one declared tag

- **WHEN** the convention check runs on a contract whose operations each carry one tag declared in its tag list
- **THEN** the check passes

#### Scenario: Operation without tag or with two tags

- **WHEN** the convention check runs on a contract with an operation that carries no tag, or two tags
- **THEN** the check fails and names the operation

#### Scenario: Undeclared or unused tag

- **WHEN** the convention check runs on a contract with an operation whose tag is not in the tag list, or with a declared tag that no operation carries
- **THEN** the check fails and names the tag

#### Scenario: Administration operations grouped by domain

- **WHEN** the manual is built from the contract
- **THEN** the API reference lists the implemented service-account operations on the page *Service Accounts* and the visibility operations on the page *Visibility*, and has no page *Admin*

#### Scenario: Moved operation answers as before

- **WHEN** a principal with `service-account:manage` lists the service accounts, and a principal without it tries to
- **THEN** the first gets 200 with the accounts and the second 403, as before the split
