# Proposal

## Why

Check T-2 of the [application security audit 2026-11](../../../../security-reviews/application-audit-2026-11.md): `PropertyAccess.Snapshot.readableFor` runs one `ScopeStore.inScope` query per value of a `connection-scoped` property and entity. A diff page holds up to 200 deltas, so a caller with an account link and several connection-scoped properties causes hundreds of queries per page; the same pattern runs in the delta list, the baseline branch of the diff (which also builds one snapshot per entity), the open issues, the go-live conflicts, the lineage and the diagram view, and single-entity reads (entity details, history) repeat the query for the same entity per value or version. A batched lookup (`ScopeStore.inScope(anchor, type, ids)`) already exists and is used by the override role list.

This resolves T-2 of issue #263. The other items of #263 are resolved or answered: T-1 by #290, the go-live question by the owner decisions of 2026-11-16 (change `us-152-solution-go-live`); T-3 and T-4 need repository administration rights and are checked by the owner.

## Traceability

| Artifact | Reference |
|---|---|
| Issue | [#263](https://github.com/open-enterprise-architecture/OEA/issues/263) (T-2) |
| Review | [Application security audit 2026-11](../../../../security-reviews/application-audit-2026-11.md), T-2 |
| Requirements | [REQ-128](../../../../requirements/req/REQ-128-property-visibility-admin-override.md) (override role list), US-041 D4 (connection-scoped values per entity) |
| Sprint | not assigned in `docs/sprint-plan.md`; audit follow-up |
| Screens | none changed |

## What Changes

- **Memo (D1):** a `PropertyAccess.Snapshot` remembers each scope answer of a read check per scoping type and entity, so repeated read checks of the same entity cost no further query; write checks (`writableFor`) stay unmemoized.
- **Prefetch (D2):** `Snapshot.prefetch(entityIds)` answers the scope of all given entities with one batched query per connection-scoped scoping type; the readers of pages and graphs call it with the entities of the page before mapping values.
- **Bound (D3):** tests fix the number of scope queries of a diff page (catalog and baseline branch) and of the delta list.

No behavior change: the same values are readable or redacted.

## Capabilities

### New Capabilities

none

### Modified Capabilities

none: no requirement changes (`skip_specs`).

## Impact

- `app/metamodel/PropertyAccess.java`; the readers `SolutionDiff`, `SolutionDeltaReads`, `OpenIssues`, `SolutionGoLive`, `Lineages`, `DiagramViews`; `SolutionLandscape` (package-private `entry` with the caller's snapshot, for the baseline branch of the diff).
- `security-reviews/application-audit-2026-11.md`: status of T-2.
- Contract, database, frontend, manual: none.
