# ADR-052: Optimistic Locking on Shared Mutable Resources

**Status**: accepted
**Date**: 2026-12-06
**Deciders**: [Lukas Mathis – Repository Owner](../MAINTAINERS.md)
**Consulted**: Solution Architect
**Informed**: all contributors
**Refines**: the section "Optimistic Locking" of [ADR-016](./ADR-016-persistence-strategy.md) for writes of single resources over the REST API ([ADR-013](./ADR-013-api-style.md))

## Context and Problem

ADR-016 decided optimistic locking with a version column, the expected version in the request body and 409 on a mismatch. The implementation took two other shapes:

- **Metamodel (2026-11-04, change `scr-030-metamodel-configuration`):** a version per metatype, property definition and category, `ETag` on the reads and an optional `If-Match` on 14 writes; a write without the header proceeds (owner decision 2026-11-04).
- **Everything added since:** diagrams, dashboards, documentation, organization and lineage model, layers, viewpoints, entity restore, parent and deletion require `If-Match` (428 without, 412 `stale-version` when stale).

The [architecture review 2026-11](../docs/reviews/architecture-2026-11.md) (finding API-2, issue [#257](https://github.com/open-enterprise-architecture/OEA/issues/257)) found that 30 implemented `PUT`, `PATCH` and `DELETE` operations on shared resources have no protection at all: plateaus, solution deltas, the configuration of catalogs, the navigation tree and most administration settings. Several architects edit these resources at the same time; the last save silently overwrites the others. Every new resource decides anew whether and how it is locked.

## Decision Drivers

- **No lost update** on a resource that several people change (UC-04 A5, REQ-032)
- **One rule** that a contract check can enforce, instead of a decision per resource
- **One behaviour** for API clients and the frontend: the same header, status codes and problem types everywhere
- **HTTP semantics:** conditional requests (`ETag`, `If-Match`, 412, RFC 9110) and 428 Precondition Required (RFC 6585) are understood by generic clients and proxies
- **Effort:** reuse of the implementation that already exists for diagrams, dashboards and documentation
- **Scripting:** API clients should not need more than one extra header per write

## Considered Options

### Option 1: Required If-Match on every write of a shared mutable resource

Every `PUT`, `PATCH` and `DELETE` outside the own resources (`/me/*`), and every `POST` that changes a versioned resource, requires `If-Match: "<version>"`; 428 without, 412 `stale-version` when stale.

- **Pro**: no write can overwrite a change it has not seen; a client that forgets the header fails at once instead of overwriting silently
- **Pro**: mechanically checkable on the contract (method and path)
- **Pro**: the shape already used by most required operations; one implementation for all
- **Con**: breaking for scripts that write without the header (428)
- **Con**: every resource needs a version, also rarely edited singleton settings; more 412 in the UI for non-overlapping edits of the same resource

### Option 2: Optional If-Match everywhere

As the metamodel since 2026-11-04: a write with a stale `If-Match` gets 412, a write without the header proceeds.

- **Pro**: not breaking; scripts keep working
- **Con**: protection only for clients that opt in; a forgotten header in the frontend or a script overwrites silently, and nothing detects it
- **Con**: a contract check can only verify that the header is offered, not that it protects

### Option 3: Decision per resource

Require `If-Match` where concurrent editing is likely (solution deltas, shared catalogs, the navigation tree), leave it out elsewhere (personal catalogs, singleton settings), as the review suggested.

- **Pro**: fewer versions and fewer 412 on resources that rarely conflict
- **Con**: "likely" is a judgement per resource; the next resource repeats the discussion, and the contract check needs an allowlist that only grows
- **Con**: a personal catalog edited in two tabs, or a policy changed by two administrators, still loses updates

### Option 4: Version in the request body (ADR-016 as written)

The client sends `version` in the body; a mismatch gives 409.

- **Pro**: no headers; works for batch writes of several resources
- **Con**: `DELETE` has no body; 409 mixes stale versions with domain conflicts
- **Con**: differs from the 41 required and 14 optional `If-Match` operations that exist; a second mechanism to maintain

## Decision

We choose **Option 1: Required If-Match on every write of a shared mutable resource** (owner decision 2026-12-06, replacing the owner decision of 2026-11-04 that a metamodel write proceeds without `If-Match`).

**Rule:**

- Every implemented `PUT`, `PATCH` and `DELETE` whose path does not start with `/me/` requires `If-Match` and declares 412 and 428. Catalogs need it whether shared or personal.
- A `POST` that changes a resource that carries a version (an action such as a go-live, or the addition of a part stored inside the resource) requires the `If-Match` of that resource. A `POST` that creates an independent resource does not.
- Every versioned resource returns `version` (integer from 1) in its representation and, where a response represents exactly that resource, the `ETag` `"<version>"`. Every change raises the version by one, side effects included.
- `If-Match` is accepted only as one strong `ETag` `"<n>"` with 1 ≤ n ≤ 2 147 483 647. A missing or empty header gives 428 `urn:oea:problem:precondition-required`; any other value, `*` included, gives 412 `urn:oea:problem:stale-version` with the extension `currentVersion`.
- Authentication and authorization are checked before the version, so that the current version never reaches a caller without access. A rejected write changes nothing and is not audited.
- `scripts/check_openapi_conventions.py` enforces the rule on every implemented operation; the optional `If-Match` parameter no longer exists.

Writes of several resources in one request keep the versions in the body (the entity versions of the diagram save, 409 `entity-version-conflict`), as ADR-016 describes.

**Rationale**: only a required header protects against the client that forgets it, and only a rule without exceptions per resource can be checked on the contract. The shape exists already for most required operations, so the remaining resources follow it instead of introducing a second mechanism.

## Consequences

### Positive Consequences

- No silent lost update on any shared resource, in the frontend or through the API
- The contract check rejects a new write operation without `If-Match`; the question does not come up again per resource
- One parser, one pair of problem types and one conflict notice in the frontend

### Negative Consequences / Trade-offs

- **Breaking for API clients:** scripts that write without `If-Match` get 428 and must read the version first; the manual shows the round trip
- **More 412** for edits of different parts of one resource (two views of one catalog, two sections of one settings page with one version); mitigated by separate versions where a resource has independent parts
- **Schema work:** version columns on every versioned table and on singleton settings rows, also for resources that rarely change
- `*` is rejected although RFC 9110 lets it match any current representation; a client cannot write "whatever the current state is" and must read first

## References

**Related ADRs**: [ADR-013](./ADR-013-api-style.md) (REST, spec-first contract), [ADR-016](./ADR-016-persistence-strategy.md) (optimistic locking with a version column), [ADR-047](./ADR-047-real-time-collaboration.md) (real-time collaboration, not replaced by this rule), [ADR-026](./ADR-026-external-system-integration.md) (integration of external systems, batch write)
**Concept**: [§21.3 API Conventions](../concept/70-platform/21-api-architecture.md#213-api-conventions)
**Change**: `openspec/changes/api-2-if-match-shared-resources` (issue #257)
