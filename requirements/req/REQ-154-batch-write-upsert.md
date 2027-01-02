---
id: REQ-154
title: Batch Write for Entities and Connections
type: functional
priority: should
status: proposed
version: 0.5.0
created: 2026-06-29
last_updated: 2027-01-02
author: requirements-engineer
references:
  use_cases:
    - UC-22
  adrs:
    - ADR-026
    - ADR-033
supersedes: []
superseded_by: []
---

# REQ-154: Batch Write for Entities and Connections

## Statement

The system **MUST** provide an endpoint that creates or updates up to 500 entities and 500 connections in a single HTTP request with a configurable upsert strategy, and **MUST** support a `dryRun` mode that performs all validations without persisting.

## Rationale

Code scanners and import tools analyze entire repositories or CMDB snapshots and produce many objects at once. Individual HTTP requests per object are inefficient (high latency, many connections) and error-prone (partial failure without atomicity).

## Context

`POST /api/v1/entities/batch`. Strategies: upsert (default), create-only, skip-existing. Atomicity optional (atomic: true/false). (ADR-026)

Security review SEC-04, SEC-13, SEC-23 (2026-10-13): the limit of 500 entities and 500 connections per request is the single maximum batch size for all batch endpoints (REQ-147, REQ-186); batch writes are subject to per-service-account rate limits (REQ-186), property write protection (REQ-162), `external_id` namespace ownership (REQ-177) and the scoping-connection permission (REQ-161); the audit `agent_id` is taken from the authenticated `client_id`, never from a request header (REQ-174). ADR-033 §7 (partially superseding ADR-026 §7): the `X-Agent-Id` header is stored, if present, only in the informational audit field `agent_label` (untrusted, truncated to 100 characters, control characters removed) and is never used for filtering, authorization or attribution; JWT claims other than the client identity are ignored. Audit records of a batch are inserted immediately before commit to keep the hash-chain lock short (ADR-033 §5).

## Type-Specific Fields

**Inputs**:

- BatchWriteRequest (entities[], connections[], strategy, atomic)
- `?dryRun=true` query parameter

**Processing**:

- For each entity: validation, then create/update/skip according to the strategy
- Connections: processed after entities (referential integrity)
- With `atomic=true`: one error → rollback of all changes
- With `dryRun=true`: no persisting; status, errors and warnings per item, `valid` for the whole batch

**Outputs**:

- BatchWriteResponse (summary, items[]) with status per item

**Error Cases**:

- `atomic=true` + at least one error → 422; all rolled back
- `atomic=false` + partial errors → 200 with errors in items[]
- More than 500 entities or more than 500 connections → 422; no item processed
- Item changes a property the service account may not write → item status `error` (or 422 and full rollback with `atomic=true`); property unchanged

## Acceptance Criteria

**AC1**:

- Given: 100 entities in the batch, 5 with a mandatory property violation, `atomic=false`
- When: POST /api/v1/entities/batch
- Then: 200 OK; summary.created=95, summary.errors=5; faulty items with status=error

**AC2**:

- Given: 100 entities, `dryRun=true`
- When: POST /api/v1/entities/batch?dryRun=true
- Then: 200; no entity in DB and no audit event; the response shows per item what would be created, updated, skipped or rejected, and `valid`

**AC3**:

- Given: batch with a connection whose `sourceExternalId` does not exist
- When: POST /api/v1/entities/batch (entities + connections in the same request)
- Then: entities created first; connection then resolved (sourceExternalId from this batch)

**AC4**:

- Given: a batch with 501 entities
- When: POST /api/v1/entities/batch
- Then: 422; no item processed

**AC5**:

- Given: a service account request with header `X-Agent-Id: human-ui`
- When: the batch is persisted
- Then: the audit `agent_id` equals the authenticated `client_id`; the header value is stored only in the informational field `agent_label`

**AC6** (Strategies):

- When: an external ID exists already
- Then: `upsert` updates the entity, `create-only` reports an error, `skip-existing` leaves it unchanged; a repeated identical upsert is reported as unchanged

**AC7** (Duplicate in one batch):

- When: the same external ID occurs twice in a batch
- Then: the second occurrence is an error

**AC8** (Blocked entity):

- When: a batch updates an entity with an open issue of a solution
- Then: this item fails with `OPEN_ISSUES`; with `atomic=true` nothing is written

**AC9** (Protected value):

- When: a batch names a property the caller may not write, or a connection of a scoping type without `visibility-scope:assign`
- Then: the whole batch is rejected with 403, and the denial is audited

## Verification Method

- [ ] Method: test (automated)
- [ ] Test setup: integration test; 100-item batch with error scenarios
- [ ] Pass criterion: correct summary counts; dryRun does not write
- [ ] Integrated in CI: yes

## Dependencies

- **Prerequisites**: REQ-153 (external_id + upsert), REQ-149 (validation), REQ-162 (write protection), REQ-174 (audit actor identity), REQ-177 (external_id ownership), REQ-186 (rate limits and quotas)
- **Consequences**: US-141

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-29 | requirements-engineer | Initial draft from ADR-026 |
| 0.2.0 | 2026-10-13 | requirements-engineer | Security review SEC-04/13/23: 500 as single max batch size (AC4); write protection; `agent_id` from authenticated client only (AC5) |
| 0.3.0 | 2026-10-13 | requirements-engineer | ADR-033 §7: `agent_id` = `client_id`; `X-Agent-Id` only informational as `agent_label` (Context, AC5) |
| 0.4.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `repository` added |
| 0.5.0 | 2027-01-02 | Change us-141-batch-dry-run | AC2 stated more precisely and implemented |
