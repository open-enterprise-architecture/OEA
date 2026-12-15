# continuum/trm-categories Specification

## Purpose

Defines the Technical Reference Model (TRM): TRM categories as entities with their hierarchy and level, the SBB assignments of a category (preferred standard, accepted alternatives, deprecated options), the review date, the protection of imported categories, their deletion and the screen SCR-033.

## Requirements

### Requirement: TRM hierarchy and level

The parent of a TRM category SHALL be a TRM category or none, and no other entity SHALL have a TRM category as parent (422 `TRM_PARENT_INVALID`), on every write path. The level SHALL be 1 plus the number of ancestors, computed when read; below level 5 a write SHALL fail with 422 `TRM_DEPTH_EXCEEDED`, changing nothing, and a restore SHALL go to the top level.

Trace: US-115 AC1, AC3, REQ-115 AC1, AC3, UC-19 A1, A2, E1, TRM category BR-02, BR-03, owner decision 2026-12-14

#### Scenario: Automatic level

- **GIVEN** "Security Services" is a category on level 2
- **WHEN** Kurt creates the subcategory "Zero Trust Network Access" under "Security Services"
- **THEN** the new category has level 3, and the tree lists it under "Security Services"

#### Scenario: Level after a move

- **GIVEN** "Data Management Services" on level 2 has the subcategory "Database Management" on level 3
- **WHEN** Kurt moves "Data Management Services" to the top level
- **THEN** "Data Management Services" has level 1 and "Database Management" level 2, without a new version of "Database Management"

#### Scenario: Move under a descendant

- **GIVEN** "Infrastructure Services" has the descendant "Database Management"
- **WHEN** Kurt sets "Database Management" as parent of "Infrastructure Services" through the API
- **THEN** the request is rejected with 422 naming `parentEntityId`, and the tree is unchanged

#### Scenario: Depth boundary

- **GIVEN** a chain of categories on levels 1 to 4 and a category "Leaf" without children
- **WHEN** Kurt creates a category under the level-4 category, and then a category under that new level-5 category
- **THEN** the first is stored on level 5, and the second is rejected with 422 `TRM_DEPTH_EXCEEDED` naming `parentEntityId`

#### Scenario: Depth of a moved subtree

- **GIVEN** "Integration" on level 1 has a subtree 3 levels deep, and "Platform" is on level 2
- **WHEN** Kurt moves "Integration" under "Platform", and then under a level-1 category
- **THEN** the first move is rejected with 422 `TRM_DEPTH_EXCEEDED` because the subtree would reach level 6, and the second is stored with the subtree ending on level 5

#### Scenario: Parent of another metatype

- **WHEN** Kurt sets the application component "CRM" as parent of the category "Database Management", the category as parent of "CRM", and a structuring aid as parent of the category, and creates a structuring aid under the category
- **THEN** each request is rejected with 422 `TRM_PARENT_INVALID` naming `parentEntityId`, and nothing changes

#### Scenario: Nesting on the diagram canvas

- **WHEN** Kurt nests the category "Database Management" into the SBB "PostgreSQL 17" on a diagram and saves
- **THEN** the save is rejected with 422 `TRM_PARENT_INVALID`, and nothing changes

#### Scenario: Restore below level 5

- **GIVEN** the deleted category "Integration" had a subtree 2 levels deep, and its parent, still active, has meanwhile moved to level 3
- **WHEN** Kurt restores "Integration"
- **THEN** "Integration" and its subtree are active again with "Integration" on level 1, and the restore names it as moved to the top level with the reason "Hierarchy too deep"

#### Scenario: TRM part unset

- **GIVEN** the TRM category part of the continuum model is unset
- **WHEN** Kurt sets an application component as parent of an entity of the former TRM category metatype
- **THEN** the parent is stored, and no TRM rule applies

### Requirement: SBB assignments of a category

A category SHALL be the source of at most one active "Preferred Standard" (422 `TRM_PREFERRED_NOT_UNIQUE`), and an SBB the target of at most one active "Preferred Standard", "Accepted Alternative" or "Deprecated Option" from the same category (422 `TRM_SBB_NOT_EXCLUSIVE`), on every write path; nothing SHALL change. A restored cascade SHALL leave such a connection deleted with its reason.

Trace: US-116 AC2, REQ-116 AC2, UC-19 BR-03, TRM category BR-04, owner decision 2026-12-14

#### Scenario: Assignments stored

- **WHEN** Kurt saves "Database Management" with the preferred standard "PostgreSQL 17", the accepted alternative "MySQL 8" and the deprecated option "Oracle 11g"
- **THEN** the three connections exist, and the category shows them in its three lists

#### Scenario: Same SBB in two lists

- **WHEN** Kurt saves "Database Management" with "PostgreSQL 17" as preferred standard and as accepted alternative
- **THEN** the request is rejected with 422 `TRM_SBB_NOT_EXCLUSIVE` naming `acceptedAlternativeIds`, and nothing changes

#### Scenario: Second preferred standard through the batch

- **GIVEN** "Database Management" has the preferred standard "PostgreSQL 17"
- **WHEN** Kurt connects "Database Management" to "MySQL 8" by "Preferred Standard" in a batch
- **THEN** the item is rejected with 422 `TRM_PREFERRED_NOT_UNIQUE`, and nothing changes

#### Scenario: Same SBB twice in one list on a diagram

- **GIVEN** "Database Management" has the accepted alternative "MySQL 8"
- **WHEN** Kurt draws a second "Accepted Alternative" from "Database Management" to "MySQL 8" on a diagram and saves
- **THEN** the save is rejected with 422 `TRM_SBB_NOT_EXCLUSIVE`, and nothing changes

#### Scenario: Restore that would break a rule

- **GIVEN** the "Preferred Standard" connection to "MySQL 8" was deleted, and "PostgreSQL 17" became the preferred standard
- **WHEN** Kurt restores the deleted connection to "MySQL 8"
- **THEN** the restore is rejected with 422 `TRM_PREFERRED_NOT_UNIQUE`, and "MySQL 8" stays unassigned

#### Scenario: Restored cascade with a conflicting assignment

- **GIVEN** the SBB "MySQL 8", the preferred standard of "Database Management", was deleted with its connections, and "PostgreSQL 17" then became the preferred standard
- **WHEN** Kurt restores "MySQL 8"
- **THEN** "MySQL 8" is active again, and its "Preferred Standard" connection from "Database Management" stays deleted with the reason `trm-preferred-not-unique`

#### Scenario: Same SBB in two categories

- **WHEN** Kurt makes "PostgreSQL 17" the preferred standard of "Database Management" and an accepted alternative of "Data Warehousing"
- **THEN** both are stored

### Requirement: TRM tree

`listTrmCategories` SHALL answer to `entity:read` all active categories in tree order (depth first, siblings by name, then ID), at most 5000 with `truncated`, each with level, origin, preferred standard, the numbers of accepted alternatives, deprecated options and classified active entities, the review date and `stale`. Property values SHALL be shown only when readable without an override role, unaudited.

Trace: US-115, US-117 AC2, REQ-117 AC2, UC-19 step 2, A3, REQ-160

#### Scenario: Tree with standards and counts

- **GIVEN** "Database Management" under "Data Management Services" has the preferred standard "PostgreSQL 17", two accepted alternatives and 3 classified entities, one of them deleted
- **WHEN** Michael, holding `entity:read`, lists the TRM
- **THEN** "Database Management" follows "Data Management Services" with level 2, "PostgreSQL 17", 2 accepted alternatives and 2 classified entities

#### Scenario: Stale categories

- **GIVEN** today is 2026-12-14, and "A" was last reviewed on 2025-12-13, "B" on 2025-12-14, "C" never
- **WHEN** Michael lists the TRM with `staleMonths` 12
- **THEN** "A" and "C" are stale, and "B" is not

#### Scenario: Stale-month limits

- **WHEN** Michael lists the TRM with `staleMonths` 1, 120, 0 and 121
- **THEN** the first two are answered with 200, and the last two with 400

#### Scenario: Tree limit

- **GIVEN** 5001 active categories
- **WHEN** Michael lists the TRM
- **THEN** the answer holds 5000 categories with `truncated` true, and with 5000 categories `truncated` is false

#### Scenario: Restricted review date

- **GIVEN** "Last Reviewed" is readable by the role `enterprise-architect` only
- **WHEN** a viewer without that role lists the TRM
- **THEN** every `lastReviewed` is null with `lastReviewedRestricted` true, and no `property-override-access` event is written

#### Scenario: Without permission

- **WHEN** a principal without `entity:read` lists the TRM or reads a category
- **THEN** the request is rejected with 403

### Requirement: Create and edit a category

`createTrmCategory` and `updateTrmCategory` (with `If-Match`) SHALL need `entity:write`, removing an assignment also `entity:delete`. They SHALL write name, description, evaluation criteria and the three SBB lists in one audited transaction and set "Last Reviewed" to the current UTC date on every success.

Trace: US-115 AC1, US-116, US-117 AC1, REQ-115, REQ-116, REQ-117 AC1, UC-19 steps 5–9, A1, A3, BR-05

#### Scenario: Review date on save

- **GIVEN** today is 2026-12-14 (UTC), and "Database Management" was last reviewed on 2025-06-01
- **WHEN** Kurt saves the category with new evaluation criteria
- **THEN** "Last Reviewed" is 2026-12-14, and `entity.updated` is audited

#### Scenario: Mark as reviewed without change

- **WHEN** Kurt saves "Database Management" with unchanged fields and lists
- **THEN** only "Last Reviewed" changes to today, with a new version of the category

#### Scenario: Create with review date

- **WHEN** Kurt creates the top-level category "Collaboration Services"
- **THEN** it is answered with 201, level 1 and "Last Reviewed" today, and `entity.created` is audited

#### Scenario: Name and text limits

- **WHEN** Kurt saves a category with a name of 255 characters, of 256 and an empty one, and with evaluation criteria of 2000 and 2001 characters
- **THEN** the name of 255 and the criteria of 2000 are stored, and the others are rejected with 400, and nothing changes

#### Scenario: List limits

- **WHEN** Kurt saves "Database Management" with 100 accepted alternatives, then with 101, and then with "MySQL 8" twice among the accepted alternatives
- **THEN** the first is stored, and the second and the third are rejected with 400, and nothing changes

#### Scenario: Not an SBB

- **WHEN** Kurt saves "Database Management" with the ABB "Relational DBMS" as preferred standard
- **THEN** the request is rejected with 422 naming `preferredStandardId`, and nothing changes

#### Scenario: Assignment replaced

- **GIVEN** "Database Management" has the accepted alternative "MySQL 8"
- **WHEN** Kurt saves it with the accepted alternative "MariaDB 11" instead
- **THEN** the connection to "MySQL 8" is soft-deleted, one to "MariaDB 11" is created, both audited, in one transaction

#### Scenario: Removing without entity:delete

- **WHEN** a person holding `entity:write` but not `entity:delete` removes "MySQL 8" from the accepted alternatives
- **THEN** the request is rejected with 403, and nothing changes

#### Scenario: Stale version

- **WHEN** Kurt saves "Database Management" without `If-Match`, and then with a version that is no longer current
- **THEN** the first is rejected with 428 and the second with 412, and nothing changes

#### Scenario: Blocked category

- **GIVEN** "Database Management" has an open issue of a solution
- **WHEN** Kurt saves it
- **THEN** the request is rejected with 409 `entity-blocked`, and nothing changes

#### Scenario: Continuum model incomplete

- **GIVEN** the accepted-alternative part of the continuum model is unset
- **WHEN** Kurt saves a category, and Michael lists the TRM
- **THEN** the save is rejected with 422 `CONTINUUM_MODEL_INCOMPLETE` naming `acceptedAlternative`, nothing changes, and the list is answered with 200 and `missingParts` naming `acceptedAlternative`

### Requirement: Imported categories

For an imported category, changing name, description or parent, deleting it and removing an imported assignment SHALL be rejected with 422 `IMPORTED_READ_ONLY`; own assignments, the evaluation criteria and the review date SHALL stay writable on every write path.

Trace: US-111 AC3, US-116 AC3, REQ-111 AC3, REQ-116 AC3, UC-19 E2, BR-04, ADR-049

#### Scenario: Own assignments on an imported category

- **GIVEN** "Database Management" is imported from a package
- **WHEN** Kurt sets the preferred standard "PostgreSQL 17" and evaluation criteria and saves
- **THEN** the category is stored with both and "Last Reviewed" today, and the connection is not imported

#### Scenario: Rename an imported category

- **WHEN** Kurt saves the imported "Database Management" with the name "Databases"
- **THEN** the request is rejected with 422 `IMPORTED_READ_ONLY`, and nothing changes

#### Scenario: Move an imported category

- **WHEN** Kurt moves the imported "Database Management" to the top level
- **THEN** the request is rejected with 422 `IMPORTED_READ_ONLY`, and nothing changes

#### Scenario: Remove an imported assignment

- **GIVEN** the imported "Database Management" has the imported accepted alternative "MySQL 8"
- **WHEN** Kurt saves the category without it
- **THEN** the request is rejected with 422 `IMPORTED_READ_ONLY`, and nothing changes

#### Scenario: Evaluation criteria in a batch

- **WHEN** Kurt changes the evaluation criteria of the imported "Database Management" in a batch
- **THEN** the change is stored

#### Scenario: Own subcategory under an imported category

- **WHEN** Kurt creates the subcategory "Graph Databases" under the imported "Database Management"
- **THEN** it is stored with level 3 and without origin

### Requirement: Delete a category

Deleting a category SHALL use the deletion with its cascade: the subcategories on all levels and every connection of them, including assignments and classifications, SHALL be deleted with it and restored with it.

Trace: US-115 AC2, REQ-115 AC2 (realigned), UC-19 E3, ADR-019, owner decision 2026-12-14

#### Scenario: Preview and cascade

- **GIVEN** "Security Services" has 3 subcategories, one preferred standard and 2 classified entities
- **WHEN** Kurt previews the deletion of "Security Services" and deletes it
- **THEN** the preview names 3 children and the connections, and the deletion removes the 4 categories and their connections, but not the 2 entities

#### Scenario: Restore with the cascade

- **WHEN** Kurt restores "Security Services"
- **THEN** the 4 categories and their connections are active again with their levels

### Requirement: Screen "Technical Reference Model"

SCR-033 SHALL show the TRM as the tab "Technical Reference Model" at `/continuum/trm` for `entity:read`, with the tree, the review filter, the detail panel, creating, editing, moving by drag and drop and deleting for the permissions of the operations, blocking invalid drops visually.

Trace: US-115 AC3, US-116, US-117 AC2, REQ-115 AC3, UC-19 steps 1–9, A1–A3, E1–E3

#### Scenario: Tree with badge

- **GIVEN** "Database Management" is imported from the package "OEA TRM"
- **WHEN** Michael opens the tab "Technical Reference Model"
- **THEN** the tree shows "Database Management" with the badge "Imported – OEA TRM", its preferred standard and its counts

#### Scenario: Review filter

- **WHEN** Kurt turns on "Last reviewed more than 12 months ago"
- **THEN** only stale categories and their ancestors are shown, the stale ones highlighted, a category never reviewed with "Not reviewed yet", and the filter is kept in the URL

#### Scenario: Drop blocked visually

- **WHEN** Kurt drags "Infrastructure Services" onto its descendant "Database Management", onto a level-5 category, or drags an imported category
- **THEN** no drop target is highlighted, the drop does nothing, and no request is sent

#### Scenario: Move by drag and drop

- **WHEN** Kurt drags the own category "Zero Trust Network Access" onto "Security Services"
- **THEN** the tree shows it under "Security Services" with the new level

#### Scenario: Exclusive selection in the form

- **WHEN** Kurt chooses "PostgreSQL 17" as preferred standard in the form
- **THEN** "PostgreSQL 17" is disabled in the accepted alternatives and deprecated options

#### Scenario: Imported category in the form

- **WHEN** Kurt edits the imported "Database Management"
- **THEN** name and description are read-only with the hint "Imported – name and position are locked", and the lists and the evaluation criteria are editable

#### Scenario: Delete with classified entities

- **GIVEN** "Security Services" and its subcategories have 2 classified entities
- **WHEN** Kurt deletes "Security Services"
- **THEN** the deletion dialog names the subcategories and connections and warns "2 entities are assigned to this category", without blocking

#### Scenario: Reader without write permission

- **WHEN** Michael, holding `entity:read` only, opens the tab
- **THEN** no add, edit, delete or drag action is offered

#### Scenario: Empty TRM and incomplete model

- **WHEN** Kurt opens the tab without categories, and with the TRM category part unset
- **THEN** the first shows "No TRM categories yet." with "Add category", and the second the notice "The continuum model is incomplete" naming the part
