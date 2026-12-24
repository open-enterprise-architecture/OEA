# Design

## Context

- `EntityProperties.vue` shows the selection read-only; `ObjectProperties.vue` shows a diagram, catalog or dashboard. Both stay mounted while the panel is collapsed.
- `EntityBatch.updateInTransaction` changes existing entities by ID with the version read: write protection, imported entities, version, open issues, values, history and one `entity.updated` per entity. A diagram save uses it. `patchEntity` is only planned in the contract and still describes 409 for a stale version, which ADR-052 replaced.
- `DiagramViews.details` computes per property `readable` and `writable`, and `nameWritable`. `getEntityDetails` does not.
- `SolutionModifyDialog.vue` and `SolutionDeltaDialog.vue` share `state/deltaEditing.ts`; the merge itself (`deltaMerge.ts`) knows only fields and strings.
- `select()` in `shared/state/selection.ts` replaces the selection at once and is called from names, explorer, lineage, canvas and history pages.
- The question about unsaved inputs (US-173) knows tabs only. When a session ends, tabs stay mounted, but the properties panel does not.

## Decisions

### D1: `patchEntity` with the write path of a diagram save

`PATCH /entities/{id}` takes `EntityPatch` (`name` 1 to 255, `description` up to 2,000, `properties` up to 500 entries `{propertyDefId, value}`) as `application/json`; it is no JSON Merge Patch, because `properties` is merged by definition and not replaced. A field that is not sent stays; an empty `value` removes the value. `If-Match` is required (428 without, 412 stale). The planned query parameter `version` and the 409 for a stale version go.

A service in `app/entity` opens the transaction and calls `EntityBatch.updateInTransaction` with one update. Order of the answers: 403 for a property the caller may not write, 404 for an unknown or deleted entity, 422 `IMPORTED_READ_ONLY`, 412, 409 `entity-blocked`, 422 for the values. The paths of the issues lose the prefix `entityUpdates[0].`, so that the client finds the field. A change without effect answers 200 with the same version, without history and audit. The answer is `EntityPatchResult` (`id`, `version`, `changed`, `warnings`); the client reads the details again, so that visibility and audit of the read stay in one place.

A connection is changed the same way (name, description, values), as in a diagram. A structuring aid is rejected as today.

Details of the contract and the answers (checked against `EntityBatch` and `ApiExceptionHandler`):

- Parameters as for `batchWriteEntities`: `IfMatchRequiredHeader`, `AgentIdHeader` and `AgentRunHeader` (ADR-033 §7: informational, stored as `agent_label` and `agent_run`); the service passes them as `AuditEvent.Agent`.
- Checks of the request alone come first, because they say nothing about stored state: 400 for an unreadable body, 413, 428, and the limits of the contract. The operation declares `@ContractViolationResponse(shape = BATCH_ERRORS, status = 422)`, so a name of 256 characters and 501 properties answer 422 `validation-failed` with `errors[]` (`name`, `properties`), the same shape as a rule of the metamodel.
- A malformed `If-Match` (ADR-052: 412) is not answered before 403 and 404; it counts as a version that matches nothing, so `currentVersion` shows only for an entity that exists and that the caller may write.
- Mapping of `updateInTransaction`: `PermissionDeniedException` 403 (audited as `authz.denied`); the issue `ENTITY_NOT_FOUND` 404 `not-found`, the same body for unknown and deleted; `IMPORTED_READ_ONLY` 422; `EntityVersionConflictException` 412 `stale-version` with `currentVersion`; `EntityBlockedException` 409 `entity-blocked`; the remaining issues 422.
- `MANDATORY_MISSING` carries the path `properties` and the name only in its message. When the request cleared a mandatory property at index `i`, the service names `properties[i]`, so that the message stands at that field; a mandatory value that was missing before and is not sent keeps `properties` and shows above the buttons with its name.
- No new guess oracle: a value the caller may write is always readable (read roles contain the write roles, `PropertyVisibility`; a connection-scoped value needs the scope for both), and mandatory and recommended values are checked only for writable properties. `PROBLEM_REQUIRED` and `INDUSTRY_REQUIRED` may name a property the caller cannot read when it is empty; that a value exists is already visible as a redacted entry of `properties` in every read, so the answer tells nothing new.

*Alternatives:* `batchWriteEntities` addresses entities by external ID, which most entities do not have, and has no version check. Writing fields one by one gives a version per field and no common check of mandatory values.

### D2: The details say what may be changed

`EntityDetails` and `SolutionEntityDetails` get `nameWritable` and `fields` (one entry per active mapped property: `propertyDefId`, `readable`, `writable`), as `DiagramEntityDetails` has them. The computation moves out of `DiagramViews` into one component that all three use.

- Repository: `entity:write`, not deleted, no structuring aid, not locked by its package, property writable for the caller.
- Solution: `solution:write`, solution neither `implemented` nor `archived`, not retiring, no connection, a proposal only in the solution that made it, not locked by its package. `solution.completed` lets the panel say why it is read-only.
- Portal: always `false`.

`SolutionEntityDetails.ownDelta` (`id`, `version`, `deltaType`) names the delta of this solution, so that the panel knows whether it captures or edits. The marks are hints for the client; every write checks again.

An unreadable property has `readable: false` whether or not it has a value, as the diagram already answers it. The panel lists it as "Restricted". This leaks nothing new: whether a value exists is already visible as a redacted entry of `properties`, and `readable` depends only on the caller and the property (and the scope for a connection-scoped one), not on the value. `writable` is never `true` without `readable`; the server derives it that way, so that the client never gets an input for a value it may not see.

Where the computation lives (checked against `CycleRules` and the `package-info` of the packages): a component `EntityFieldAccess` in `app.entitydetails`, which already depends on `app.entity`, `app.metamodel` and `app.security` and is used by `app.diagramview` and `app.solution`; none of them is used by it, so no cycle arises. It answers `nameWritable` and `fields` for the repository rules; `SolutionEntityDetails` in `app.solution` applies the rules of the solution on top (status, lifecycle, connection, proposal, `solution:write`). `DiagramViews.details` calls it instead of its own loop. The portal computes `readable` with its read access and sets every `writable` and `nameWritable` to `false` without calling it. Cost per read: the permissions of the principal and the rules of the metamodel once, the origin of the entity, which the details already read; no query per property.

- "Retiring" in a solution means the lifecycle `retiring` of the details, by an own delta or by a solution before it in the plateau; both make the entity read-only.
- `SolutionEntityDetails.version` stays the version of the repository entity (0 for a proposal); it is never sent to a delta.

### D3: `updateCatalog`

`PUT /catalogs/{id}` replaces name (1 to 255) and description (up to 1,000) with the checks of `createCatalog` and the rights of `updateCatalogColumns`, `If-Match` required, audit `catalog.updated` with the changed fields. A write without a difference keeps the version and writes no event. Diagrams use `updateDiagram`, dashboards `updateDashboard` with the unchanged scope.

The check of a unique name excludes the catalog itself, so that "Applications" can become "applications"; the name is stored trimmed as on creation. The catalog row is locked (`CatalogStore` `FOR UPDATE OF c`) before the version check and before the event. A personal catalog of another person answers 404, as its read does.

### D10: Locks before the first audit event

The trigger of the audit chain locks `audit.chain_head` with the first event of a transaction until its commit (ADR-033). A transaction that takes a further lock after its first event can therefore wait for one that holds that lock and waits for the chain: a deadlock, which PostgreSQL ends after a second with 40P01, answered as 500 today. `patchEntity` itself takes one lock, the row of the entity, before its event. Checked against the other writers of entities, three paths take locks after their first event and become far more likely to meet a write from the panel, which changes single entities often:

1. **Keys of locked entities.** `EntityStore.lockById`, `lock`, `lockAll`, `lockByExternalId` and `lockChildren` take `FOR UPDATE`, which also blocks the `FOR KEY SHARE` of a foreign key check. A diagram save that writes an entity first (event) and then inserts a shape, an edge or a connection referencing another entity waits for a panel write of that entity, which waits for the chain. Writes that only change an entity (batch, `patchEntity`, diagram save, parent, restore of a version, open issues, TRM) lock `FOR NO KEY UPDATE`: writers still exclude each other and `FOR SHARE` (deltas, parents), foreign key checks pass.
   **Deletions keep `FOR UPDATE`** (`EntityDeletions`, the structuring aid, the entities a go-live retires): creating a connection reads its ends without a lock (`EntityBatch.resolve`), and only the foreign key check of the uncommitted connection makes the deletion wait, so that its cascade sees the connection. With the weaker lock an active connection to a deleted entity could remain. The store offers both locks by name (for a change, for a deletion). A deletion meeting a diagram save can still deadlock as today.
2. **Diagram save with parents.** `DiagramViews.apply` writes the updated entities (events) and then sets parents: `EntityHierarchy.checkParent` locks the new parent `FOR SHARE` and `removeComposition` locks the automatic composition connection of the old parent. Both are taken now before the first event: the save collects the existing parents of `parentChanges` and `newEntities` and the automatic composition connections of the entities whose parent changes, and `updateInTransaction` locks them together with the updated entities in ascending ID order, without version or block check (a further list of IDs to lock). The later locks of the same rows return at once.
3. **Plateau go-live.** `PlateauGoLive.goLive` locks all solutions before the first event, but the entities of the second solution are locked in `goLiveOne` after the events of the first. It locks the entities of the deltas of all its solutions in ascending ID order before the first event; the locks of `goLiveOne` then return at once.

Single solution go-live, delta writes (solution `FOR SHARE`, delta, entity `FOR SHARE`, then event) and the standalone hierarchy writes (hierarchy lock, entity, parent, then events) already lock everything first. Tests (task 2.3) start the two transactions with a barrier after the first lock of one and show that both finish without 40P01.

### D4: One form, two targets

The panel has one form component with the fields of D2 (`PropertyInput`, `SpellTextarea`, limits of the dialogs) and an adapter for the target:

- **Repository:** sends the changed fields to `patchEntity`.
- **Solution:** without an own delta it captures `modified` (`createSolutionDelta`); with one it reads the delta, lays the changed fields over its changes and sends `updateSolutionDelta` with its version. A field set back to its recorded before value is left out. A delta `new` is sent complete with the changed fields laid over. Redacted values are never sent. If nothing is left to change, the message of the server shows with a link to the solution; the panel removes no delta. `DELTA_EXISTS` of a capture at the same moment reads again and edits that delta.
  - `updateSolutionDelta` replaces the changes of a delta `modified` (`SolutionDeltas.update`). The adapter sends the changes of the delta for the fields the caller may write, with the own fields laid over; a redacted change and one the caller may read but not write are left out, and the server keeps them (us-168 D6). A field not sent would otherwise be taken out of the delta.
  - The `If-Match` of the update is the version of the delta read whose changes the adapter lays over, never `ownDelta.version` of an older read and never `version` of the details; otherwise a change of another person made between the two reads would be dropped without a 412.
  - The base of the inputs is the state in the solution that the details show (with the own delta applied); the before values of the delta stay those the server records against the basis of the plateau.

The inputs show at once where the caller may change something; there is no edit mode to switch on, as in a diagram. "Save" and "Discard" show with the first change and stay visible at the lower end of the panel; Enter in a single-line input saves. Without any writable field the panel is the list of today, without inputs. A value the caller may read but not write is text.

### D5: Merge and notices

`mergeDelta` and the generic part of `useDeltaEditing` (base, own values, notices, "Take over", "Keep mine", three attempts, unseen conflict) move to `shared/editing/`; `deltaEditing.ts` keeps what concerns deltas and keeps its interface, so the specs of both dialogs pass unchanged. The panel uses the shared part: base is what was read, own is what the inputs hold, theirs is the new read. A hint of the live stream with unsaved inputs merges instead of replacing. A field both changed keeps the own value and shows a notice with the other value; the next save stores the own one.

The notice names the other person only where the answer already does (a delta). For an entity of the repository it shows the value without a name, because who changed a version is subject to the visibility settings of the history.

Expanding a collapsed panel that holds inputs reads once and merges in the same way; a read never replaces inputs.

If the entity was deleted, or left the content of the solution, the inputs stay with a message and saving is off. If a field with an input is no longer writable, the input stays with a message until it is discarded.

### D6: Messages at the field

`properties[i]` of a rejection is mapped back to the property that was sent at `i`; `name` and `description` to theirs; everything else, 403, 409 `entity-blocked` (with the names of the solutions), 413, 429 and an unreachable server show above the buttons. The first field with a message gets the focus. Inputs stay in every case.

### D7: Unsaved inputs of the panel

- `select()` and every other replacement of the selection ask a guard first. With unsaved inputs of another subject the question of US-173 shows with "Save", "Discard" and "Stay"; "Save" selects the new subject only after the save succeeded. While the question is open, a further click replaces the subject it will select. The action itself (opening a history, a catalog) is not held back, because it loses nothing.
- Selecting the same subject asks nothing. Collapsing the panel, changing tabs and navigating ask nothing and keep the inputs.
- Logout and leaving for a page without the frame include the panel in the question about all tabs, and `beforeunload` covers it.
- The inputs live in memory with subject, base and person. When a session merely ends, the panel unmounts and the same person gets selection and inputs back after logging in; the next read merges. A logout and another person clear them. They are never written to the storage of the browser.

Checked against the client code:

- `refreshSession` clears the selection today whenever `/me` answers without a principal, so also when a session merely ends or `/me` fails once (e.g. after `access_changed`). It changes: the selection and the inputs remember the `principalKey` of their person; they are cleared by `endSession` and when a known principal differs, not when no principal is known. Both are cleared before `session.me` is set to the other person, so that no frame shows the inputs or base values of the former person.
- The guard keeps its own pending target and does not go through `ask()` of the tab controller, which refuses a second question; a further click while the question is open changes the target. While a question of the tabs is open, a click on another subject with unsaved inputs leaves the selection as it is.
- The question of the logout and of leaving for a page without the frame (`confirmInputsLost`) gets a second source besides the tabs: the panel registers a handle in `shared/workspace/unsaved.ts` with name, `dirty` and `save`, shown as an entry "Properties panel" with the name of the subject.
- `beforeunload` is in `TabWorkArea`, which is unmounted on `/login`; the store of the inputs registers a listener of its own while it holds inputs, so that reloading on the login page after a session end asks too.
- Only replacements by the person ask: `select` with the key already shown (a new name), `releaseCanvas`, the republishing of a canvas while it holds the selection and the selection of the history page when nothing is selected never replace a subject with inputs of the panel and do not ask. Inputs in the panel of a diagram canvas are kept by the diagram and never ask.

### D8: Diagram, catalog and dashboard

`ObjectProperties.vue` shows inputs for name and description when the caller may change the object: a diagram with `entity:write`, a catalog by the rule of its page, a dashboard by `canEdit`. Same buttons, guard, merge and notices. A name already taken shows at the name. Open pages of the object and the explorer show the new name.

A diagram that is open in an editor keeps its unsaved shapes when its name changes in the panel: the page takes over name, description and version as after its own form.

The version of a diagram is shared by `updateDiagram` and `saveDiagramView`, that of a dashboard by `updateDashboard` and its layout and widgets, that of a catalog by name and configuration. After a save the panel announces the object, the version its save started from, the new version, name and description. A page that holds exactly the version the save started from takes over the three directly, also in an edit mode (the edit mode of a dashboard, a diagram with unsaved shapes), so that the own rename does not turn its next save into a 412. Every other page keeps its version and reads as for a hint of others, deferred while it is busy as today; its next save meets the conflict handling it already has. Taking over a newer version without that check could overwrite a change of another person made in between. In a collaboration session the layout is written without a version (`lockCurrent`); the page only takes over name and description and follows `diagramVersion` of the session.

### D9: Views show the saved change

The writer's views follow the live stream like those of everybody else. The lineage has no live view yet: it gets one for the entities it shows, keeping position and expanded levels. After a save the client also announces the change locally, so that the own views read at once and not only with the next hint. Affected: catalog, dashboard, lineage, history of the entity, details modal, solution page, explorer.

The local announcement is an event `changes` through `emitLive`, the path of the live stream, so that every view applies `concerns` and `busy` as for a hint of others: a catalog with an open dialog (whose dialogs are keyed by the catalog version) or a dashboard in edit mode defers it. The lineage of the web portal gets no live view (US-175).

## Security

- Authorization: `entity:write` (`patchEntity`), `solution:write` (deltas), the rules of D3 and D8. All checks are on the server; D2 is a hint.
- Property protection (REQ-160, REQ-162): an unreadable value is never sent to the client, never taken into the form and never sent back; a write to a protected property answers 403 before anything about version or value is said.
- 404 for an entity answers the same for unknown and deleted ones; `currentVersion` of a 412 shows only after the 403 and the 404 (D1).
- Inputs and base values of one person are cleared before another person's session is set (D7).
- Audit: `entity.updated` with old and new values as in every write path, `catalog.updated`; rejected writes as today.
- Limits: name 255, description 2,000 (catalog 1,000, diagram and dashboard as in their operations), 500 properties per request, body size as for all operations.
- No migration, no new permission, no new setting.

## Risks and Trade-offs

- **Inputs show without an edit mode:** a value can be changed by accident; it is stored only with "Save".
- **Two targets look alike:** the heading names the solution ("State in ..."), and in a solution the button says "Save in solution".
- **Double click with unsaved inputs:** the first click asks; the history opens nevertheless, and the selection waits for the answer.
- **Remaining deadlocks:** D10 corrects the paths found next to the panel's write (diagram save, plateau go-live, keys of locked entities); paths not checked line by line (content import, deletion and restore of a cascade, TRM) may still take a lock after their first event. A deadlock still ends one transaction with 500; the panel keeps all inputs and shows the message above the buttons (D6), and the next save works.
- **The same entity in the panel and in a diagram with unsaved values:** a save of the panel raises the entity version; the next diagram save answers 409 `entity-version-conflict` for that entity, as after a change of another person.

## Assumptions

- Naming the other person for a repository entity is not required by US-174 AC5 ("a notice names the other value").
- An entity with missing mandatory values must be completed when it is changed, as in a diagram.

## Deviations found during implementation

- **D10, discriminating tests:** the barrier tests of `EntityPatchTests` (a change against a shape, a connection endpoint and a parent reference written by a concurrent transaction) fail with 40P01 when `lockById` is `FOR UPDATE` and pass with `FOR NO KEY UPDATE`. The tests of `DiagramNestingTests` for a diagram save with a panel change of a parent or a composition child pass with and without `parentLocks` and with and without the lock strength: with `FOR NO KEY UPDATE` no deadlock arises on those paths in the scenarios that could be built, so these are regression tests of the behavior and not proofs of the fix. `PlateauGoLiveTests` has a barrier test for a running change of an entity that a second solution of the plateau modifies; it fails with a lock timeout when the entities are not locked before the first event.
- **Properties of the panel's metatype:** the form reads the metatype of the entity (for the property definitions and their order) only when at least one field is writable; a read-only panel shows the values of the details and reads nothing more.
- **Repository notice without a person:** the notice of a changed field in the repository shows the value but no name, as the assumption above allows; in a solution the person of the delta change is named.
- **Version takeover of a page (D8):** a page takes name, description and version over only when it holds exactly the version the panel's save started from; a page with another version keeps its own and reads with the next hint, so that it never overwrites a change of someone else. The announcement is `shared/editing/objectSaved.ts`, which the three pages subscribe to.
- **Explorer name:** `renameInNavigation` in `shared/state/navigation.ts` renames diagram and catalog entries of the loaded tree and browser categories in place after a save.
- **Conflict in a solution (D4, D5):** the save compares the version of the delta it reads with the one the panel read; when they differ it reads the details and merges first, so that a change of the same field by someone else shows before it is overwritten. A delta that was removed meanwhile is captured anew while the entity is still part of the solution.
- **Input without the right to change it any more:** a save stores the other fields and keeps this one as an unsaved input until it is discarded.
- **Metatype not readable:** when the read of the metatype fails, the values show as text and the next read tries again; values without an active mapping always show as text.
