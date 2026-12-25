---
title: Solutions
covers:
  screens: [SCR-060, SCR-061, SCR-062, SCR-063, SCR-064]
  stories: [US-038, US-039, US-040, US-041, US-042, US-043, US-044, US-152, US-153, US-155, US-157, US-158, US-168, US-169, US-177]
---

# Solutions

A solution is the container of a change initiative, such as a new module, a replaced interface or a platform migration. It states in its **architecture vision** what the initiative wants to achieve and what it covers, so that everyone involved has the same picture. The solution also holds the planned changes to the landscape: the entities the initiative introduces, the ones it modifies and the ones it retires.

You need the permission `entity:read` (for example the role `viewer`) to see solutions. To create one, you need `solution:write`: the roles `solution-architect` and `enterprise-architect` hold it (see [Roles and permissions](../administration/roles-and-permissions)).

## Create a solution

1. Choose *Solutions* in the menu *Solutions*, then *New solution*.
2. Fill in the dialog *New solution*:

   | Field | Meaning |
   |---|---|
   | Name | required, up to 255 characters; unique within the instance, regardless of upper and lower case and of spaces at the start and end |
   | Architecture vision | optional, up to 2000 characters: the goal, the scope and the rationale of the initiative. Line breaks are kept |

<Screenshot name="solution-create" alt="Dialog New solution with name and architecture vision" />

3. Choose *Create solution*. The page of the new solution opens.

If the name is already taken, the dialog says so, for example "Name 'ERP Extension Logistics' is already taken"; choose another name. Without `solution:write`, you see the solutions but not *New solution*.

When [plateaus](./plateaus) exist, the dialog also offers a **target plateau**. Without one, the solution is created in **project mode** and starts from the current repository. With one, it works toward that plateau and starts from its predecessor, which the dialog shows; its baseline is then the [basis](./plateaus#basis) of the plateau. The plateaus of a solution cannot be changed later.

A new solution has the status *Draft*, and you are its owner. Its page names its mode, and in plateau mode its start and target plateau.

## View solutions

The page *Solutions* lists every solution with its status, owner and creation date, ordered by name:

<Screenshot name="solutions" alt="List of solutions" />

Open a solution to see its architecture vision, its changes and its baseline:

<Screenshot name="solution" alt="Page of a solution with owner, creation time, architecture vision, changes and baseline" />

The name, the vision and the status of a solution cannot be changed yet.

## Baseline

The area *Baseline* of a solution shows the current IT landscape the initiative builds on: every entity in the repository today that is not deleted, with its name and metatype, ordered by name. Connections such as data flows are not listed. The baseline is read when you open the solution, so it always shows the repository as it is now.

- **Search:** type a part of the name, up to 255 characters; upper and lower case do not matter.
- **Filter:** choose a metatype to see only its entities.
- **Pages:** the baseline shows 50 entities per page.

If the repository holds no entities yet, the area says "No entities in the current landscape – you can only create new entities". If only your search or filter matches nothing, it says so instead.

For a solution that works toward a plateau, the area names the basis of the plateau. With the basis "content of the predecessor", it marks entities that a solution of the predecessor retires (*Retiring by …*) or proposes (*Proposed by …*); a proposed entity offers no action. The comparison and the go-live of a single solution still compare with the repository, so the changes of the predecessor appear there as changes made after the capture until the predecessor goes live.

## Changes

The area *Changes* lists what the initiative changes in the landscape: new entities first, then modified entities with their number of changes, then the entities it retires, each by name. It shows 50 changes and the total; *Load more* adds the next 50. With `solution:write` you add and remove changes in every solution, not only in your own.

- **Modify an entity:** choose *Modify* in its row of the baseline. The dialog *Modify entity* shows each field with its current value and an input for the new one: the name, the description and the properties. Enter only what changes; clearing a property removes its value. The current values are recorded as the values before the change when you save, and they stay as recorded even if the catalog changes later. A field you enter with its current value is not a change, and a modification needs at least one change. The entity appears in *Changes* as *Modified*, and its baseline row shows *Modified*.
- **Edit a proposed entity:** choose *Edit* in the row of a *New* change. The dialog *Edit proposed entity* starts from the proposal: the metatype is shown and cannot be changed, and the name, the description and the properties can. What you save replaces the whole proposal, so a cleared property or description is removed. A property you may not read shows *Restricted* without an input; it stays as it is. A value you may read but not write stays as it is too, and you cannot change it. Saving without a difference changes nothing. The history page of the proposed entity names who proposed it and who changed it last; the audit trail records each save with the old and the new value per field. If someone else saved the proposal meanwhile, or removed it, the dialog behaves as described in *Edit together*. A proposal that went live meanwhile can no longer be edited.
- **Edit a modification:** choose *Edit* in its row of *Changes*. The dialog starts from the new values; what you save replaces them. A field that was already part of the modification keeps its recorded value before the change. A change of a restricted property you may not read stays as it is. If someone else saved the same change meanwhile, the dialog merges both, see *Edit together*.

- **Edit together:** when several people edit the same entity in a solution, the dialog shows their avatars in the header and marks the field another person is typing in with their name and color; what they type is never shown before they save. When another person saves, the dialog reads the change and merges it: a field you did not touch shows their value, and a field you changed stays yours. If both of you changed the same field, your input stays and a notice at the field names the person who changed it and their value, with *Take over* and *Keep mine*; saving stores your value, so the last save wins. If the other value arrives only while you save, nothing is stored yet: the notice appears first, and you save again. If another person captured a modification of the same entity first, your save adds your changes to that modification instead of failing. If the other person retired the entity in the solution, the dialog says that a change exists already. If the change was removed meanwhile, the dialog says so and saving adds it again. The notice names the person who last changed that attribute; when it cannot say who, it says only that the attribute was changed. The dialog never discards what you typed. If the change was saved by others three times in a row while you save, the dialog shows *Changed by someone else meanwhile*; save again, or choose *Reload* to discard your input. The audit trail holds each save with the person, the time and, per attribute, the old and the new value; restricted values are stored encrypted. The page of the solution reads the changes of others within about 2 seconds, and waits while a dialog is open.
- **Retire an entity:** choose *Retire* in its row of the baseline. The entity appears in *Changes* as *Retiring*, and its baseline row shows *Retiring* instead of the action.
- **Create a new entity:** choose *New entity* and fill in the dialog: the metatype, a name of up to 255 characters, an optional description of up to 2000 characters, and the properties of the metatype. Properties marked as required need a value. The new entity is not written to the repository yet: it enters the repository with the go-live of the solution, and until then it is not part of the baseline.
- **Spell checking:** in the dialogs *New entity*, *Edit proposed entity* and *Modify entity*, the description and each property of the data type *text* are checked as in the details of an entity: the browser marks misspelled words, and with a LanguageTool server set up (see [Spell checking](./entity-documentation#spell-checking)), the findings are underlined and a click shows the suggestions inside the field. Escape closes the suggestions only; the dialog stays open.
- **Remove a change:** choose *Remove* in its row and confirm. A retired entity can then be retired again, for example after a mistake.

The rules:

- A solution holds one change per entity: the same entity cannot be retired twice or both modified and retired, and two new entities of the same metatype cannot have the same name (upper and lower case do not matter). Another solution can change the same entity; both then show a warning (see [Parallel changes](#parallel-changes)).
- A value must fit its property, for example a whole number for an integer property, and the value of a required property cannot be removed. If a value is rejected, the dialog shows why at the field.
- A restricted property can only be set if one of your roles may write it (see [Property visibility](../administration/property-visibility)). A connection-scoped property cannot be set for a new entity, because its connections do not exist yet; for an existing entity, the entity must be in your scope. Values you may not read appear as hidden.
- A solution can hold any number of changes.
- An implemented or archived solution is completed: it cannot be changed, and its changes stay as they are.

## Changes without a connection {#offline}

If the connection or your session is lost while you change a solution, OEA keeps the change on your device and sends it when the connection is back. This works for people with `solution:write`, in the dialogs *New entity*, *Edit proposed entity* and *Modify entity*, in the properties panel of a solution and for *Retire* and *Remove*. Nothing is kept for a change that the server answers, for example one that is refused as invalid, and nothing is kept for the repository state: there, saving without a connection shows that the server cannot be reached and keeps your input in the panel.

- **What you can open:** only what this window has read before: the entities you looked at, the metatypes and the entities of the baseline pages you opened. Reference properties then offer only the entities known on the page, with a note. An entity you never opened says that it needs a connection.
- **What shows:** a kept change is marked *Not transferred* in *Changes* and in the baseline (*Retirement not transferred*, *Removal not transferred*), and the properties panel shows the same badge. Each marker is text, never only a color. The status line under the menu bar says *Offline – N changes kept on this device* with a link to the solution, and *Session ended – N changes kept on this device* with *Log in again* after your session ended. *Go live* is disabled while changes are kept, and the comparison names them.
- **Changing the same entity again** opens it with your kept values and changes the kept change instead of adding another one; *Edit* in its row does the same. *Discard* in its row removes a kept change after a confirmation, and nothing is sent. *Remove* of an entry with a kept edit replaces the edit.
- **Checks before keeping:** the name is required and has up to 255 characters, the description up to 2000, required properties need a value, a save needs at least one difference, and a proposed name must not exist already in the solution for the same metatype (upper and lower case do not matter). At most 5,000 changes are kept per solution; further ones are refused with a notice.
- **Storage:** changes are encrypted on your device with a key of your account and only you can read them, also after a new login; another person logging in the same browser never sees them. A change that cannot be read is deleted with a notice. If OEA cannot provide the key, the status line says that the changes exist in this window only. If the browser has no room left, the change is refused with a notice and your input stays.

**Merge:** when the connection is back, also when you did not open the solution, the changes are sent one after another in the order you made them, in the background. The status line shows *Merging…* and then *N changes saved, M not applied*. If someone else saved a different attribute of the same entity, both stay. If both changed the same attribute to different values, what the other person saved stays and your change appears in the list *Changes not applied*. A change that does not fit is never lost silently.

**Changes not applied:** the list above *Changes* names each entity, the reason (for example *Kurt Keller saved another value meanwhile.*, *The change was removed by someone else.*, *The solution is completed.*), your value and the current value per attribute (a value you may not read is not shown). Per entry you can:

| Action | Effect |
|---|---|
| *Apply* | sends your value over the current state again |
| *Edit* | opens the dialog with your values |
| *Discard* | deletes the entry; nothing is sent |

If the solution went live meanwhile, only *Discard* is offered. If your access to the solution or the permission `solution:write` was withdrawn, the kept changes are deleted and the status line says how many.

## Details in the state of a solution {#entity-details}

Right-click an entity in the baseline, the changes or the comparison and choose *Show details*. The window shows the entity as the solution sees it, marked *Solution: name* and *State of the solution*: with the changes of the solution applied, or, for a new entity, with the values the solution proposes. *Show repository state* leaves the solution; the tabs *Diagrams*, *Lineage* and *History* show the repository, with a notice (see [Entity details](./entity-details#solution-state)).

## Documentation {#documentation}

The area *Documentation* on the page of a solution lists the documents of entities that the solution revises (see [In a solution](./entity-documentation#in-a-solution)). Each entry shows the entity, or the proposed entity, the document collection, the number of changed chapters, the number of documentation conflicts and a warning for every other active solution that revises the same documentation. *Open* opens the document in the state of the solution; with `solution:write`, while the solution is not completed, *Discard changes* deletes the document after a confirmation, and the repository documentation stays as it is. In a solution that works toward a plateau, an entry also shows how many chapters the solution it was copied from changed since, and an entry that is *No longer in the baseline* offers *Assign to another entity* and *Discard changes* (see [In a plateau solution](./entity-documentation#in-a-plateau-solution)). The list shows 50 entries and loads more with *Load more*.

## Go live {#go-live}

When the initiative is done, *Go live* takes the solution into the repository. It needs `solution:write` and is offered until the solution is implemented or archived. A solution that works toward a [plateau](./plateaus) has no *Go live* of its own: it goes live with its plateau, and its page links to it.

1. OEA checks whether a field the solution changes was changed in the repository after you captured it. Only such a field is a conflict; a change of another field of the entity is kept. For each conflict, the dialog *Resolve conflicts* shows the value when captured and lets you keep the current value, take the value of the solution, or enter your own value. *Apply* records your choice in the change.
2. A confirmation shows how many entities are created, changed and retired, how many connections of retired entities are retired with them, and how many documents are taken over into the repository documentation. If a document of the solution conflicts with a change of the repository, the confirmation names each [documentation conflict](./entity-documentation#in-a-solution) with *Resolve*, which opens the merge window; *Go live* is possible once none is left. The go-live cannot be undone.
3. After *Go live*, new entities are in the repository, modified entities have the new values, and retired entities and their connections are deleted from the repository; their history stays. The solution is *Implemented* and can no longer be changed.

If an entity of a change was deleted from the repository, the change is marked *Entity deleted*, the confirmation names it, and the go-live is not possible: remove the change, or restore the entity (see [Delete from repository](./diagrams#the-canvas)). This applies to changes that modify and to changes that retire an entity.

Values that no longer fit the metamodel, for example a required property that was added after the capture, do not stop the go-live. They are taken over and listed under *Open issues* on the page of the solution.

If the solution kept a property as a snapshot after a [metamodel change](../administration/metamodel-editing#removing-a-property), the dialog *Resolve conflicts* also lists each value of it, with *Discard the value* or *Resolve later as an open issue*. These values do not stop the go-live either.

## Open issues {#open-issues}

An open issue blocks its entity until it is resolved: nobody can change the entity in the repository, restore an earlier version of it, or capture a modification or retirement of it in a solution, and no other solution that changes it can go live. The catalog marks the entity, and its [change history](./change-history) names the issue with a link to the solution.

The list *Open issues* shows each issue with its status. With `solution:write`, or with `entity:write` and the write roles of the values, choose *Resolve*:

- Enter a valid value for each issue. A missing required value needs a value.
- For a value that is not valid for an optional property, *Remove the value* also resolves the issue.
- For a value that is no longer in the metamodel, *Discard the kept value* resolves the issue. To keep it, map the property again (or add the value to the selection list again), then enter the value.

*Apply* writes the values as a new version of each entity. An issue also counts as resolved when the metamodel makes its value valid, for example when a required property becomes optional; the list then shows *Resolved by the metamodel*.

## Compare

*Compare* in the area *Changes* opens the comparison of the solution. For each change, it shows the entity as it is in the repository now, the *current state*, next to how it will be after the solution, the *target state*. Entities without a change do not appear. On a narrow screen, the two states are shown one below the other.

<Screenshot name="solution-diff" alt="Comparison of a solution with new, modified and retiring entities" />

- **New:** the current state says "Does not exist yet"; the target state shows the new entity with its values.
- **Modified:** both states show every field with a value. The fields the solution changes are highlighted and marked as changing; the other fields are shown in a muted color and stay as they are.
- **Retiring:** the target state says "Out of service" and shows the entity struck through.
- **Changed in the repository since capture:** a modification records the values before the change when you save it. If the repository holds another value today, the current state shows today's value with this note. Check whether the modification still fits.
- **No longer in the repository:** the entity was deleted after the change was captured; the current state is empty.

Values you may not read appear as hidden. The comparison is computed each time you open it; *Refresh* loads it again, for example after someone else captured a change. It shows 50 changes at a time; *Load more* adds the next 50.

## Parallel changes {#parallel-changes}

Several initiatives often run at the same time. When another active solution modifies or retires an entity that your solution modifies or retires too, OEA warns you, so that you can coordinate with its owner before the go-live. A solution is active until it is implemented or archived. New entities never conflict, because they do not exist in the repository yet.

- **On the change:** its row in *Changes* says "Also changed in '…' (owner: …)" for each other solution; the name opens that solution. The comparison shows the same note on the card of the entity.
- **At the top of the solution:** a notice counts the changes that concern other active solutions.
- **When you save:** retiring or modifying an entity that another solution changes shows a notice with the names of the other solutions. Close it when you have read it; the warning on the change stays.
- **In the baseline:** an entity that another active solution changes is marked "Changed in … other solutions", with their names, before you capture anything. This marker appears only for the entity types for which your metamodel administrators switched it on (see [Parallel changes in the baseline](../administration/metamodel-editing#parallel-changes)).

The warning never blocks a change. It is computed each time you open the solution, so it disappears as soon as the other solution is implemented or archived, or removes its change.

## Through the API

```bash
curl "${auth[@]}" -d '{"name": "ERP Extension Logistics", "description": "Goal: warehouse logistics in the ERP."}' \
  "$OEA/solutions"
curl "${auth[@]}" "$OEA/solutions"
# $SOLUTION is the "id" of a solution from the list
curl "${auth[@]}" "$OEA/solutions/$SOLUTION/landscape?q=erp&pageSize=50"
# retire entity 42 of the baseline, then list and remove the changes
curl "${auth[@]}" -d '{"deltaType": "retiring", "entityId": 42}' "$OEA/solutions/$SOLUTION/deltas"
curl "${auth[@]}" "$OEA/solutions/$SOLUTION/deltas?pageSize=50"
# the version of the delta is part of the list; a change needs it as If-Match
VERSION=$(curl "${auth[@]}" "$OEA/solutions/$SOLUTION/deltas?pageSize=50" | jq --arg id "$DELTA" '.items[] | select(.id == $id) | .version')
curl "${auth[@]}" -X DELETE -H "If-Match: \"$VERSION\"" "$OEA/solutions/$SOLUTION/deltas/$DELTA"
# modify entity 43: its current values, then the new value of a property
curl "${auth[@]}" "$OEA/solutions/$SOLUTION/landscape/43"
curl "${auth[@]}" -d '{"deltaType": "modified", "entityId": 43, "properties": [{"propertyDefId": "'"$RELEASE"'", "value": "v5"}]}' \
  "$OEA/solutions/$SOLUTION/deltas"
# the comparison of current and target state
curl "${auth[@]}" "$OEA/solutions/$SOLUTION/diff?pageSize=50"
```

`GET /solutions/{id}/go-live` shows what the go-live would do: the counts, the field `conflicts` and the `violations` that become open issues. Every change has a `version` (also the `ETag` of the answers of `PUT` and the resolution); `PUT` and `DELETE /solutions/{id}/deltas/{deltaId}` and the resolution need it as `If-Match` (see [the version round trip](../api/#versions)), and the conflicts of the preview carry it as `deltaVersion`. `POST /solutions/{id}/deltas/{deltaId}/resolution` with `{"fields": [{"field": "…", "choice": "current" | "delta" | "value", "value": "…"}]}` resolves conflicts; a field without a conflict answers 422 naming it. `POST /solutions/{id}/go-live` takes the solution live; it answers 409 `merge-required` with the `conflicts` while one is unresolved, and 409 `solution-completed` for an implemented or archived solution. `GET /solutions/{id}/open-issues` lists the open issues with their `status` and `resolution`. `POST /solutions/{id}/open-issues/resolution` with `{"resolutions": [{"issueId": "…", "value": "…"}, {"issueId": "…", "remove": true}]}` resolves up to 200 issues at once; it answers 422 naming the issues it refuses, and nothing changes then. A write of a blocked entity answers 409 `entity-blocked` with the entities and their issues.

`POST /solutions` answers 201 with the solution, 422 naming `name` for a blank or taken name, and 403 without `solution:write`. Every creation is recorded in the audit log as `solution.created`.

`GET /solutions/{id}/landscape` answers one page of the baseline with the total and, if a further page exists, a `nextCursor`; send it as `cursor` together with `page` + 1 to load the next page. `metatypeId` filters by metatype.

`POST /solutions/{id}/deltas` captures a change: `{"deltaType": "retiring", "entityId": …}`, or `{"deltaType": "new", "metatypeId": …, "name": …, "description": …, "properties": [{"propertyDefId": …, "value": "…"}]}` with the values as text, as for an entity write. It answers 201 with the change, 422 with `invalidFields` and a message per field in `errors`, 403 for a restricted value you may not write, and 409 for a completed solution. Adding and removing a change is recorded in the audit log as `solution.delta-added` and `solution.delta-removed`, without the property values.

A modification is `{"deltaType": "modified", "entityId": …, "name": …, "description": …, "properties": […]}` with the new values only; the response carries `changes` with the recorded `before` and the new `after` value of each field. `PUT /solutions/{id}/deltas/{deltaId}` with `name`, `description` and `properties` replaces the changes of a modification and is recorded as `solution.delta-updated`. For a new entity the same call replaces its whole content: `name` is required, a `description` or property that is not sent is removed, and `metatypeId` cannot change. The change then names `createdBy` and, per field, the person who last changed it in `fieldEditors`; a call without a difference changes nothing and writes no event. `GET /solutions/{id}/landscape/{entityId}` returns an entity of the baseline with its current values.

`GET /solutions/{id}/deltas` and `GET /solutions/{id}/diff` answer one page, with `page` and `pageSize` (1 to 200, default 50), the number of changes per type in `counts` and, if a further page exists, a `nextCursor`, which you send as `cursor` together with `page` + 1. Each entry of the diff carries the `fields` of the entity with their `current` and `target` value, `changed` for a field the solution changes and `catalogChanged` for a field whose recorded value differs from the repository; `inCatalog` is false for a new entity and for one deleted since.

Every change and every entry of the comparison carries `conflicts`: the other active solutions that change the same entity, each with `solutionId`, `solutionName`, `status`, `ownerId`, `ownerName` and the `deltaType` of its change, ordered by name; the list is empty for a new entity. The responses of `POST` and `PUT` carry it as well. `conflicted` in the list of changes counts the changes with at least one conflict, over all pages. In the baseline, `parallelChanges` lists them for the entity types that show parallel changes, and is empty otherwise.
