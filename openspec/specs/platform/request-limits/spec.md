# platform/request-limits Specification

## Purpose

Defines the limits that protect the instance against oversized or excessive requests, so that one principal cannot exhaust memory or database capacity for all users.

## Requirements

### Requirement: Size limit of request bodies

Every request body SHALL be limited before the request is processed: a body whose declared length exceeds the limit SHALL be rejected without being read, and a body without declared length SHALL be rejected as soon as it exceeds the limit. A rejected request SHALL be answered with 413 and the problem type `urn:oea:problem:request-too-large` and SHALL NOT change any state.

Trace: REQ-186, security re-review WS-02

#### Scenario: Oversized batch with declared length

- **WHEN** an enterprise architect sends an entity batch whose declared length is above 10 MB
- **THEN** the response is 413 with the problem type `urn:oea:problem:request-too-large` and no entity is written

#### Scenario: Oversized body without declared length

- **WHEN** a principal streams a catalog creation request without declared length that grows beyond 1 MB
- **THEN** the response is 413 with the problem type `urn:oea:problem:request-too-large` and no catalog is created

#### Scenario: Body within the limit

- **WHEN** an enterprise architect sends an entity batch of 500 entities below 10 MB
- **THEN** the batch is processed as before

### Requirement: Configurable limits

The limit SHALL be 1 MB by default and 10 MB for the entity batch, and each limit SHALL be configurable by the operator; the package import keeps its own limit and the problem type `urn:oea:problem:package-too-large`.

Trace: REQ-186, REQ-184

#### Scenario: Limit configured by the operator

- **WHEN** the operator lowers the default limit to 100 KB and a principal sends a 200 KB request body
- **THEN** the response is 413 with the problem type `urn:oea:problem:request-too-large`

#### Scenario: Oversized package

- **WHEN** a metamodel administrator uploads a package above the package limit
- **THEN** the response is 413 with the problem type `urn:oea:problem:package-too-large`

### Requirement: Authentication before the size check

The size check SHALL NOT disclose anything to unauthenticated callers: a request without a valid session or token SHALL be answered with 401 before the body size is evaluated.

Trace: REQ-186, REQ-187

#### Scenario: Oversized body without session

- **WHEN** a caller without session sends an entity batch above 10 MB
- **THEN** the response is 401

### Requirement: Per-principal rate limit

Every request of an authenticated principal SHALL count against a per-principal limit of 600 requests per minute. A request above the limit SHALL be answered with 429, the problem type `urn:oea:problem:too-many-requests` and a `Retry-After` header before its body is read, and SHALL NOT change any state. The limit of one principal SHALL NOT affect other principals.

Trace: REQ-186 AC1, security re-review WS-02, issue #74

#### Scenario: Principal above the limit

- **WHEN** an enterprise architect sends a 601st catalog query within one minute
- **THEN** the response is 429 with the problem type `urn:oea:problem:too-many-requests` and a `Retry-After` header with the seconds until the next request is accepted

#### Scenario: Other principals unaffected

- **WHEN** one enterprise architect is above the limit and a viewer queries a catalog
- **THEN** the viewer's query is answered with 200

#### Scenario: Requests accepted again after the waiting time

- **WHEN** a principal that was answered with 429 sends a request after the `Retry-After` seconds have elapsed
- **THEN** the request is processed

### Requirement: Rate limit of batch writes

Every entity batch request of a principal SHALL additionally count against a limit of 10 batch requests per minute; a batch request above this limit SHALL be answered like a request above the per-principal limit, without processing any item.

Trace: REQ-186 (batch write requests), issue #74

#### Scenario: Eleventh batch within a minute

- **WHEN** an enterprise architect sends an 11th entity batch within one minute
- **THEN** the response is 429 with the problem type `urn:oea:problem:too-many-requests` and `Retry-After`, and no entity of that batch is written

### Requirement: Configurable rate limits

The per-principal limit and the batch limit SHALL be configurable by the operator as requests per minute; each limit SHALL be at least 1.

Trace: REQ-186

#### Scenario: Limit lowered by the operator

- **WHEN** the operator sets the per-principal limit to 5 requests per minute and a principal sends a 6th request within one minute
- **THEN** the response is 429 with `Retry-After`

### Requirement: Reaching a rate limit is audited

When a principal reaches a rate limit, the audit trail SHALL receive one event `auth.throttled` with scope `principal`, the limit and the principal, at most once per principal, limit and minute; the rejected requests themselves SHALL NOT be audited individually.

Trace: REQ-175, REQ-186, issue #74

#### Scenario: Throttled principal in the audit trail

- **WHEN** an enterprise architect sends 650 requests within one minute
- **THEN** the audit trail contains exactly one event `auth.throttled` with scope `principal` for that principal and minute

### Requirement: Rate limit declared in the contract

Every implemented operation that requires authentication SHALL declare the 429 response in the contract.

Trace: REQ-186, ADR-013

#### Scenario: Contract check

- **WHEN** the contract check runs in CI
- **THEN** it fails if an implemented operation that requires authentication does not declare the 429 response

### Requirement: Statement time limit

Every statement the application sends to the database SHALL be cancelled after the configured limit, 60 seconds by default, unless a tighter limit applies, such as the catalog query time limit. The limit SHALL be configurable and SHALL NOT apply to the one-shot migration step.

Trace: REQ-186, SQL review 2026-11-06 finding L1, owner decision 2026-11-07

#### Scenario: Default limit on every connection

- **WHEN** the application opens a database connection
- **THEN** its `statement_timeout` is 60 seconds

#### Scenario: Configured limit

- **WHEN** the application starts with `oea.database.statement-timeout=30s`
- **THEN** every connection of the application has a `statement_timeout` of 30 seconds

#### Scenario: Migration step unaffected

- **WHEN** the migration step applies migrations
- **THEN** no statement limit of the application applies to it

### Requirement: Limits apply to the decoded path

The rate limit and the size limit of batch writes SHALL apply to every request whose decoded and normalized path is the batch path, whatever its percent-encoding. A request whose path decodes to another operation SHALL count under the limits of that operation.

Trace: REQ-186, security audit 2026-11 T-1, issue #263

#### Scenario: Percent-encoded batch path

- **WHEN** a principal sends batch writes to `/api/v1/entities/b%61tch` above the batch rate limit
- **THEN** the request above the limit is answered with 429, as for `/api/v1/entities/batch`

#### Scenario: Percent-encoded body above the batch size

- **WHEN** a batch write above the batch size limit is sent to `/api/v1/entities/b%61tch`
- **THEN** it is answered with 413, as for `/api/v1/entities/batch`

### Requirement: Rate limit of conformance exports

Every export of the conformance analysis by a principal SHALL additionally count against a limit of 10 exports per minute, configurable by the operator and at least 1. An export above the limit SHALL be answered like a request above the per-principal limit, with `auth.throttled` naming the limit `analysis-export`, and SHALL produce no file and no export event.

Trace: REQ-186, REQ-175, US-120 AC3, change us-120-technology-diversity design D5

#### Scenario: Eleventh export within a minute

- **WHEN** Kurt requests 10 exports within one minute, and then an 11th
- **THEN** the 10th is answered with 200, and the 11th with 429, the problem type `urn:oea:problem:too-many-requests` and `Retry-After`, without a `continuum.analysis-exported` event

#### Scenario: Other requests unaffected

- **WHEN** Kurt is above the export limit and lists the drift
- **THEN** the drift is answered with 200

### Requirement: Rate limit of catalog exports

Every CSV export of a catalog, in the client or the portal, SHALL additionally count against a limit of 10 exports per principal and minute, configurable and at least 1, on the decoded and normalized path. An export above it SHALL be answered like a request above the per-principal limit, with `auth.throttled` naming the limit `catalog-export`, and SHALL produce no file and no export event.

Trace: REQ-186, REQ-227

#### Scenario: Eleventh export within a minute

- **WHEN** Lukas exports catalogs 11 times within one minute, some of them through the portal
- **THEN** the first 10 are answered with a file, and the 11th with 429 and `Retry-After`, without a `catalog.exported` event

#### Scenario: Percent-encoded export path

- **WHEN** Lukas sends exports above the limit to `/api/v1/catalogs/{id}/%65xport`
- **THEN** the export above the limit is answered with 429, as for `/api/v1/catalogs/{id}/export`

#### Scenario: Invalid setting

- **WHEN** the operator sets the limit to 0
- **THEN** the backend does not start, and the message names the setting
