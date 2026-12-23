# Design

## Context

`getEventStream` is in the contract as planned (`authenticated`, ADR-025, ADR-035 §8) and answers 501. Every audit event is appended through `AuditWriter` (`append`, `append` with an entity target, `appendAll`, `appendIndependently`); no other class writes to `audit.events`. Every write of entities and connections reaches `EntityWriter`, `EntityDeletion`, `EntityDeletions` (cascades included), `EntityUndeletion` or `EntityHierarchy`, which append category `change`, outcome `success`, target type `entity` and an `EntityTarget` with the entity ID; this covers the batch endpoint, `createConnection`, `setEntityParent`, the restore of a version, the go-live of solutions and plateaus, the continuum import and TRM categories, `saveDiagramView` and the operations of co-edited diagrams and of diagram restores (all through `EntityBatch`, `EntityDeletions` or `EntityHierarchy`). Catalog writes append `catalog.*` with target type `catalog`; dashboard writes append `dashboard.created`, `dashboard.updated` and `dashboard.deleted` with target type `dashboard` and the scope in the details. `catalog.query-timeout`, `property-override-access` and `visibility.*` are category `security`.

The collaboration session of diagrams (US-161) already has a sweep every second that checks sessions and permissions without side effects (`Sessions.invalid`, `PermissionResolver.permissions`). One backend node is assumed (ADR-047, follow-up "Horizontal scaling").

`OeaSessionFilter` authenticates every request with `Sessions.authenticate`, which touches the session. Requests without user input already exist: the notification bell polls every 60 s and the metamodel labels are read again every 5 minutes; both keep an unattended client logged in today, so the idle timeout of REQ-165 has no effect in an open client. A view that reads again on its own would add to that.

## Goals / Non-Goals

**Goals:** open catalogs, dashboards, entity details and portal pages show committed changes within 2 s (p95, 200 streams, REQ-202) without a reload and without disturbing work in progress; the stream reveals nothing the reader may not know; the idle timeout becomes effective in an open client.

**Non-Goals:** presence and concurrent editing of fields (7b), offline (7c), documents (8), integration events.

## Architecture Constraints

- ADR-047: SSE for committed changes, WebSocket only for collaboration sessions
- ADR-028: `audit` does not depend on `app`; it publishes a Spring application event of its own package that `app/live` consumes
- ADR-032: the permission of the reader decides at the REST read, not in the stream
- ADR-025: `i18n_invalidated` and `metamodel_updated` are the cache invalidations of the stream

## Decisions

### D1 – Endpoint

`GET /events/stream` (`getEventStream`), `authenticated`, for persons and the local system admin account with a session cookie. Bearer tokens belong to service accounts only (ADR-050); a service account gets 403 `urn:oea:problem:forbidden` through `PermissionDeniedException`, so the denial is audited as any other. The checks in this order: the filter chain (401, rate limit 429), service account (403), an `Origin` header that is neither the own origin nor an allowed one (403 `urn:oea:problem:csrf-rejected`, `CsrfOriginFilter.originAllowed`, as the collaboration handshake), `oea.sse.enabled=false` (404 `urn:oea:problem:not-found`), the limits of D4.

The generated interface returns `ResponseEntity<String>`. As `getDiagramCollaboration` does, the controller overrides it, starts the async context on the raw request (`request.startAsync(request, response)`, timeout 0), writes the headers and returns `null`; the operation counts as implemented for `OperationCoverageCheck`, and the filter chain, `AuthorizationInterceptor`, `NotImplementedInterceptor` and the rate limit run once, because the stream never dispatches again. No filter buffers the response body. The response has `Content-Type: text/event-stream`, `Cache-Control: no-store` and `X-Accel-Buffering: no`. A comment line every 15 s keeps proxies from closing an idle stream and detects broken connections. Opening and closing a stream are not audited: it is a read without content.

### D2 – Hints, not content

Event `changes`: `{"type":"changes","entities":[{"id":…,"metatypeId":…}],"catalogs":[…],"dashboards":[…],"all":false}`. It carries identifiers only: no names, no values, no property, no author. The view reads the content through the REST API, so property visibility and permissions apply without a second implementation (REQ-203).

Recipients, from the permissions of the principal as the sweep last read them (D4):

- `entities`: streams whose principal holds `entity:read` or `portal:read` (the reads of the client and of the portal). A connection is an entity here; its hint also lists its two ends with their metatypes, because their details and connections change.
- `catalogs`: an instance catalog to every holder of `entity:read` or `portal:read`; a personal one to its owner only. Only the owner changes a personal catalog (contract conditions), so the owner is the actor of the event; nobody else, administrators included, reads it.
- `dashboards`: an instance dashboard to every holder of `entity:read` or `portal:read`; a personal one to its owner (the actor, as for catalogs) and to holders of `settings:manage`, who see the personal dashboards of others in the client (`Dashboards.list`). The scope comes from the details of the event, so a deleted dashboard (hard delete, no row left) reaches the same persons. A shared dashboard never becomes personal again, and catalogs do not change scope.
- More than 200 entities, catalogs or dashboards in one batch are replaced by `"all": true` with empty lists (200 listed, 201 `all`), per kind.
- `metamodel_updated` to every stream for a committed `metamodel.*` event except `metamodel.labels-changed`, which sends `i18n_invalidated` with the `locale` of its details (ADR-025); `access_changed` to every stream for a committed `visibility.*` event (property visibility and overrides change what each reader sees), and to the streams of a principal whose permissions changed (D4); `session_ended` before the server ends the stream of an ended session.

A hint for an entity whose only change was a property hidden from the reader reveals that the entity changed, not what. The reader learns the same at the next read, because the details carry the version of the entity, which every change raises, whatever the history visibility (`hide` or `show-restricted`). This is accepted; filtering hints by property would need the property visibility in the hub for every reader and is not done.

Alternative: sending the changed values. Rejected: every value would need the filter of the reader, and catalogs with joins, filters and sort need the query anyway.

### D3 – Origin and batching

`AuditWriter` publishes `AuditAppended` (event type, category, outcome, target type and ID, entity ID, actor person ID, the details) for every appended event, `appendAll` included, as a plain Spring application event in the writing thread. `app/live/ChangeCollector` listens synchronously (`@EventListener`), keeps only category `change` with outcome `success` and the `visibility.*` events, and adds them to one collector bound to the current transaction (`TransactionSynchronizationManager`): one synchronization per transaction, not per event. The collector keeps at most 201 identifiers per kind and then only the mark `all`, so a continuum import or a diagram restore with thousands of audit events holds a few hundred identifiers at most. `afterCommit` hands the collector to `ChangeHub`; a rollback drops it, so a rolled-back change is never announced. An `appendIndependently` runs in its own transaction and is collected there. The listener catches every exception and logs it, so a failure never reaches the write.

`ChangeHub` merges the committed collectors for 500 ms from the first one and then sends one batch per stream. The metatype IDs, the ends of connections and the scope and owner of catalogs are read once per batch, outside the request that made the change; dashboards need no read (D2).

Documents and diagrams of an entity (owner decision 2026-12-23, replacing the earlier assumption that both tabs read only with a hint of their entity): `documentation.*` audit events whose details carry a numeric `entityId` (started, progress changed, discarded, reassigned, taken live) are announced as a hint for that entity. A diagram operation that adds or removes a shape or an edge, or changes the entity of one, publishes `DiagramUsageChanged` with the entity IDs from the write itself (`DELETE ... RETURNING`, the entities of the removed shape's connections included), capped at 201 IDs per write; moves, resizes and bends publish nothing. `diagram.updated`, `diagram.deleted` and `diagram.restored` are resolved in the hub through `LiveStore.diagramEntities` (entities of its shapes and connections, limit 201). Hints carry identifiers only and go to those who may read the entity (D2); above 200 entities `all` applies. Editing the text of a document live stays with change 8. Solution and plateau pages are out of scope (proposal).

Alternative: `@TransactionalEventListener` per audit event. Rejected: one synchronization and one event object per audit event of a large import. Alternative: triggers with `LISTEN/NOTIFY`. Rejected for one node; it stays an option for horizontal scaling.

### D4 – Limits, sweep and end

- At most 10 streams per login session (the 11th gets 429 `urn:oea:problem:limit-reached`) and `oea.sse.max-streams` per instance, 1,000 by default, configurable from 1 to 10,000 (startup fails outside); the stream after the limit gets 503 `urn:oea:problem:limit-reached` with `Retry-After: 30`.
- Writes to streams run on virtual threads (`Executors.newVirtualThreadPerTaskExecutor()`), never on the thread of the hub. A stream holds at most one pending batch; a new batch is merged into it (the limit of 200 applies to the merged batch). A stream whose pending batch is not taken within 2 s is closed (1,999 ms kept, 2,000 ms closed).
- A sweep every second closes the streams of invalid sessions after `session_ended` (`Sessions.invalid`, without side effects) and sends `access_changed` when the permissions of a principal differ from the last run; the hub uses the permissions of this run for the recipients. A withdrawn permission so ends the hints within 5 s (REQ-203).
- On shutdown a `SmartLifecycle` with a phase above the graceful shutdown of the web server completes every stream first, so the graceful shutdown does not wait for open streams; clients reconnect.

### D5 – Reads without user input

Requests a client starts on its own carry the header `OEA-Background: true`. `OeaSessionFilter` then authenticates without touching the session (`Sessions.authenticate(token, touch)`); every other rule stays: an expired session is refused with 401, the IdP re-evaluation runs, and the rate limit counts the request. Only the value `true` counts; a missing header or any other value keeps the behavior of today, so the header opens no bypass. The request of `getEventStream` never touches the session, whatever its headers: an open stream is no activity.

The header is described once in the description of the contract (as `X-Agent-Id`), not as a parameter of each read: it is evaluated by the filter, and a parameter would change the signature of about 30 generated operations without use. The CORS configuration allows it for configured origins.

The client sends it on the background reads of the live views (D7), on the poll of the notification bell (every 60 s) and on the periodic reload of the metamodel labels (every 5 minutes); opening the bell, a page or a tab is user input and sends no header. The live reloads do not call `refreshSession` (`GET /me`); a page load does, as today.

### D6 – One stream per browser

HTTP/1.1 allows six connections per host in a browser; a stream per tab would block the application with six tabs. The tabs of one principal elect a leader with the Web Locks API; the leader holds the stream and forwards the events over a `BroadcastChannel`. The lock and the channel are named with the principal key from `GET /me` (person or admin account ID), so tabs of another person after a logout and login never share events; a tab whose principal changes leaves and joins again.

The leader reads the stream with `fetch` and a stream reader instead of `EventSource`: it sends `OEA-Background: true`, sees the status (401 ends, 404 stops until the next page load, 429 and 503 wait for `Retry-After` or the backoff) and does not reconnect on its own. Neither Web Locks nor `BroadcastChannel` is restricted by the content security policy of the portal; the stream is same-origin (`connect-src 'self'`).

When the leader closes, freezes (`freeze`, `pagehide`) or logs out, it releases the lock and the next tab takes it. The leader forwards each comment line as a heartbeat; a tab that receives none for 40 s takes the lock with `steal` (39,999 ms waits, 40,000 ms steals). Without either API, a tab opens its own stream only while it is visible. Logout closes the stream in every tab.

A tab that waits for the lock waits once and stops waiting when it signs out or closes. A tab that was frozen or kept for "back" queues up again and reads once when it returns. The leader gives up a stream that is silent for 35 s, more than two heartbeats (34,999 ms kept, 35,000 ms given up), because a broken connection does not always report an error. A refused or failed attempt to connect counts as a lost stream, also before the first one opened, so the notice of D8 and the read after the reconnect apply.

After a reconnect or a change of the leader, every visible live view reads once, because hints sent meanwhile are lost; the stream has no replay. Reconnects wait 1, 2, 4, … up to 30 s with jitter (16 s, then 30 s, never 32 s).

### D7 – When a view reads again

The composable `useLiveView({ concerns, reload, busy })` decides for all views:

- `concerns(event)`: the catalog for its own ID and for hints whose metatype it lists or joins, derived metatypes and the connection types of its joins included; the dashboard for its own ID, the catalogs of its widgets and every entity hint (its widgets may count anything); the entity details for hints that list the entity, as an entity or as the end of a connection; `all`, `metamodel_updated` and `access_changed` for every view. `i18n_invalidated` reloads the labels of the current language.
- The first hint reads after a random 0 to 300 ms, so that 200 clients do not ask at once; further hints within 2 s lead to one read at the end of the 2 s.
- A cycle of up to 5 requests waits 2 s; a larger one (a dashboard whose table widgets show later pages) waits 2 s per started 5 requests (5 → 2 s, 6 → 4 s). One view so sends at most 150 background requests a minute, a quarter of the default limit of 600 (REQ-186).
- A hidden tab does not read; it reads once when it becomes visible.
- While `busy()` holds (an open dialog, the entity details open over the view, the edit mode of a dashboard, a running save), nothing is read; one read follows when it ends.
- A background read shows no loading state and sends `OEA-Background: true`. If it fails, the shown data stay, and the next hint or 30 s later tries again; a 404 shows the message of a deleted object; a 429 waits for `Retry-After`.
- The reload keeps the query: the catalog reads its current page by page number with the same filter, sort and joins and remembers the new cursor (`PageCursors`), never through `loadCatalog`, which forgets cursors and rows; the catalog definition is read again only on a hint for the catalog. A table widget on a later page reads that page again; a list the reader extended page by page (connections, diagrams) is read again as far as it was loaded, so the scroll position stays.
- After a reconnect the view also reads its definition again. A failed read of the definition is repeated with the next read.
- A read of the reader (sort, page, another object) that starts during a background read wins. When a dialog or the edit mode opens during a background read, the view keeps the definition it had, so a save detects the change of another person.

### D8 – What the reader sees

The page compares the rows, figures or fields before and after the read and highlights new and changed ones for 3 s with a background tint; the tint does not fade with `prefers-reduced-motion: reduce`. Deleted rows disappear. Filter, sort, page, scroll position, focus and open tab stay. A polite live region says "Updated: N rows changed" at most every 10 s. When the stream is lost for more than 10 s, the page shows "Live updates are interrupted"; the notice goes with the first read after the reconnect.

## Data Model

No change. No new audit event type; `docs/audit-event-catalog.md` stays.

## API

- `getEventStream`: remove `x-oea-status: planned` and 501; add 404, 429 and 503 (`limit-reached`, `Retry-After`); add the schemas `ChangesEvent`, `MetamodelUpdatedEvent` and `I18nInvalidatedEvent` to `contentSchema`; authentication by the session cookie only, 403 for service accounts and for a foreign `Origin`; describe D1 to D4.
- Contract description: the header `OEA-Background` (D5).

## Risks / Trade-offs

- [Every commit makes many clients query] → batches, jitter, one cycle per 2 s and view, the request budget per cycle, hidden tabs do not read; the latency test runs with 200 streams.
- [A write without an audit event stays invisible] → a parameterized test asserts a hint for every implemented write operation on entities, connections, catalogs and dashboards.
- [A hint tells that an entity changed although only a hidden property did] → it names no property; the version of the entity shows the same (D2).
- [Reads with a visibility override are audited per read] → a background read of a holder of an override appends `property-override-access` like a manual one; category `security` never triggers a hint, so reads cannot cause hints.
- [The idle timeout now ends sessions of open but unattended clients] → intended by REQ-165; owner decision of 2026-12-23: confirmed ("log out"); the manual says so.
- [Proxy buffers or cuts the stream] → `X-Accel-Buffering`, comment lines, installation guide; the views work without the stream as today.

## Deviations recorded during implementation

- Shutdown closes the streams in a `ContextClosedEvent` listener, not a `SmartLifecycle` phase: the graceful shutdown of Spring Boot runs in the last phase, so no phase above it exists, and the event runs first.
- When any kind exceeds 200 identifiers, `all: true` is sent and every list of the event is empty (also when the ends of connections push the listed entities over 200).
- A dashboard event without `scope` is treated as personal; a catalog that no longer exists reaches only its actor.
- The request path of the stream never touches the session, with or without the header.
- A pending event not taken within 2 s is detected by `EventStreams.maintain` (tick of 50 ms, `oea.sse.tick`), the session sweep runs every second (`oea.sse.sweep-interval`).
