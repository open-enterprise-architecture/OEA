# Design: US-182 Read the audit log

## Context

`audit.events` and `audit.event_changes` are append-only; `oea_app` may `INSERT` and `SELECT` (ADR-033 §1). `MetamodelChangeStore` (`core/metamodel`) already reads the `metamodel.*` events with names resolved at read time. Values of properties that were not `public` when the event was written are AES-GCM ciphertext (`AuditValueCipher`, context `audit.event_changes:<event>:<propertyDefId>:old|new`); `PropertyAccess` decides who reads a property. The contract describes `listAuditEvents` and `getAuditEventChanges` as planned, with page-number paging and the planned `getPortalAuditEvents`.

Owner decisions are listed in the proposal. OEA is in operation nowhere: schema changes go into the initial schemas.

## Decisions

### D1: Operations

| Operation | Path | Permission |
|---|---|---|
| `listAuditEvents` | `GET /audit/events` | `audit:read` |
| `getAuditEventChanges` | `GET /audit/events/{id}/changes` | `audit:read` |
| `searchAuditActors` (new) | `GET /audit/actors` | `audit:read` |

- `getPortalAuditEvents` (`/portal/audit/events`) is removed from the contract. ADR-032 API-8 and ADR-033 §8 allow "removed or requires `audit:read`"; with the same permission and the same answer a second operation has no use. The page in the portal calls the operations above (D6). No ADR changes.
- The planned filters `entityId`, `agentId` and `source` are removed until a story needs them.
- The path parameter `id` of `getAuditEventChanges` becomes the component parameter `AuditEventIdParam` (`integer`, `int64`, minimum 1, the `audit.events.id`); its entry in `ID_PARAMETER_ALLOWLIST` of `scripts/check_openapi_conventions.py` is removed, because the check fails on an allowlist entry that matches nothing.
- There is no operation that writes; `POST`, `PUT`, `PATCH` and `DELETE` on the three paths answer 405 as every undeclared method.
- The tag `Audit` summary loses the SCR-054 reference; SCR-074 is the screen (SCR-054 is left as it is, see D6).

### D2: List

- Order: `occurred_at` descending, then `id` descending (`occurred_at` is the transaction start, so many events share it).
- Paging by keyset, as `listContinuumBuildingBlocks`: query parameters `pageSize` (inline, 1 to 100, default 50, not `PageSizeParam`, whose maximum is 200) and `cursor` (string, at most 2,000 characters); the answer `AuditEventPage` is `{ items, nextCursor }` without `PageMeta`, because `PageMeta` requires `totalElements` and counting millions of events per page is too slow; nobody needs the number. The cursor holds `occurred_at` (microseconds) and `id` of the last row with a fingerprint of the filters and `pageSize`, as `DeletedEntityCursors`; a cursor of other filters or a malformed one answers 400 naming `cursor`. An event written after the first page is newer than the cursor and is not shown until the list is loaded again; no listed event repeats or is skipped.
- Filters, all combined with AND:
  - `from`, `to`: `date-time`, inclusive, as `getEntityHistory`; `from` after `to` answers 400 naming `from`. The client sends the first and the last millisecond of the chosen days in the browser's time zone, as the entity history does (`T23:59:59.999`).
  - `actorType` (`AuditActorType`) and `actorRef` (at most 64 characters): `actorRef` without `actorType`, an `actorRef` for `system` or `unauthenticated`, a non-numeric `actorRef` for `person` or `service-account` and a non-UUID one for `system-admin-account` answer 400 naming `actorRef`. `actorType` alone filters by the kind.
  - `eventType`: repeated (`style: form`, `explode: true`), 1 to 20 values of at most 100 characters; 21 values answer 400. An unknown event type is no error and matches nothing.
  - `category`: one value of the enum.
  - `severity`: repeated, values of the enum, at most 4.
  - `outcome`: one value of the enum.
- An item (`AuditEventSummary`) has `id`, `occurredAt`, `eventType`, `category`, `severity`, `outcome`, the actor (`actorType`, `actorRef`, `actorDisplayName`), the target (`targetType`, `targetId`, `targetName`, `entityId`) and `changeCount`; neither `details` nor `sourceIp`, `requestId`, agent or chain fields (owner decision).
- Names are resolved at read time (REQ-189, ADR-033 §3) as in `MetamodelChangeStore`: a person or service account from `persons.name`, the local administrator from `system_admin_accounts.login_name`, `null` for `system` and `unauthenticated`. Anonymization (REQ-189) has no process yet; when it comes, it replaces the name in `persons`, and the list shows what is there. The name of the target: `entity_name`, else `persons.name` for the target types `person` and `service-account`, else `details.name` when it is a string, else `null`; the modeled person has no `entity_name` (ADR-033 §3).
- Indexes on `audit.events` in `V1__audit_schema.sql`: `events_occurred (occurred_at DESC, id DESC)`, `events_actor_person (actor_person_id, occurred_at DESC, id DESC) WHERE actor_person_id IS NOT NULL`, `events_actor_admin (actor_admin_id, occurred_at DESC, id DESC) WHERE actor_admin_id IS NOT NULL` and `events_type (event_type, occurred_at DESC, id DESC)`. The partial index `events_metamodel_occurred` stays. They are created by the migration as `oea_owner`, so no grant changes and the startup check of runtime ownership stays green. No column of `audit.events` changes, so the hash chain and `docs/audit-hash-chain.md` are unaffected.
- The read runs in a read-only transaction with the time limit `oea.catalog.query-timeout` (`limitStatements`, as `CatalogQueries`); above it 503 `query-timeout`.
- Latency: `AuditLogLatencyIT` (`io.oea.performance`) seeds 1,000,000 events: 200 persons with 90 %, 5 service accounts with 4 %, one local administrator with 1 %, `system` and `unauthenticated` with the rest; 100 event types; severities 80 % `info`, 15 % `warning`, 4.9 % `high`, 0.1 % `critical`; outcomes 95 % `success`; spread over 7 years. Each filter alone, a person with a period of one month, 20 event types, and all filters together with at least one match: first page and the page after a cursor below 1 s at the 95th percentile. The plans are checked once with `EXPLAIN` and recorded in the test. A combination that matches nothing scans more and is bounded by the time limit.
- The retention purge is not implemented (planned operation); the keyset cursor stays valid when older rows disappear.

### D3: Details

- `getAuditEventChanges` returns `AuditEvent` with `details`, `sourceIp`, `requestId`, `agentId`, `agentLabel`, `agentRun`, `chainSeq`, `recordHash` and `changes` in the order of `audit.event_changes.id`. An unknown ID answers 404.
- Each change carries `propertyDefinitionId`, `propertyName` (as stored; the client shows the current label when the definition exists), `isSystemField`, `oldValue`, `newValue`, `redacted` and the new `unreadable`. The rule per change, evaluated with `PropertyAccess.of(principal)` (works without `entity:read`; the account link gives the scope):

| Stored | Definition | Result |
|---|---|---|
| system field | – | values |
| plain, `propertyDefId` null, not a system field | – | values (no visibility can apply) |
| plain or encrypted | exists (also retired) and readable now | values; encrypted ones decrypted |
| plain or encrypted | exists and not readable now | `redacted: true`, no values (also a value stored as plaintext before the restriction) |
| plain | deleted (no row) | values: it was public when written |
| encrypted | deleted (no row) | `redacted: true`: no visibility rule can allow it; `PropertyAccess` treats unknown IDs as public, so this case is checked before it |
| encrypted, readable | key row missing or decryption fails | `unreadable: true`, no values, the rest of the event is returned; a failure other than a missing row is logged as a warning |

- "Readable now": `readableFor(propertyDefId, entity_id)` when the event has an `entity_id`, otherwise `readableWithoutEntity(propertyDefId)` (events of solutions without an entity, e.g. delta events): a `connection-scoped` value without an entity is readable only through the override.
- `entity:read` is not needed (owner decision). `AuditValueCipher` gets a public method that decrypts the old or new value of a change from event ID and property definition ID, so that `context` stays inside the audit layer.
- A value returned only through an override role writes one `property-override-access` (channel `audit-log`, page `0`, target `audit-event` with the event ID, per property `propertyDefId`, name and the `entity_id` of the event or none) through `OverrideAccessAudit` after the read, in its own transaction, as everywhere.
- `details` are returned as stored. The check of every writer (task 2.4, done for this design over all `new AuditEvent(` and `details.put` in `backend/src/main/java`) found no property value of an entity in `details`: changed values go through `AuditEvent.Change` and are encrypted when not public. `details` hold IDs, counts, reasons, names of objects (roles, catalogs and dashboards, also personal ones, diagrams, documents with `subjectName`, service accounts with old and new name), labels of second factors, IdP group identifiers, issuer URLs, settings values (spell checking and rendering URLs, policies) and lists of changed field names. No secrets (`docs/audit-event-catalog.md`, common fields). An auditor sees these by the owner decision (1). A test cannot tell a value from a name in `details`, so the rule stays a rule of the event catalog and of reviews; no writer needs a correction.
- Names of modeled persons: see D7.
- The client renders every stored string (`details`, `agentLabel`, names) as text, never as HTML.

### D4: Reading is recorded

- An authorized and valid `listAuditEvents` or `getAuditEventChanges` (after the permission check and the validation of the parameters, before the read) records the read once per session: in one transaction `UPDATE sessions SET audit_read_recorded_at = now() WHERE id = ? AND audit_read_recorded_at IS NULL`, and only when it changed a row, `audit.read` (`access`, `info`, `success`; target `audit-log`, no target ID, no details) with `AuditWriter.append`. A concurrent request waits for the row lock and then changes no row, so two requests write one event. The row is updated with a plain SQL statement before the event, so the lock order is session row, then `audit.chain_head`. A logout locks them the other way round (the revocation is flushed at commit, after `auth.logout`); a deadlock between the two is resolved by PostgreSQL aborting one, and an aborted read answers 500 and records nothing. This transaction commits before the read starts.
- A service account has no session (`OeaPrincipal.sessionId` is `null`): `OeaPrincipal` gets the component `accessTokenId`, set by `AccessTokens.authenticate` from `ValidToken.id`, and the mark is `access_tokens.audit_read_recorded_at` (one event per token of at most 900 s). The local administrator account has a session like a person.
- If the transaction fails, the answer is 500 and nothing is marked, so the next read records again.
- The read itself runs afterwards in its own read-only transaction; the event `property-override-access` follows in its own (D3). No step appends inside a transaction that has already appended and then calls `appendIndependently`: the new transaction would wait for the lock of `audit.chain_head` held by the suspended one.
- 401, 403 (audited as `authz.denied` as always) and 400 mark nothing. A 404 of an unknown event and a 503 of the time limit come after the record and keep it: the read was attempted. `searchAuditActors` records nothing (it returns names, no events).
- The pages of one browser window or one Electron window share the session, client and portal pages included; a login in Electron and another in a browser are two sessions with an event each.
- The first page contains the new event, because it is committed before the list is read.
- New columns: `sessions.audit_read_recorded_at TIMESTAMPTZ` and `access_tokens.audit_read_recorded_at TIMESTAMPTZ` in `V1__schema.sql`; `oea_app` already holds `UPDATE` on both tables.

### D5: Search of actors

`searchAuditActors` takes `q` (required, 2 to 100 characters after trimming; 400 naming `q` otherwise) and the optional `actorType` (`person`, `service-account` or `system-admin-account`; 400 naming `actorType` otherwise), and returns at most 20 actors of that kind ordered by name; the kind is filtered in SQL, so that 20 matching persons never hide a service account (the page always searches within the chosen kind, never client-side): persons and service accounts by `persons.name`, local administrators by `login_name`, whose name contains the text case-insensitively, with `%`, `_` and `\` taken literally, and only with at least one event (`EXISTS` on the indexes of D2). Each has `actorType`, `actorRef` and `name`; no e-mail address. The answer is a plain array, not a page. `system` and `unauthenticated` are fixed entries of the filter in the client.

### D6: Screen SCR-074 "Audit log"

- One route `/admin/audit-log` (name `audit-log`, a tab title in `ROUTE_TITLES`), entry `audit-log` of the menu group "Administration" with `has('audit:read')`. The menu bar shows the groups for every session, so the page is reached in the client and in the portal: a portal session (`portal:read` without `entity:read`) opens it in the portal frame, as SCR-073 is opened in both. A second route under `/portal/` would duplicate the page, and the pages under `/portal/` require `portal:read`, which an auditor need not hold. `portalTarget` does not redirect it.
- A person whose only role is `auditor` holds neither `entity:read` nor `portal:read`: after login the start page shows without frame and tabs, and the menu "Administration" offers the audit log, which opens there without frame (`MainWindow` renders the route directly). No redirect is added.
- Without `audit:read` the menu hides the entry, and the address opened directly shows the notice "no access" as `ServiceAccountsPage` and calls nothing.
- A table with time, actor, event, object, severity and outcome; the filters above it (period, actor with the search of D5 and the fixed entries, event types, category, severity, outcome), kept in the query of the route; "Load more"; "Refresh". The states loading, empty, empty with filters (with "Reset filters"), error and time limit are shown.
- A click or Enter on a row opens the details beside the list (stacked below it under 1,024 px), without leaving the list; one tab stop for the table, arrow keys move between rows. The details show the IP address, request ID, agent, chain position and hash under "Technical details" with `details` as a list of name and value; the changed properties with old and new value, "Restricted" for `redacted` and "No longer readable" for `unreadable`. No action changes anything. With `entity:read` the object of an entity event links to its history (SCR-026).
- Event types, categories, severities, outcomes, actor types and target types have texts in `en.json` and `de.json`. A unit test reads the headings ``### `type` `` (and the types listed in a heading) of `docs/audit-event-catalog.md` under "Event Types" and fails for a type without a text; at run time an unknown type is shown as stored. Property names and enumeration values use the label bundle.
- Times are shown in the time zone of the browser.
- SCREENS.md: SCR-074 is added (CA+WP, UC-23, should). SCR-054 ("Change history (read-only)", WP) is left unchanged; other documents use SCR-054 for a portal diagram view, a mismatch outside this change.

### D7: No names of modeled persons (owner decision 2026-12-31)

- `entity_name` is empty for a modeled person (ADR-033 §3), but the change of the system field `name` holds the old and new name in plain text, and some `details` hold the name of the object. An append-only record must not hold a name that later has to be erased (REQ-189).
- The change is still recorded, with the field `name` and without values (`old_value` and `new_value` empty, `plain`); leaving it out would hide that something changed. No column changes, so the hash chain is unaffected. The view shows "Not recorded" for the field `name` without a value on either side; a name is never empty, while an empty description of a new entity is stored without values too. The API needs no new field.
- One shared rule decides what a modeled person is, for `entity_name`, changes and `details` alike; every writer about entities uses it: create, update, batch, restore, undelete, delete, hierarchy, diagram co-editing, solution deltas (also proposed entities), go-live and documentation (`subjectName`).
- Values of other properties of a modeled person follow the visibility of the property, as before.

## Risks

- An auditor sees names of persons, names of objects in `details` and values of public properties and system fields of all entities, but no names of modeled persons (D7; owner decision; REQ-228 trade-off; D3). Restricted values stay protected.
- Four more indexes make every audit insert slower; the insert is serialized by the hash chain. The existing latency tests (`CatalogQueryLatencyIT`, `LoginLatencyIT`, collaboration latency tests) must stay green.
- A filter combination with few matches over seven years of events can approach the time limit; it answers 503 rather than blocking.
- The texts of all event types are a large part of the frontend work; the catalog test keeps them complete.

## Deviations and decisions during implementation

- `actorType` of `listAuditEvents` is an inline string enum, not `$ref AuditActorType`: the generated enum has no Spring converter for a query parameter, so every request with `actorType` answered 400.
- The 503 of the time limit reuses `CatalogQueryTimeoutException` and the property `oea.catalog.query-timeout`; its message mentions the catalog.
- A principal with neither a session nor an access token records every read (no mark to keep).
- `AuditValueCipher.forget()` is public so that a test can destroy a key row; the details of a change whose key row exists but whose ciphertext fails log a warning, a destroyed key row does not.
- Only the three declared paths answer 405 to other methods; `/audit/events/{id}` does not exist (404).
- The changes of an event are returned in stored order (plain before encrypted), which is the order of `event_changes.id`.
- D7 is one rule in `io.oea.audit.ModeledPersons` (a metatype named "person" or the configured person metatype), applied inside `AuditWriter`: for every event with an `EntityTarget` (`append`, `appendAll`) it determines the person entities with one query and leaves out `entity_name`, the values of the system field `name` and the detail keys `name` and `subjectName`; for events without entity target (solution deltas, go-live resolution, documentation) it applies the same rule when the details name the metatype (`metatypeId`) or the entity (`entityId`). Writers cannot forget it. The go-live resolution of a new delta and the reassignment of a document now add `metatypeId` to their details for this purpose. The local checks of `EntityWriter`, `EntityUndeletion`, `EntityHierarchy` and `EntityDeletions` were removed; `EntityDeletion` (go-live, solutions) had none and wrote the name. The entity history, the log of recent changes and the live hints read application tables or the event without names; no reader depends on the name in `audit.events` other than the audit log.
- System fields of a change are named by their key (`name`, `description`, `is_logical`, `parent_entity_id`) in every event, also for the delta of a solution (`SolutionDeltas.auditChanges` used the label of the field before); D7 matches on that name. The end-to-end tests (`ModeledPersonsEndToEndTests`, `CollaborationRepositoryTests`, `PlateauDocumentationTests`) prove it through the services and the API.
- The page shows system fields with texts of `auditLog.systemFields` and properties and enumeration values with the label bundle of the person (`GET /i18n/{locale}` needs only authentication, so a holder of `audit:read` alone reads it); without a label the stored name or value is shown.
- `searchAuditActors` takes the optional `actorType`; the page always searches within the chosen kind.
- The time limit shows the text `auditLog.timeout` (the audit log), not the text of the catalog.
