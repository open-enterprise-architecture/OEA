# Design

## Context

`PropertyAccess.Snapshot` is built per call of a reader for one principal (`PropertyAccess.of`): the visibilities, the roles, the account-link anchor, the `ScopeStore` and the override flag. It is a local variable of one request thread; it is not cached, not stored beyond the request (only `HistoryAccess` wraps it, per request) and not shared across threads (no `@Async`, no parallel streams on this path). `readableFor(property, entity)` and `throughOverrideFor` decide a `connection-scoped` property through `writableFor`, which calls `ScopeStore.inScope(anchor, scopingType, entityId)`: one query per call, without caching. `ScopeStore.inScope(anchor, scopingType, Collection<Integer>)` answers many entities in one query with the same predicate (`ScopeStore.inScope(alias, type, anchor)` inside `WHERE e.id = ANY(?)`); the only difference is that the single query throws for an ID without an `entities` row, which no caller passes, while the batched one leaves it out (`false`).

Per-entity scope paths found in the code:

- Page and graph readers, many entities per request: `SolutionDeltaReads` (changes of the listed deltas `modified`, also the page of `SolutionDiff`), `SolutionDiff` (current state of the page's entities in the catalog), the baseline branch of `SolutionDiff` (`basis` calls `SolutionLandscape.entry` per entity, which builds a new snapshot per entity), `OpenIssues` (listed issues), `SolutionGoLive.conflicts` (preview and the conflict response of the go-live, both before anything is written), `Lineages.transformations` (data-output connections), `DiagramViews.collections` (data objects of the diagram).
- Single-entity readers that repeat the same entity: `EntityValueRead.read` (entity details, diagram details, solution entity details), `EntityHistory` and `EntityVersions` (via `HistoryAccess`, one entity, many versions), `SolutionLandscape.entry`, `SolutionEntityDetails`, `SolutionDeltas.update`, `DiagramViews.details`.
- Write authorization: `PropertyWriteAccess.require` (both variants), `PropertyWriteAccess.writer` used by `MetatypeRules.writable` in `EntityValidator`, `EntityRestore` and `EntityHierarchy`; `OpenIssues.resolve` per written entity. These call `writableFor` directly.
- Already batched: `CatalogQueries` (override role list, D3 of us-128) and the catalog SQL (`CatalogQueryStore` inlines the scope predicate).

## Goals / Non-Goals

**Goals:** a read of values queries the scope of an entity at most once per snapshot and scoping type, and a page or graph needs at most one scope query per connection-scoped scoping type.

**Non-Goals:** no change of who may read or write which value; no caching across requests (a scope depends on connections that change at any time); no change of the write authorization (`writableFor` and its callers keep one fresh query per check, see D1); no removal of the other per-entity queries of the baseline branch of the diff (layers, overlay), which are not scope checks.

## Decisions

### D1 Read memo in the snapshot

The snapshot holds a `Map<ScopeKey, Boolean>` (`record ScopeKey(UUID scopingType, int entityId)`; the anchor is fixed per snapshot). A private `inScopeForRead(property, entity)` answers from the memo and otherwise queries `ScopeStore.inScope(anchor, type, entity)` and stores the answer. `readableFor` and `throughOverrideFor` use it. `writableFor` stays unmemoized: it neither reads nor fills the memo.

Rationale: a write request can write connections and check scopes afterwards in the same request (`EntityBatch.writeEach` validates item by item after earlier items were written, through `MetatypeRules.writable`). A memoized answer could then differ from the state the write sees; keeping the write checks fresh leaves their behavior byte-identical. The read paths listed in the context run in read-only transactions or before any write of their request (go-live conflicts are computed before the first write; `OpenIssues.resolve` builds a new snapshot for its response, and resolving writes values, not connections), so a memoized read answer equals the answer a fresh query would give within the request. The memo is a `HashMap`, because a snapshot never leaves its request thread (see context); the class comment states that a snapshot is not thread-safe.

### D2 Prefetch

`Snapshot.prefetch(Collection<Integer> entityIds)`: without an anchor, or without a `connection-scoped` property among the visibilities, it does nothing. Otherwise, per distinct scoping type of the connection-scoped properties, one `ScopeStore.inScope(anchor, type, ids)` for the distinct IDs not yet in the memo for that type; every such ID gets `true` (returned) or `false` (not returned). When no ID remains for a type, no query is made. No chunking: the IDs travel as one PostgreSQL array bind parameter (`= ANY(?)`), which has no element limit relevant here, and the callers pass at most one page (200 deltas) or one graph or diagram.

An override holder gets the prefetch as well: `throughOverrideFor` needs the scope for such a caller, and a reader that only calls `readableFor` makes at most one unused query per scoping type, instead of none; this bound is accepted for one code path.

Callers, each with the entity IDs it is about to check, before the loop that checks them:

- `SolutionDeltaReads.read` (the private reader of a page and of one delta): the entity IDs of the deltas, before `changes`. This also covers the delta part of the `SolutionDiff` page, which reads through `deltas.list(snapshot, …)`.
- `SolutionDiff.read` and `SolutionDiff.of`: the entity IDs of the page before `catalog` or `basis`; the second prefetch is free when `SolutionDeltaReads` already filled the memo.
- `SolutionDiff.basis`: passes its snapshot to a new package-private `SolutionLandscape.entry(snapshot, solutionId, entityId)`; the public `entry(principal, …)` builds the snapshot and delegates. Without this, every entity of a baseline page builds its own snapshot (anchor, role and visibility queries included) and the memo cannot help.
- `OpenIssues.shown`: the entity IDs of the rows with a property.
- `SolutionGoLive.conflicts`: the non-null entity IDs of the raw conflicts.
- `Lineages.transformations`: the candidate data-output connections.
- `DiagramViews.collections`: the entities returned by `withTrueValue`.

Single-entity readers (`EntityValueRead`, `HistoryAccess`, `SolutionLandscape.entry`, `SolutionEntityDetails`, `SolutionDeltas.update`, `DiagramViews.details`) rely on the memo only.

Alternative considered: a request-scoped cache in `ScopeStore`. Rejected: the snapshot already is the request-scoped object of the access decision, and a cache in the store would hide the batching from the readers and also cache the write checks.

### D3 Query bound

Tests count the calls of `ScopeStore` (spy) for a caller with an account link and two connection-scoped properties of different scoping types:

- a diff page with 50 entities of deltas `modified` in the catalog branch: 2 batched calls, no single-entity call (before this change up to 100 single calls in the delta changes plus up to 100 in the current state);
- the same page in the baseline branch (solution of a plateau with a predecessor): 2 batched calls, no single-entity call, and `PropertyAccess.of` called once;
- the delta list (`SolutionDeltaReads.list`) of the same solution: 2 batched calls.

## Security

The redaction rules are unchanged; the existing tests of connection-scoped values (`SolutionDeltasTests`, the diff, the override role list, lineage and diagram view) must pass unchanged. A prefetched `false` redacts exactly as a single `false` did.

## Data Model

No impact.

## Risks / Trade-offs

- A reader that forgets the prefetch is still correct, only slower (memo per entity) → the callers of D2 are listed and tested.
- The write checks keep one query per check (D1); a batch of many existing entities with connection-scoped properties stays at one query per entity and property. Accepted: T-2 concerns the read pages; batching the write checks would need the fresh-state reasoning of D1 per write path.
- An override holder on a page that only checks `readableFor` makes up to one unused batched query per scoping type (D2).
