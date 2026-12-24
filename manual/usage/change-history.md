---
title: Change history
covers:
  screens: [SCR-026, SCR-027, SCR-029]
  stories: [US-170, US-098, US-099, US-100, US-101, US-102, US-103, US-104, US-105, US-106]
---

# Change history

Every change to an entity creates a new version. The page *Change history* shows who changed an entity when, which fields each version changed, and the values before and after. You need the permission `entity:read`; the roles `viewer`, `analyst` and `enterprise-architect` have it.

## Open the change history

Double click the name of an entity, or focus it with Tab and press Enter, in a [catalog](./catalogs), the explorer, the [data lineage](./data-lineage) or the [properties panel](./interface#select-and-open). The panel then shows the current state of the entity, and the change history opens in a new [tab](./interface#tabs) beside the page you came from, which stays open. In a catalog or a catalog of the [portal](./portal) the row of an entity also has *History*, and *History* in the properties panel does the same. *Back to the catalog* activates the tab of the catalog you came from, with its page, sort and filter as you left them, or opens it again if you closed it; from another page the link reads *Back*.

In the explorer, in the state of a solution, a double click on an entity that exists in the repository opens the history of the repository; the properties panel keeps showing the state in the solution. A reader with only `portal:read` lands on the tab *History* of the [portal](./portal) page of the entity.

The page has two columns. On the **right** are the versions, newest first. On the **left** is the complete state of the selected version, headed *Version N of &lt;time&gt; by &lt;person&gt;* and marked *Current version* or *Earlier version*. At first the newest version is selected. A click on a version selects it and shows the changes it made; a click on the line of a session group selects its newest version. The address keeps the selected version (`?version=3`), so a reload shows it again; an invalid or unknown version shows the newest. If a filter hides the selected version, the newest listed one is selected, and a filter without versions says *No version in this filter*. In a narrow work area (below 768 px) the columns stand below each other, the versions first. A selected earlier version never changes the properties panel, which always shows the current state.

### An entity that a solution proposes

A proposed entity (*New* in a solution) does not exist in the repository yet. Its history page has exactly one entry, *Proposed on &lt;date&gt; by &lt;person&gt;* (and, if the proposal was edited, *last changed on &lt;date&gt; by &lt;person&gt;*, the person who edited it last), and its content in the solution on the left, marked *Proposed in &lt;solution&gt;*. It has no earlier versions, no restore, no comparison and no filters. After the go-live the address leads to the history of the entity.

If the entity has [open issues](./solutions#open-issues) of a solution, a notice above the entries names them with a link to the solution. Until they are resolved, the entity cannot be restored.

## Read the entries

Each entry shows:

- the **version number**, with *Created* for the first version;
- the **time** of the change in your local time zone;
- the **person** who made the change;
- the **changed fields**: system fields such as *Name* or *Description*, and the properties by their label.

The entries name the changed fields. Their values appear when you open a version.

An entity that was never changed after its creation has one version, the entry *Created* with the time and the person, and its state on the left. There is nothing to compare yet, so *Compare* and *Show changes* are offered from the second version on. With a filter that leaves no version, the page says that no version matches the filter.

## See the values of a version

Choose *Show changes* in an entry. It lists each changed field with its old value in red and struck through, and its new value in green; a field without value shows *—*. Only fields whose value differs are listed. *Created* has no changes to show and no *Show changes*.

The left column lists every field of the entity as it was at the selected version: the system fields and the properties of its entity type, including empty ones. (The tab *History* of the [portal](./portal) keeps the entry action *Show complete state vN* for the same list.) The properties are those assigned to the entity type at the time of the version. If a package import later removed an assignment, an empty property of that assignment is missing from older states; a property that had a value then is always listed.

Versions cannot be changed or deleted.

## Compare two versions

Choose *Compare*, then select two versions. A panel in the left column shows the fields whose value differs between the earlier and the later version. A field that was changed and later changed back does not appear. Selecting a third version replaces the version you selected first. *End comparison* closes the panel and shows the state of the selected version again.

## Restore an earlier version

With the permissions `entity:write` and `entity:restore`, every entry except the current version offers *Restore this version*; the role `enterprise-architect` has both. It opens a dialog that shows what the restore would do before anything changes:

- each field whose current value differs from the version, with the current value struck through and the value after the restore;
- the fields that are **not restored**, with the reason:
  - *insufficient permission*: you may not write the property under the [property visibility](../administration/property-visibility);
  - *the property is no longer part of the entity type*: its assignment to the entity type was removed since;
  - *the value is no longer valid*: the property no longer accepts the value, for example a removed list value;
  - *not present in the source version*: the property was added to the entity type after that version, so the restore keeps its value;
  - *imported, read-only*: the name, the description and the properties of the package of an [imported entity](./continuum#imported) are never restored; only the properties your organization added to the type are. A restore with nothing else left answers *Nothing to restore*, and a partial restore that selects such a field is refused with `422 IMPORTED_READ_ONLY`;
- warnings for mandatory or recommended properties that would be empty afterwards. They never block the restore; an empty mandatory property is marked as missing afterwards, as after a change of the entity type.

The name, the description, the logical flag and the properties are restored. The ID, the entity type and the source and target of a connection never change. You can give a reason of up to 1000 characters. *Restore* is disabled when nothing can be restored; *Cancel* changes nothing.

The restore writes one new version. It shows the badge *Restored from vN* and the reason. The version before the restore stays in the history unchanged, so you can return to that state as well.

If someone changed the entity after you opened the dialog, the dialog says so and shows the preview of the current state. Check it and confirm again.

## Restore only some fields

*Partially restore* in an entry opens a wizard that restores only the fields you choose; every other field keeps its value. It needs the same permissions as the full restore. At the top you can choose another source version; the wizard then reloads and clears your selection.

1. **General:** name, description and the logical flag.
2. **Properties:** the properties of the entity.
3. **Connections:** the connections of the entity that changed or were added since the source version. This step changes nothing. *Open history* leads to the history of a changed connection, where you restore it on its own.
4. **Summary:** the selected fields with their current value and the value after the restore, the warnings and an optional reason.

In the first two steps, a table shows each field with its value in the source version and its current value. Only fields that differ can be selected. An identical field is grayed out; a field that cannot be restored shows the reason, as in the full restore, and *(not present in source version)* for a property added later. A selected field shows its value after the restore. A step without differences is skipped with a note, and *Skip* moves on without selecting anything in the step. *Partially restore* is disabled until you select a field.

The new version shows *Partially restored from vN* with the restored fields, for example *Partially restored from v4 (Description, Owner)*.

## Restricted fields

A property you may not read under the [property visibility](../administration/property-visibility) never shows its value, neither in the changes nor in the complete state. Depending on the settings of your roles for the entity type, the field appears with the badge *Restricted*, or it is left out. If all fields of a version are left out, the version stays in the list without fields, so that the numbering has no gaps.

## Filter and load more

- **Person:** choose a person to see only the versions they made. The list offers everyone who changed the entity.
- **Period:** choose a start and an end date. Both days count fully: a version on the start or the end date is shown.

The page shows 50 versions at first. *Load more* adds the next 50.

## Through the API

`GET /entities/{id}/history` returns the versions newest first, with `from` and `to` (inclusive timestamps), `actorId`, `page`, `pageSize` (1 to 200, default 50) and `cursor` (the `nextCursor` of the previous page, sent with `page` + 1). The answer names the creation in `created` and every person who made a version in `actors`, independent of the filters. A start after the end answers 400 naming `from`, an unknown entity 404.

`GET /entities/{id}/versions/{version}` returns the complete state of a version in `fields`, each with `field`, `label`, `dataType`, `value` and `restricted`. `GET /entities/{id}/diff?from=2&to=7` returns the fields whose value differs between two versions in `changes`, each with `oldValue`, `newValue` and `redacted`; the changes of version N are `from=N-1&to=N`. `from` must be at least 1 and before `to`, otherwise 400 naming `from`; an unknown version answers 404. `PUT` and `DELETE` on a version answer 405.

`GET /entities/{id}/restore?targetVersion=3` returns the preview of a restore: `currentVersion` and in `fields` every differing field with `currentValue`, `targetValue`, `redacted`, `restore` and `reason` (`write-protected`, `not-mapped`, `invalid-value`), and the `warnings`. `POST /entities/{id}/restore` with `{"targetVersion": 3, "reason": "…"}` restores the entity and needs the header `If-Match: "5"` with the current version: without it the answer is 428, with another version 412 `stale-version` naming `currentVersion`. The target version must be at least 1 and before the current version (400 naming `targetVersion`); a later version answers 404. A restore with nothing to restore answers 422 `nothing-to-restore`. The history names the current version in `currentVersion` and marks a restored version with `restoredFromVersion` and `reason`.

A partial restore sends `"fields"` with the keys of the preview fields to restore: `name`, `description`, `isLogical` or the ID of a property. An empty list, or a key that is not a differing field, answers 422 naming `fields`. A selected field that cannot be restored is kept and listed in `notRestored`. The preview lists in `connections` the connections changed or added since the target version, with `entityId`, `name`, `otherEndpoint`, `direction` and `change`. The history lists the fields of a partial restore in `restoredFields`, each with `field`, `label` and `restricted`. The `field` of a warning is the ID of the property.
