# repository/entity-history Specification

## Purpose

Defines reading the version history of an entity: the versions newest first with the fields they changed and without values, the filters by period and person, the paging, the visibility rules for fields the reader may not read, and the page "Change history" (SCR-026) with its entry from the catalogs.

## Requirements

### Requirement: Version history of an entity

A principal with `entity:read` SHALL read the version history of an entity, newest first.

- **Version:** each version SHALL have its number, the time of the change in UTC, the ID and name of the person who made it, and the fields it changed.
- **Changed field:** a changed field SHALL have its key, its label, whether it is a system field (name, description, logical flag, source or target of a connection), and whether it is restricted. It SHALL carry no value.

Trace: US-098 AC1, AC3, REQ-098

#### Scenario: Timeline with versions

- **WHEN** an enterprise architect opens the history of an entity with 5 versions
- **THEN** the response lists 5 versions, version 5 first and version 1 last

#### Scenario: Changed fields of a version

- **WHEN** version 3 of an entity changed the name and the property `lifecycleStatus`
- **THEN** version 3 lists the system field `name` and the property `lifecycleStatus` with its label, both not restricted and without values

### Requirement: Creation and errors of the history read

Version 1 is the creation and SHALL have no changed fields. The response SHALL name the time and the person of the creation, independent of filters and paging. An unknown entity SHALL be answered with 404. A principal without `entity:read` SHALL be rejected with 403.

Trace: US-098 AC3, REQ-098

#### Scenario: Entity without changes

- **WHEN** the history of an entity with only version 1 is read
- **THEN** the response lists version 1 without changed fields and names its creation time and person

#### Scenario: Unknown entity

- **WHEN** the history of an entity ID that does not exist is read
- **THEN** the request is answered with 404

#### Scenario: Without permission

- **WHEN** a person without `entity:read` reads the history of an entity
- **THEN** the request is rejected with 403

### Requirement: Filters of the history

The history SHALL be filterable by period and by person.

- **Period:** `from` and `to` SHALL be inclusive timestamps. A version SHALL be listed when its time lies within them. `from` after `to` SHALL be answered with 400 naming `from`.
- **Person:** `actorId` SHALL list only the versions made by that person. An `actorId` without versions SHALL give an empty list, not an error.

Trace: US-098 AC2, REQ-098

#### Scenario: Filter by actor

- **WHEN** the history of an entity with 3 versions by Michael and 2 by Kurt is filtered by Michael
- **THEN** only the 3 versions by Michael are listed

#### Scenario: Period boundaries

- **WHEN** the history is filtered with `from` equal to the time of version 2 and `to` equal to the time of version 4
- **THEN** versions 2, 3 and 4 are listed

#### Scenario: Just outside the period

- **WHEN** the history is filtered with `from` one millisecond after the time of version 2 and `to` one millisecond before the time of version 4
- **THEN** only version 3 is listed

#### Scenario: Reversed period

- **WHEN** the history is filtered with `from` after `to`
- **THEN** the request is rejected with 400 naming `from`

### Requirement: Actors of the history

The response SHALL name every person who made a version of the entity, independent of the filters, for the selection of the person filter.

Trace: US-098 AC2, REQ-098

#### Scenario: Actors with a filter

- **WHEN** the history of an entity with versions by Michael and Kurt is filtered by Michael
- **THEN** the actors of the response are Michael and Kurt

### Requirement: Paging of the history

The history SHALL be paged with the page number, a page size of 1 to 200 (default 50) and the cursor of the previous page, like the delta list of a solution. The page metadata SHALL count the versions that match the filters.

Trace: REQ-098, REQ-071

#### Scenario: Exactly one page

- **WHEN** the history of an entity with 50 versions is read with the default page size
- **THEN** one page with 50 versions is returned and there is no next page

#### Scenario: One version more

- **WHEN** the history of an entity with 51 versions is read with the default page size
- **THEN** the first page holds versions 51 to 2, and the next page, read with the cursor, holds version 1

#### Scenario: Page size limits

- **WHEN** the history is read with a page size of 200, of 201 and of 0
- **THEN** 200 is accepted, and 201 and 0 are rejected with 400

### Requirement: Restricted fields in the history

A changed field SHALL be restricted when the reader may not read it, by the same rules as the catalog:

- a `role-restricted` property without a read role of the reader;
- a `connection-scoped` property of an entity outside the reader's scope.

Holders of an override role read every field, and system fields are always readable. A restricted field SHALL carry no value.

Trace: REQ-098, REQ-160, REQ-127, owner decision 2026-11-14

#### Scenario: Restricted field shown as restricted

- **WHEN** a viewer without a read role of the `role-restricted` property `investmentCost` reads a version that changed `investmentCost`, and no history visibility is configured
- **THEN** the version lists `investmentCost` as restricted

### Requirement: Hiding restricted fields

A restricted field SHALL appear with `restricted` set, or SHALL be left out, according to the history visibility of the reader's roles for the entity's metatype. A version whose changed fields are all left out SHALL still be listed, without changed fields, so that the numbering stays complete.

Trace: REQ-098, owner decision 2026-11-14

#### Scenario: Restricted field hidden

- **WHEN** the history visibility of the role `viewer` for the metatype `Application Component` is "hide", and a person whose only role is `viewer` reads a version of an application component that changed `investmentCost` and the name
- **THEN** the version lists only the name

#### Scenario: Readable for a read role

- **WHEN** an enterprise architect with a read role of `investmentCost` reads the same version
- **THEN** the version lists `investmentCost` as not restricted

#### Scenario: Version with only hidden changes

- **WHEN** a version changed only `investmentCost`, and the reader's roles hide it for the metatype
- **THEN** the version is listed without changed fields

#### Scenario: Connection-scoped outside the scope

- **WHEN** a person linked to an element outside the scope of the connection-scoped property `securityClassification` reads a version of an entity that changed it
- **THEN** the version lists `securityClassification` as restricted

#### Scenario: Override role

- **WHEN** a holder of an override role reads a version that changed a `role-restricted` property without being in its read roles
- **THEN** the field is listed as not restricted

### Requirement: Page "Change history"

The page SCR-026 at `/entities/{id}/history` SHALL show the versions as a timeline, newest first, on the right and the state of the selected version on the left, at first the newest.

- **Entry:** version number, local time, person and labels of the changed fields, a restricted one with the badge "Restricted"; version 1 as "Created".
- **Filters:** period and person.

Trace: US-098 AC1, AC2, REQ-098, US-170 AC7, AC9, owner decisions 2026-12-23

#### Scenario: Filter by person on the page

- **WHEN** the reader chooses "Michael" as person
- **THEN** the timeline shows only Michael's versions

#### Scenario: Restricted badge

- **WHEN** a version lists `investmentCost` as restricted
- **THEN** its entry shows the label of `investmentCost` with the badge "Restricted" and no value

#### Scenario: Newest version at first

- **WHEN** Kurt double-clicks "SAP ERP", which is at version 6
- **THEN** the history shows its versions on the right and the state of version 6, marked "Current version", on the left

#### Scenario: Earlier version

- **WHEN** Kurt selects version 3 in the timeline
- **THEN** the left column shows the state of version 3 marked "Earlier version", and the properties panel still shows the current state

#### Scenario: Narrow work area

- **WHEN** the work area is 767 px wide, and then 768 px
- **THEN** the state stands below the timeline at 767 px and beside it at 768 px

### Requirement: Paging and empty state of the page

Above one page, "Load more" SHALL append the next page. An entity with only version 1 SHALL show this version as the entry "Created" with time and person and its state, like every other version, without "Compare" and without a note that nothing changed. This SHALL hold in the client and in the portal.

Trace: US-098 AC3, REQ-098, owner decision 2026-12-24, design D9 of us-177-edit-proposed-entity

#### Scenario: Empty history

- **WHEN** the page of an entity with only version 1, created on 2026-11-02 by Kurt, is opened
- **THEN** it shows one entry "Created" with this time and Kurt, and the state of version 1 marked "Current version"
- **AND** it offers no "Compare"

#### Scenario: Load more

- **WHEN** the history of an entity with 51 versions is opened
- **THEN** the page shows 50 entries and "Load more", which adds version 1

### Requirement: Opening the history from the catalog

For readers with `entity:read`, each entity row of the catalog (SCR-020) and of the portal catalog SHALL have the action "History", which opens the page "Change history" of the entity. Readers without it (only `portal:read`) SHALL NOT see the action. The page SHALL link back to the page it was opened from; when that is open in a tab, the link SHALL activate it as it is.

Trace: US-098, owner decision 2026-11-14, US-170 AC7, US-173 AC3, design D2 of us-173-work-area-tabs

#### Scenario: Open from the catalog

- **WHEN** an enterprise architect chooses "History" on the row of `CRM System` in a catalog
- **THEN** the page "Change history" of `CRM System` opens with its versions, newest first

#### Scenario: Back to the catalog

- **WHEN** the reader follows the back link of the page
- **THEN** the catalog it was opened from is shown again, with the filter it has now

#### Scenario: Back to another page

- **WHEN** Kurt double-clicks "SAP ERP" on the page of a solution and follows the back link "Back" of the history
- **THEN** the page of the solution is shown again

#### Scenario: Portal reader without entity:read

- **WHEN** a portal reader with only `portal:read` opens a catalog of the portal
- **THEN** the rows have no action "History"

### Requirement: Restore marker in the history

A version written by a restore SHALL carry the version it was restored from and the reason given, or no reason. Other versions SHALL carry neither. The history SHALL name the current version of the entity, independent of filters and paging.

On the page SCR-026, a restored version SHALL show the badge "Restored from vN" and its reason.

Trace: US-102 AC1, AC2, REQ-102 AC1, AC2

#### Scenario: Restored version in the timeline

- **WHEN** version 6 of an entity was written by a restore to version 3 with the reason "Wrong owner"
- **THEN** version 6 in the history carries `restoredFromVersion` 3 and the reason "Wrong owner", and versions 1 to 5 carry neither

#### Scenario: Current version with a filter

- **WHEN** the history of an entity at version 6 is filtered to a period that contains only version 2
- **THEN** the response lists version 2 and names 6 as the current version

#### Scenario: Badge on the page

- **WHEN** the reader opens the history of an entity whose version 6 was restored from version 3
- **THEN** the entry of version 6 shows "Restored from v3" and the reason

### Requirement: Partial restore marker in the history

A version written by a partial restore SHALL carry its restored fields, each with its key and label, besides the version it was restored from. A property the reader may not read SHALL be listed by its label as restricted; a hidden one SHALL be left out. On SCR-026, the version SHALL show "Partially restored from vN" with the labels of the restored fields.

Trace: US-106 AC3, REQ-106 AC3

#### Scenario: Partially restored version in the timeline

- **WHEN** version 6 of an entity was written by a partial restore from version 4 of `description` and `owner`
- **THEN** version 6 in the history carries `restoredFromVersion` 4 and the restored fields `description` and `owner` with their labels

#### Scenario: Marker on the page

- **WHEN** the reader opens the history of that entity
- **THEN** the entry of version 6 shows "Partially restored from v4 (Description, Owner)"

### Requirement: Open issues on the history of an entity

The history of an entity SHALL name the open issues of the entity with the field, the kind and the ID and name of their solution. The page "Change history" (SCR-026) SHALL show a notice with the issues and a link to the solution.

Trace: US-153 AC5

#### Scenario: Notice on the history

- **WHEN** a person opens the history of "Salesforce", which has an open issue of the solution "CRM Replacement"
- **THEN** the page shows the notice with the issue and a link to "CRM Replacement"

#### Scenario: No notice

- **WHEN** "Salesforce" has no open issue
- **THEN** the page shows no notice

### Requirement: Diagram session groups in the history

Each version of the history SHALL name its diagram session group: none for a version not written through a diagram session, else the group of its version per author with the number of entity versions in the group, independent of filters and paging, and the diagram. The data and the restore of single versions SHALL stay unchanged.

Trace: US-162 AC6, REQ-199 AC6, ADR-047 version granularity, owner decision 2026-12-17, design D7

#### Scenario: Versions of one window

- **WHEN** Kurt changes "Status" and then "Owner" of "ERP" in the diagram "Order to Cash" within one minute, and the history of "ERP" is read
- **THEN** both versions name the same group with 2 versions and the diagram "Order to Cash"

#### Scenario: Separate windows

- **WHEN** Kurt changes "Status" of "ERP" in the diagram, pauses for 2 minutes and changes "Owner"
- **THEN** the two versions name two different groups

#### Scenario: Version outside a session

- **WHEN** "ERP" is changed through the entity form or the batch API
- **THEN** its version names no group

#### Scenario: Count independent of paging

- **GIVEN** a group of 3 versions of "ERP"
- **WHEN** the history is read with a page size of 2
- **THEN** the versions on both pages name the group with 3 versions

### Requirement: Grouped entries on the page "Change history"

The page "Change history" (SCR-026) SHALL show consecutive listed versions of one group as one entry with author, time span, the changed fields, "N versions" and "Changed in diagram <name>", expandable to the single versions; restore, partial restore and "Compare" SHALL be offered on the single versions only.

Trace: US-162 AC6, SCR-026, SCR-027, SCR-029, owner decision 2026-12-17, design D7

#### Scenario: Two versions grouped

- **WHEN** Anna opens the history of "ERP" with a group of 2 versions by Kurt
- **THEN** she sees one entry "2 versions" by Kurt with "Changed in diagram Order to Cash", and expanding it shows both versions

#### Scenario: One version

- **WHEN** a group has 1 version
- **THEN** it is shown as a single version with "Changed in diagram Order to Cash" and without "1 versions"

#### Scenario: Group across a page

- **GIVEN** a group of 51 versions and a page size of 50
- **WHEN** Anna chooses "Load more"
- **THEN** the 51st version joins the same entry, which shows "51 versions"

#### Scenario: Restore a single version

- **WHEN** Anna expands a group and chooses "Restore this version" on its first version
- **THEN** the restore dialog (SCR-027) opens for that version, and the group entry itself offers no restore

### Requirement: History of a proposed entity

A proposed entity SHALL open on `/solutions/{solutionId}/deltas/{deltaId}/history` with exactly one entry and its state, marked "Proposed in <solution>". The entry SHALL name who proposed it and when, and after an edit the last editor and the time; earlier edits SHALL NOT be versions. There SHALL be no restore, comparison or filter.

Trace: US-170 AC9, US-177 AC3, REQ-212, owner decision 2026-12-23

#### Scenario: Never edited

- **GIVEN** Kurt proposed "CRM Cloud" in "CRM Migration" on 2026-12-01
- **WHEN** Anna double-clicks "CRM Cloud" in the browser
- **THEN** the history shows one entry "Proposed on 2026-12-01 by Kurt" and on the left the name, type, description and values, marked "Proposed in CRM Migration"

#### Scenario: Edited by another person

- **GIVEN** Michael changed "CRM Cloud" on 2026-12-05 after Kurt proposed it
- **WHEN** Anna opens its history
- **THEN** there is one entry, which reads "Proposed on 2026-12-01 by Kurt, last changed on 2026-12-05 by Michael"

#### Scenario: Restricted value

- **GIVEN** Anna may not read "Cost"
- **WHEN** she opens the history of "CRM Cloud"
- **THEN** "Cost" shows as "Restricted", without its value

#### Scenario: Gone live

- **GIVEN** "CRM Cloud" went live as entity 812
- **WHEN** Anna opens the address of its delta history
- **THEN** the history of entity 812 opens

#### Scenario: Removed delta

- **WHEN** Anna opens the address of a delta that was removed
- **THEN** the page says that the entity does not exist or is not available
