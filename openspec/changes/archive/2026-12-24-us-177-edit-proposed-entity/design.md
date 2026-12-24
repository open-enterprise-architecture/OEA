# Design

## Context

A delta `new` holds the proposed entity itself: metatype, name and description in `entity_deltas`, values in `entity_delta_property_values`. `SolutionDeltas.update` handles `modified` only. The client captures with `SolutionDeltaDialog.vue` and edits modifications with `SolutionModifyDialog.vue`, whose merge of concurrent changes (US-168) is written inside the component.

## Goals / Non-Goals

**Goals:** AC1 to AC6 of US-177, in a form US-174 can use in the panel.

**Non-Goals:** the panel itself, another metatype, presence for a proposed entity.

## Architecture Constraints

ADR-013 (contract first), ADR-022 (typed values), ADR-028 (layers), ADR-052 (`If-Match`). Only the stores of `core/solution` read and write the new columns.

## Decisions

### D1 – `updateSolutionDelta` replaces the content of a delta `new`

The same operation, `If-Match` and body (`SolutionDeltaUpdate`) as for `modified`. For `new` the body is the whole content, as in the capture:

| Part | Sent | Not sent |
|---|---|---|
| `name` | 1–255 characters, not blank | 422 naming `name` |
| `description` | at most 2000 characters | no description |
| value the caller may write | stored with the checks of a capture; empty removes it | removed |
| value the caller may read but not write | unchanged: stays; another value or a removal: 403, nothing stored | stays |
| value the caller may neither read nor write | 403 for every value, nothing stored | stays |
| stored value of a property that is no longer mapped | ignored, as in the capture | stays |

- The checks are those of the capture (`checkNew`): necessity, data types, problem and industry rule, snapshots of the solution. **Defaults are not applied**: a value the person clears stays empty, or is rejected when it is mandatory. The mandatory check ignores properties the caller may not write, as in the capture.
- How: `EntityValidator.check` puts the defaults over `stored` whenever `existing == null` (`EntityValidator.java:134`), and a delta `new` has no `StoredEntity` (its `id` is an `int`). The edit calls it with `existing == null`, so that `rules.writable(definition, null)` with `forWriter(PropertyWriteAccess.writer(access))` treats a property as in the capture, and with a new option that skips the defaults. `stored` holds only the values that stay (not readable, not writable and not sent or sent unchanged, not mapped); the sent list holds the rest. The mandatory check (`:177`), the problem rule and the industry rule then see the state after the edit. The unchanged values the caller may not write are taken out of the sent list before `PropertyWriteAccess.require`, as for `modified` (`SolutionDeltas.java:370`).
- A value the caller may not read is never compared with the one sent: 200 for the right guess and 403 for a wrong one would reveal it. The edit of `modified` compared it since US-168 and is corrected with it; the client never sends a restricted value.
- `connection-scoped` properties follow the rule for a delta without an entity: readable through an override role only (`PropertyAccess.readableWithoutEntity`), never writable (`PropertyWriteAccess.writer` with no entity, `require` without `externalId`).
- Another delta `new` of the solution with the metatype and the new name (regardless of case) answers 422 naming `name` with code `DELTA_EXISTS` and `deltaId`, as in the capture; the delta itself does not count, so a change of case only is accepted. A concurrent capture that wins the race (unique index) answers the same without `deltaId`.
- A request without a difference answers 200 and changes nothing: no new version, no editor, no audit event. Otherwise a save without a change would name a wrong last editor.
- A field error `properties[i]` names the index of the request, also when an unchanged value of a property the caller may not write was sent before it. The edit of `modified` counts wrong today in this case: the validator numbers the filtered list `sentProperties` (`SolutionDeltas.java:382`), while both dialogs map `properties[i]` to the list they sent (`SolutionModifyDialog.vue` `showRejection`). It is corrected with it by mapping the filtered index back.
- A delta `retiring` still answers 422 naming `deltaType`.

### D2 – Who proposed, who changed

`SolutionDelta` gets the required member `createdBy` (`EntityHistoryActor`), for every type. For a delta `new` it also gets `fieldEditors`: `[{field: name | description | property, propertyDefId, lastEditedBy}]`, one entry per field whose editor is known; empty for the other types, whose `changes` carry the person. A property the reader may not read gets no entry, like a redacted change.

*Alternative:* the person in `PropertyValue`. Rejected: the schema is shared by entity, details and portal, and does not cover name and description.

### D3 – Migration V77

`entity_deltas` gets `name_edited_by` and `description_edited_by` (nullable, reference to persons); `entity_delta_property_values.edited_by` (V76) is used for `new` as well. `GRANT UPDATE (name, description, name_edited_by, description_edited_by) ON entity_deltas` to `oea_app`, which may update only `updated_at`, `updated_by` (V27), `entity_id` (V35) and `version` (V60) today. The metatype stays without a grant. `entity_delta_property_values` needs no grant: the edit deletes and inserts the values, as for `modified` (`deleteValues`, `insertValue`). The delta row itself is updated, not replaced: `solution_documents.delta_id` cascades on delete (V58).

No other writer touches the new columns: the go-live writes `entity_id` and `version` (`GoLiveStore.setDeltaEntity`), the resolution of conflicts writes values of `modified` (`replaceField`, `touch`), a metamodel decision removes values and raises `version` (`DeltaValueStore.removeValues`), `RowVersions` reads and raises `version`. A value removed by a metamodel decision takes its person with it.

A capture names the capturing person at name, at a description that is not empty and at every value sent, not at a stored default: the request tells them apart, because the defaults come only from the validator (`EntityValidator.java:134`). Today the capture of a `new` stores no person at its values (`SolutionDeltas.java:319`). An edit names the editor at a field with another value and keeps the person of every other field. Rows from before stay `NULL` (not known); a notice needs a change made after the dialog opened, which has a person.

### D4 – Audit

`solution.delta-updated` with the changed fields, each with old and new value, through the encryption of `AuditWriter`; the details name the delta, the metatype, the new name and `fields`, as for `modified`. Today `fields` is written for `modified` only; it is added for the edit of a `new`, and capture and removal stay as they are. Rejected and unchanged requests write nothing. The event names the solution, so the event stream names it (`ChangeCollector`), without an entity.

### D5 – Order of locks and a go-live at the same moment

The go-live locks the solution `FOR UPDATE` (`GoLiveStore.java:89`), plans from the deltas it then reads and writes `entity_id` of each delta `new`. The edit locks the delta (`DeltaStore.lock`) and reads the status without a lock (`SolutionDeltas.java:352`). An edit that read the open status before the go-live committed is accepted; the go-live has read the old values, creates the entity with the old name, and its `setDeltaEntity` waits for the row lock of the edit. Capture and removal have the same race: a capture checks the status without a lock (`:268`), and the key check of its insert waits for the go-live and then succeeds, so a delta stays in an implemented solution and never goes live; a removal locks the delta (`Versions.check`) and deletes it after the go-live planned it, so an entity is created for a removed delta.

Capture, edit (both types) and removal therefore lock the solution `FOR SHARE` first, in place of today's `requireOpen`, then the delta. A write waits for a running go-live and then fails; a go-live waits for running writes and takes their result. Writes do not wait for each other at the solution. `oea_app` may take the lock: it holds `UPDATE (status)` on `solutions` (V35), and the solution documents take the same lock already (`SolutionDocumentStore.lockSolution`).

No deadlock, checked against every writer:

- Solution go-live, resolution of conflicts: solution, then deltas and entities, then the audit chain.
- Plateau go-live: every audit event locks the head of the audit chain (`audit.chain_head`, `FOR UPDATE`) until the commit. The go-live took its solutions one by one, so after the first solution it held the chain and waited for the second, while a write of a delta of the second held that solution and waited for the chain. It therefore locks all its solutions before the first event. Its plateaus are locked before, which no delta write locks.
- Solution documents: solution `FOR SHARE`, then the document; a document of a delta `new` waits at the key check of the delta, and no delta write waits for a document after it.
- Status and other changes of the solution: they update the solution row and lock no delta.
- Metamodel decisions (`SolutionImpact`): they lock deltas and no solution.
- Capture of `modified`: solution, then the entity `FOR SHARE`, the order of the go-live.

The order of the answers stays: 404, 403 for an account that is no person, 412, 409, 422. After waiting for a go-live, an edit or removal with the version read before answers 412 for a delta `new`, whose version the go-live raised, and 409 for the other types; a capture answers 409. The dialog reads the delta after the 412, finds its entity ID and shows the solution as completed (D6).

### D6 – The dialog

`SolutionDeltaDialog.vue` gets the optional property `delta`. With it, the title is "Edit proposed entity", the metatype shows as text and cannot be changed, and the fields start from the delta. A redacted value shows "Restricted" without an input and is never sent. A readable value the person may not write is sent unchanged; the server refuses another value with 403, which shows in the dialog as in the capture. Values without an input (a property that is no longer active) are sent as they are.

The concurrent part of `SolutionModifyDialog` moves into `features/solution/state/deltaEditing.ts` without a change of its behavior: base values and version, the merge with `mergeDelta` (which stays in `deltaMerge.ts`), notices with "Take over" and "Keep mine", the read on a hint of the stream (its own `useLiveView` with `busy` during load and save), three attempts on 412, removed delta, unseen conflict. Both dialogs use it; each supplies how a delta becomes fields, who edited a field (`changes` or `fieldEditors`) and when a read delta no longer fits (another type; for `new` an entity ID). What is not shared stays in `SolutionModifyDialog`: presence and the field markers of the persons (a delta `new` joins no room), the current values of the entity, and the concurrent first capture (`DELTA_EXISTS` with `deltaId`). The existing tests of `SolutionModifyDialog` and `deltaMerge` pass unchanged; they prove that the move changes nothing. US-174 uses the same module.

Special cases of a proposed entity:

- Removed meanwhile: the input stays, the dialog says so, and saving captures it again with its metatype.
- `DELTA_EXISTS` at the name: the message shows at the name. It is another proposed entity, so nothing is merged into it.
- Completed meanwhile (409): as in the capture, the page shows the solution as completed.
- Gone live (the read delta has an entity ID): handled as completed.

The list "Changes" offers "Edit" for `new` as for `modified` (`SolutionDeltas.vue` shows it for `modified` only today); both need `solution:write` and a solution that is not completed, the condition of today's column of actions (`canWrite` of `SolutionPage.vue`). The edit opens in the modal of the page, not in `SolutionDeltas.vue`, where the capture dialog lives: the state `modifying` (today `{ entityId: number; delta? }`, which has no entity for a `new`) becomes one state for the open edit dialog that names the delta type, and the page chooses dialog, title and description by it. The live view of the page waits while it is open (`busy` names `modifying`, `SolutionPage.vue:165`); one read follows when it closes.

Unsaved inputs of a closed tab (US-173): forms in a `UModal` are not registered, because the modal covers the window and its focus trap keeps tab bar, menu and logout out of reach (design D6 of us-173-work-area-tabs). The edit dialog is such a modal, like "Modify entity"; it registers nothing. The panel of US-174 will.

### D7 – History

`ProposedEntityHistoryPage.vue` shows "Proposed on <created> by <createdBy>" and, when the delta was edited, "last changed on <updated> by <lastEditedBy>". It stays one entry (REQ-212).

### D8 – What follows a changed proposal

Name, description and values of a delta `new` are read from the delta wherever they show; nothing copies them. Verified: browser (`SolutionBrowseStore`), baseline and diff (`SolutionLandscape`, `SolutionDiff`), details and the properties panel in the state of the solution (`SolutionEntityDetails`), mentions (`MentionStore`, resolved by delta ID; the stored name of a mention is only the fallback), solution documents (`coalesce(e.name, dl.name, d.subject_name)`; `subject_name` is written again at removal, `keepSubject`), the go-live (reads after its lock, D5). References point to entities only, so no value of another delta points to a delta `new`; the metatype does not change, so the collections of its documents stay. The order of the list "Changes" follows the new name.

Views that would become stale and are changed:

- The properties panel (`EntityProperties.vue`) and the details modal (`EntityDetailsModal.vue`) skip the live view for a proposed entity (`proposed` in `concerns`), because it could not change. They read it again on a hint that names its solution, as for an entity in the state of a solution; a removed proposal shows as not available, as a deleted entity does today.
- The history of a proposed entity (`ProposedEntityHistoryPage.vue`) reads again only when shown; it follows the same hint, and its tab title follows the name.

Not changed: other solutions that show the proposal (the baseline of a later plateau, their documents) are not named by the event of the edit and show the new name at their next read, as after a capture or removal of a delta `new` today.

### D9 – Version 1 is an entry (owner decision 2026-12-24)

An entity that was never changed showed only "No changes since creation". The creation happened at a point in time and is therefore an entry like any other, as for a proposed entity. The server already returns version 1; `EntityHistoryView.vue` drops the empty state (`unchanged`) and its text, and shows the entry, the state and the number of entries. "Compare" shows only when the entity has more than one version (`currentVersion` > 1), independent of the filters. "Show changes" is not offered for version 1 where the entry has nothing to expand (state in its own column); the portal keeps "Show complete state" there.

## Data Model

`docs/data-model.puml` and `business-objects/solution.md`: `name_edited_by`, `description_edited_by`, `edited_by` also for `new`, `updated_at` also for `new`, BR-06 also on update.

## API Changes

Delta of `api/openapi.yaml`: description and 422 of `updateSolutionDelta`; description of `SolutionDeltaUpdate`; `SolutionDelta.createdBy`, `SolutionDelta.fieldEditors`, new schema `SolutionDeltaFieldEditor`; `updatedAt` for `new`. No new operation, no new permission.

## Security

- Authorization as today: `solution:write` for the edit, `entity:read` for the read. AC5: 403, and the client offers no action.
- Property protection on this path (REQ-162): no value is changed, removed or revealed for a caller without the right; a 403 stores nothing. `fieldEditors` reveals no edit of a property the reader may not read.
- Limits: name 1 and 255 accepted, 0 and 256 rejected; description 2000 accepted, 2001 rejected; the size of the body as for every write.

## Risks / Trade-offs

- [The move of the merge into a module touches a tested dialog] → its tests stay unchanged and must pass.
- [Writes of deltas need a lock on the solution] → `FOR SHARE`, held for one short transaction; a status change or rename of the solution waits for it.
