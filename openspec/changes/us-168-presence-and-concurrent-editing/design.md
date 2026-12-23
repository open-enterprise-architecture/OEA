# Design

## Context

US-161 built the collaboration session of a diagram (`PresenceRegistry`, `CollaborationSweep`, `CollaborationColours`, `CollaborationController`): handshake as a contract operation, ping every second, limits, sweep for session, permission and object, close codes. Registry, handler and sweep are interwoven with the operation log, the versions per author (`onAuthorLeft`, `DiagramVersions.closeDue`), `canEdit`, value tokens and replay. US-167 built the event stream with identifiers only and `useLiveView`. `updateSolutionDelta` needs `If-Match`, answers 412 for another version and replaces all changes (a field not sent leaves the delta; a change the editor may not read and does not send stays as recorded, `SolutionDeltas.update`). `createSolutionDelta` answers a duplicate with 422 `INVALID_VALUE` on `entityId` and the text "A delta already exists for this entity in this solution", without the existing delta. No operation reads one delta. `SolutionModifyDialog` shows `StaleVersionNotice` on 412 and the input is lost when the person reloads. Events with target type `solution` cause no hint today (`ChangeCollector`); `documentation.*` of a solution document cause a hint for their entity only.

## Goals / Non-Goals

**Goals:** presence in the views of US-168; the edited field in the dialog "Modify entity"; merge per attribute with the own value winning; solutions live.

**Non-Goals:** offline (7c), documents (8), co-editing of dashboards, plateaus, the dialog "New entity".

## Decisions

### D1 – A presence connection per open object

Four handshake operations with typed path parameters, one tag `Presence` (one generated `PresenceApi`, one controller), one subprotocol `oea.presence.v1` and one set of message schemas:

| Room | Operation | Path | `x-oea-authorization` |
|---|---|---|---|
| `entity` | `joinEntityPresence` | `GET /entities/{id}/presence` (`EntityDetailsIdParam`) | `anyOfPermissions` `entity:read`, `portal:read` |
| `catalog` | `joinCatalogPresence` | `GET /catalogs/{id}/presence` (`UuidIdParam`) | `anyOfPermissions` `entity:read`, `portal:read` |
| `dashboard` | `joinDashboardPresence` | `GET /views/dashboards/{id}/presence` (`UuidIdParam`) | `anyOfPermissions` `entity:read`, `portal:read` |
| `solution-entity` | `joinSolutionEntityPresence` | `GET /solutions/{id}/entities/{entityId}/presence` (`UuidIdParam`, `entityId` integer ≥ 1) | `permissions` `entity:read` |

Each is implemented as `getDiagramCollaboration`: the controller of the generated operation performs the upgrade, so the filter chain, the authorization and the rate limit apply; the checks and their order are those of D1 of us-161-collaboration-presence (service account 403, `Origin` 403 `csrf-rejected`, off or unknown 404, no upgrade or no subprotocol 400).

Alternative: one operation `GET /presence/{objectType}/{objectId}` with `<solution UUID>:<entity number>`. Rejected: an untyped string ID that the contract cannot validate (the conventions require the shared ID parameters), and one `x-oea-authorization` for objects with different permissions.

Client and portal join the same room, so a reader of the portal and an editor see each other (owner decision). The views join as follows:

- `entity`: the entity details (SCR-012) in the repository state and the portal entity page (SCR-051). Not the details panel of a diagram canvas: the diagram session already shows who is there.
- `solution-entity`: the dialog "Modify entity" and the entity details in the state of a solution for an entity of its content. A proposed entity (delta `new`) joins no room. Only the dialog sends and shows field markers.
- `catalog`, `dashboard`: the catalog page, the dashboard page and their portal pages.

Alternative: presence over the event stream with a heartbeat by REST. Rejected: the stream is shared by all tabs of a browser and one-way, a heartbeat of every open view would cost a request every 2 s to keep the 5 s of REQ-197, and the liveness check exists for WebSocket. Alternative: one multiplexed connection per browser. Rejected: one connection per object keeps join, authorization and leave simple.

### D2 – Who may join

Joining needs the permission to read this very object, by the rule of its REST reads in the client or in the portal, whichever the principal can use (no channel parameter):

- `entity`: an entity that exists and is not deleted. Holders of `entity:restore` who view a deleted entity join no room (404).
- `catalog`: `entity:read` and `Catalogs.get` (an instance catalog or the own personal one), or `portal:read` and an instance catalog.
- `dashboard`: `entity:read` and `Dashboards.get` (shared, own, or another person's personal one for holders of `settings:manage`), or `portal:read` and `Dashboards.getForPortal` (shared or own).
- `solution-entity`: an existing solution and an entity of its content by the rule of `getSolutionEntityDetails`; a completed solution is joinable, its dialog is not offered.

Missing permissions answer 403 through the contract. An object that does not exist and one that may not be read answer 404 alike, as the REST reads do (`findVisible`, `Dashboards.visible`, the 404 of the entity reads). A service account gets 403.

The sweep runs every second as D5 of us-161, with one query per room type for all objects held, not one per connection, through the features that own the objects (D4): the existing, non-deleted entity IDs; the catalogs and dashboards with scope and owner; the existing solutions with the existence of the entity. Permissions come from `PermissionResolver` per principal, as in the diagram sweep. Access is then decided in memory with the rules above. The content of a solution (plateau layers) is checked at the handshake only; an entity that leaves the content later is found by the next read or save of the view. A catalog or dashboard that becomes unreadable for a participant ends only that connection (4403); a deleted object ends all of them (4404).

### D3 – Messages

Server: `welcome` (own participant, others with their focus), `joined`, `left`, `focus` (`participantId`, `field` or null). Client: `focus` (`field` or null), accepted in `solution-entity` only; elsewhere it counts as invalid. `field` is `name`, `description` or `value:<propertyDefId>` with a UUID; any other value is invalid. The text typed is never sent.

A `value:` marker goes only to participants who may read the property of this entity (`PropertyAccess.Snapshot.readableFor(propertyDefId, entityId)`: read roles, the override role list and the scope of a `connection-scoped` property), in `focus` and in `welcome`, and is dropped for the others. The snapshot is kept per connection and renewed by the sweep, so a change of roles or visibility takes effect within 5 s (REQ-203 AC4) and a marker costs no query; the scope of the one entity of the room is memoized in the snapshot.

Frames are at most 1,024 bytes; invalid messages (the 10th closes), slow consumers and close codes as in us-161. At most 10 `focus` messages per second and connection are relayed; of the excess, the latest is sent at the end of the second, so the marker never stays wrong.

Limits: 50 participants per object, the 51st gets 1013 `object-full`; 1,000 presence connections per instance (`oea.presence.max-connections`, 1 to 10,000, startup fails outside), separate from the 500 of diagrams, the 51st or 1,001st gets 1013 and the view retries after 30 s. `oea.presence.enabled=false` answers 404 and the views work without presence.

A `focus` message counts as activity of the login session; an open connection and the handshake do not (REQ-165), because a client reconnects without user input.

### D4 – Module boundaries

`app/presence/` gets its own registry, handler, connection and sweep. The diagram session keeps its behavior: its registry and sweep carry operations, versions per author, `canEdit` and value tokens that presence does not have. The module cut of ADR-051 holds for every part of this change (owner instruction 2026-12-23):

- **Tables stay with their owner.** There is no `core/presence` store: presence owns no table. The existence, scope and owner of the objects held come from batch reads of the owning stores (`core/entity`, `core/catalog`, `core/dashboard`, `core/solution`).
- **Read rules stay with their feature.** Catalogs, dashboards, entities and solutions each offer a public method in `app/<feature>` that answers for a set of IDs which exist and, for given permissions, which a principal may read. Their own reads and presence use the same rule, so the two cannot drift apart. `app/presence` contains no rule on scopes or owners.
- **Common types are neutral.** The palette (`CollaborationColours`) and `Participant` move to `app/shared`, which depends on no feature; the diagram session and presence use them from there. `app/presence` does not depend on `app/diagram`, nor the other way round. The header checks of the handshake are a small helper in `api/`, used by both controllers.
- **Hints.** `app/live` asks the store of `core/solution` for the other solutions with a delta of an entity; `LiveStore` gets no SQL on solution tables.
- **Deltas and audit.** `edited_by` is read and written only by the stores of `core/solution`; `app/solution` computes the changes and hands them to `audit`, which knows nothing of solutions.

Dependencies: `api/presence` → `app/presence` → `app/entity` or `app/entitydetails`, `app/catalog`, `app/dashboard`, `app/solution`, `app/metamodel`, `app/security`, `app/shared`. Only `api/presence` and `config` depend on `app/presence`. New ArchUnit rules enforce it: `app/presence` depends neither on `core` nor on `app/diagram`, `app/diagram` not on `app/presence`, and no other feature of `app` on `app/presence`. The new classes have names of their own (`ObjectPresenceRegistry`, …), because two components named `PresenceRegistry` would clash as Spring beans.

Frontend: the palette, avatars and initials (`colourVar`, `initials`, `MAX_AVATARS`) move from `features/diagram/collab/presence.ts` to `shared/presence`; a shared participant list (avatars, "+N", one entry per person) is used by the new views. `DiagramParticipants` keeps its own list, because it shows other things (the own person marked "you", one entry per connection, status texts, the limit message); it takes the palette, the initials and the number of avatars from `shared/presence`. `shared/presence` and `shared/live` import nothing from `features/`; the merge of a delta lives in `features/solution`.

### D5 – Hints for solutions

`ChangesEvent` gets `solutions` (UUIDs, at most 200; above, `all` as for the other kinds). The property is required in the schema; a client of today ignores it, because `sse.ts` checks only `type`. The collector names:

- the target of every committed event with target type `solution`: `solution.created`, `solution.delta-added`, `solution.delta-updated` (also the resolution of field conflicts in `SolutionGoLive`), `solution.delta-removed` (also the removal by a metamodel change in `SolutionImpact`), `solution.went-live`, `solution.open-issues-resolved`;
- the `solutionId` of the details of `documentation.*` (solution documents, their conflicts and `documentation.taken-live`), in addition to the hint for the entity of today;
- the `solutionIds` of the details of `plateau.went-live`;
- once per batch in the hub (as `LiveStore.diagramEntities`), the other active solutions that hold a delta of an entity named in the details of a delta event, because their conflicts change (US-044).

Recipients: holders of `entity:read`, as `getSolution` and `listSolutionDeltas`; the portal has no solution page.

The solution page (deltas, conflicts, baseline, status) reads again by the rules of `useLiveView` for a hint naming its solution, an entity it shows (the rows of the shown baseline page and the entities of the loaded deltas, so a go-live of another solution reaches it through the entity hints), `all`, `metamodel_updated` and `access_changed`. The entity details in the state of a solution read again for a hint naming the solution or the entity. While the dialog "Modify entity" is open, the page behind it waits (`busy`); the dialog reads its delta itself (D6).

### D6 – Merge in the dialog

Contract additions:

- `getSolutionDelta`, `GET /solutions/{id}/deltas/{deltaId}`, `entity:read`: one delta as in the list, redacted the same way, with `ETag`; 404 for an unknown solution, an unknown delta and a delta of another solution.
- The duplicate of `createSolutionDelta` keeps 422 and the text, gets the code `DELTA_EXISTS` on `entityId` (on `name` for a `new` delta) and the extension member `deltaId` of the existing delta in `SolutionValidationProblem`. A caller with `solution:write` may read the deltas anyway, so `deltaId` reveals nothing new.
- `SolutionDelta.lastEditedBy` and `SolutionDeltaChange.lastEditedBy` (D7).

The dialog keeps three states per field: base (the delta as read last; before a delta exists, empty), own (the input) and theirs (the delta as read now). It reads the delta with `getSolutionDelta` on a hint naming the solution (only when it has a delta ID), and after a 412, a 404 or the 422 `DELTA_EXISTS` on save. It then decides per field:

- own unchanged: theirs is taken over and highlighted;
- theirs unchanged: own stays;
- both changed to the same value: nothing to do;
- both changed to different values: own stays, the notice of D7 appears.

A field that was in the delta and was removed by the other person counts as changed. A redacted change is never shown, never merged and never sent; the server keeps it as recorded (requirement "Edit a modification").

The other person may have changed a property that this person may read but not write. Today `updateSolutionDelta` answers 403 when such a value is sent (`writeAccess.require` on every sent property) and drops the change when it is not. Therefore the server compares with the recorded change first: a recorded change of a property the editor may not write stays as recorded when it is not sent or is sent with the recorded after value; only another value answers 403. These properties are taken out of the input before the write check and the validation and are added as the hidden changes of today. A recorded change of a writable property that is not sent still leaves the delta.

Saving sends the merged fields, the taken-over ones included (replace semantics), with the version read last. After a 412 the dialog reads, merges and saves again without asking, unless the merge yields a notice the person has not seen yet: then it stops once and shows it, and the next save stores the own value. It gives up after 3 attempts in a row with the stale-version notice of today. On the 422 `DELTA_EXISTS` of the first capture (AC6) it reads the delta named by `deltaId`; if that one is `modified`, it merges and continues with `updateSolutionDelta`, if it is `retiring`, it keeps the input and shows the message of the 422. If the other person removed the delta (404), the input stays, the dialog says so and saving captures it again with `createSolutionDelta`. If the solution was completed (409), today's message stays.

The server keeps its rules: `If-Match`, 412 and one delta per entity stay, so no client can overwrite unseen. The merge is on the client because only it knows what the person changed. Other screens keep the conflict notice of ADR-052; requirement "Conflict on the screen" names the exception.

Alternative: a server-side merge per attribute with base values in the request. Rejected: a second write path next to `If-Match`, and the notice needs the client anyway.

### D7 – The notice

At the field: "Franz Muster saved another value: …" with the actions "Take over" and "Keep mine". The name is the person who last changed this attribute (owner decision 2026-12-23: a column, because several persons saving within seconds is normal when working together; the last save wins).

`entity_delta_property_values` gets `edited_by` (nullable, a reference to the person like `entity_deltas.updated_by`; migration V76). A capture sets the capturing person on every row. `updateSolutionDelta` deletes and inserts the rows, so it takes `edited_by` over from the recorded row when the after value is unchanged (also for hidden changes and those the editor may not write) and sets the editor for an added or changed one; the resolution of conflicts follows the same rule. Rows from before the migration stay NULL: who changed them is not known, and a notice needs a change made after the dialog opened, so it never meets one. The contract gets `SolutionDeltaChange.lastEditedBy` (`EntityHistoryActor` or null; null for a redacted change).

`SolutionDelta.lastEditedBy` (`entity_deltas.updated_by`, else `created_by`) stays for the one case without a row: the other person took the attribute out of the delta. The notice then names this person only when the version is exactly one above the base, so it was the only save in between; otherwise it says without a name that the change was withdrawn. A wrong name is never shown. Without an action the own value wins on save. The replaced value is in the audit trail (D9). The notice stands at the field and is linked to the group of the field with `aria-describedby`; a polite live region says that it appeared. After an action the focus returns to the input. The value of a reference is shown by its name.

### D8 – Display

A participant list as in the diagram header in the header of catalog, dashboard, entity details, the portal pages and the dialog: up to 5 avatars, then "+N"; one entry per person (person ID, or the local system admin account) even with several tabs. Alone, no list is shown. The marker of a field is an outline in the colour with the name as text, so colour is not the only carrier (WCAG 1.4.1). Without a connection the list disappears; the view shows no error, because it works without presence. A tab hidden for 60 s leaves and joins again when visible. Reconnects wait 1, 2, 4, 8, 16, then 30 s; 4401, 4403 and 4404 stop until the view is opened again.

The portal's content security policy has `connect-src 'self'`; CSP Level 3 matches `wss:` and `ws:` of the own host with `'self'`, and the task checks the handshake from the portal in a browser test; if a supported browser refuses it, the own origin with `wss:` is added to `connect-src`.

The highlight of US-167 stays neutral: hints carry no author (D2 of us-167), and the version history names the author.

### D9 – Values in the audit trail

The events `solution.delta-*` name the person but no values, and `fields` of `solution.delta-updated` lists every field of the delta, not those of this save. With "the last save wins" the overwritten value would be gone and nobody could tell who saved what (owner decision 2026-12-23).

The events therefore write their changes to `audit.event_changes`, through the encryption of `AuditWriter` that entity writes use (properties not `public` are stored encrypted). The old value is the one that applied in the solution before the save (the recorded after value, else the before value), the new value the one that applies after it (the after value, or the before value for an attribute taken out). A change is written only when the two differ; `fields` in the details names the same attributes. This holds for capture, edit, conflict resolution and removal of a delta (after value to before value); a delta `new` records its name, description and values from none on capture and to none on removal. A delta `retiring` has no values.

The event keeps its target `solution` and gets no entity target, so it does not appear as a change of the entity, which is unchanged until the go-live. Hints of the event stream still carry identifiers only. Values a metamodel change removes from deltas (`removeValues`) are not part of this change. The audit trail is a record, not the source of the notice: that one reads `edited_by` (D7).

## Data Model

New nullable column `entity_delta_property_values.edited_by` (V76), in `docs/data-model.puml` and `business-objects/solution.md`. No new audit event type.

## Risks / Trade-offs

- [Portal readers see names of editors] → owner decision of 2026-12-23; only people with the object open are shown.
- [Many open views hold connections] → one per visible object, limit per instance; a hidden tab leaves after 60 s and joins again.
- [Two persons keep overwriting the same field] → each save shows the notice to the other; the audit trail holds every value with its author (D9).
- [Size: four handshake operations, a registry, solution hints, a delta read and the merge] → the tasks keep presence (2.1 to 2.5, 3.1, 3.2) and the delta work (1.2, 2.6, 2.7, 3.3 to 3.5) apart, so each part can be reviewed on its own in the one pull request.
