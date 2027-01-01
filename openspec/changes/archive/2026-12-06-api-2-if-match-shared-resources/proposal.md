# Proposal

## Why

Of the implemented `PUT`, `PATCH` and `DELETE` operations, only some require `If-Match`. 30 operations on shared mutable resources have no protection against lost updates: plateaus, solution deltas, the configuration of catalogs, the navigation tree and most administration settings (2 more are the own resources under `/me/`). 6 `POST` operations that change such a resource have none either. 14 metamodel operations accept `If-Match` but proceed without it. Several architects edit these resources at the same time, so the last save silently overwrites the others.

This is finding API-2 (Medium) of the [architecture review 2026-11](../../../../docs/reviews/architecture-2026-11.md), issue #257 (related: #69).

## Traceability

| Artifact | Reference |
|---|---|
| Issue | [#257](https://github.com/open-enterprise-architecture/OEA/issues/257) (related: [#69](https://github.com/open-enterprise-architecture/OEA/issues/69)) |
| Review | API-2 of the [architecture review 2026-11](../../../../docs/reviews/architecture-2026-11.md) |
| Requirements | [UC-04](../../../../requirements/use-cases/UC-04-configure-metamodel.md) A5, [REQ-032](../../../../requirements/req/REQ-032-entitytype-gui-configuration.md) (optimistic locking of the metamodel) |
| ADRs | [ADR-013](../../../../adrs/ADR-013-api-style.md) (spec-first contract), [ADR-016](../../../../adrs/ADR-016-persistence-strategy.md) (optimistic locking), new [ADR-052](../../../../adrs/ADR-052-optimistic-locking-shared-resources.md) |
| Sprint | not assigned in `docs/sprint-plan.md`; review follow-up |
| Screens | SCR-020 (catalog), SCR-030 (metamodel settings and translations), SCR-032 and SCR-040 (visibility), SCR-041 (service accounts), SCR-055 (navigation tree), SCR-061 and SCR-063 (deltas), SCR-065 and SCR-066 (plateaus) |

## What Changes

**Owner decisions (2026-12-06):**

- `If-Match` is required on every write of a shared mutable resource, the metamodel included; this replaces the decision of 2026-11-04 that a metamodel write proceeds without `If-Match`.
- Only the own resources under `/me/*` are exempt. Catalogs need `If-Match` whether shared or personal.

**Rule (new ADR-052):**

- Every implemented `PUT`, `PATCH` and `DELETE` outside `/me/*` requires `If-Match` with the version the client read: a stale version gives 412 `stale-version`, a missing header 428, and nothing changes.
- A `POST` that changes a versioned resource requires its `If-Match`: the plateau go-live, the resolution of delta conflicts, adding a join, filter or view to a catalog, and the status change of a person, as metamodel mappings and enum values do today.
- Every resource with such writes returns its version in the body and as `ETag`.
- A contract check enforces the rule on every operation.

**Resources that get a version and `If-Match`:**

- plateaus and solution deltas;
- the configuration of catalogs (one version per catalog for its columns, joins, saved filters and views);
- the navigation tree: folders and their entries;
- administration: property visibility, its override roles, the person metatype, the person link mapping, the history visibility, the OIDC providers, the IdP group mappings, the identities of a person, persons (entity link, status) and service accounts, the password and second-factor policies;
- the metamodel: the instance re-import policy and the labels per language;
- the 14 metamodel operations that accept `If-Match` today now require it.

**Frontend:** every screen that writes these resources sends the version it read and shows, on 412, that someone else changed it, with a reload.

**Not in this change:**

- `/me/*` (preferences, own second factors);
- creating independent resources by `POST`;
- solutions themselves (no version; see the open questions of the design) and the batch write of entities;
- real-time collaboration (ADR-047).

## Capabilities

### New Capabilities

- `platform/optimistic-locking`: versions and required `If-Match` on shared mutable resources, the exceptions, and the conflict in the UI.

### Modified Capabilities

- `metamodel/optimistic-locking`: a metamodel write without `If-Match` is rejected with 428.

## Impact

- **Contract:** `IfMatchRequiredHeader`, 412 and 428 on the listed operations; `version` and `ETag` on their reads; the optional `IfMatchHeader` is removed; `check_openapi_conventions.py` checks the rule.
- **Database:** V60 adds version columns to the listed tables and the table `metamodel_label_versions`.
- **Backend:** the version checks, the version in responses.
- **Frontend:** the API modules send `If-Match`, and the screens handle 412.
- **Documentation:** ADR-052 (referenced from ADR-013 and ADR-016), the manual (API examples with `If-Match`, the conflict notice), `docs/data-model.puml` and the business objects.
- **Breaking for API clients:** scripts that write without `If-Match` get 428; the manual shows the version round trip.
