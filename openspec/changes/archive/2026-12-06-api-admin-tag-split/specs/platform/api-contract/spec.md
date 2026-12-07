## ADDED Requirements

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
