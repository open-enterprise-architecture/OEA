# Tasks

## 1. Snapshot

- [x] 1.1 Read memo and `prefetch` in `PropertyAccess.Snapshot` (D1, D2); class comment: a snapshot is not thread-safe and lives for one request.

  Verification (`PropertyAccessTests`, `ScopeStore` spy, snapshot with anchor and two connection-scoped properties of different scoping types):
  - memo: two `readableFor` calls for the same entity and property make one single call; `readableFor` then `throughOverrideFor` (override holder) for the same entity make one call; the same entity under the other scoping type makes a second call;
  - write stays fresh: two `writableFor` calls for the same entity make two single calls, and a `writableFor` after a `readableFor` of the same entity makes a call of its own;
  - prefetch: `prefetch` of 3 entities makes one batched call per scoping type (2), and the following `readableFor` and `throughOverrideFor` of these entities make no call; an entity not returned by the batch is `false` and redacted (`readableFor` false, `throughOverrideFor` true for an override holder) exactly as with the single call;
  - prefetch only queries what is missing: 3 entities with 1 already in the memo give a batched call with the 2 others; all 3 in the memo or an empty collection give no call; duplicate IDs are passed once;
  - no query: a snapshot without anchor, a snapshot without a connection-scoped property, and `PropertyAccess.of(Set<String>)` make no call on `prefetch`.

## 2. Readers

- [x] 2.1 `prefetch` at the places named in D2: `SolutionDeltaReads.read`, `SolutionDiff.read` and `SolutionDiff.of`, `OpenIssues.shown`, `SolutionGoLive.conflicts`, `Lineages.transformations`, `DiagramViews.collections`.
- [x] 2.2 `SolutionLandscape.entry(snapshot, solutionId, entityId)` (package-private); the public `entry(principal, …)` delegates; `SolutionDiff.basis` passes its snapshot (D2).

  Verification: the bounds of D3 with a `ScopeStore` spy bean (`@MockitoSpyBean`): diff page with 50 entities and two scoping types in the catalog branch: 2 batched calls, no single call; the same in the baseline branch: 2 batched calls, no single call, `PropertyAccess.of` once; the delta list: 2 batched calls. A value outside the caller's scope stays redacted on the diff page, in the delta list, in the open issues, in the go-live preview, in the lineage and in the diagram view (existing tests); the full `./mvnw verify` passes without changing an existing assertion.

## 3. Wrap-up

- [x] 3.1 `security-reviews/application-audit-2026-11.md`: status row for T-2 (resolved, with the query bounds of D3 and the note that write checks stay one query per check); the status of T-1 (#290) and of the go-live question (owner decisions 2026-11-16) noted if missing.
- [x] 3.2 `python3 scripts/validate_links.py`, markdownlint on the changed Markdown, `openspec validate sec-scope-lookup-batch --strict`.
