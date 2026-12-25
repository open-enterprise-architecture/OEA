# navigation/solution-browser Specification

## Purpose

Defines the browser tab of the sidebar: the computed "Current state" node, the plateaus and project solutions with their solutions, the categories with their counts and paged contents, who reads them, and the limits of the browser queries.

## Requirements

### Requirement: Browser tab in the sidebar

The sidebar SHALL have two tabs, "Browser" and "Navigation tree". "Browser" SHALL be active when the sidebar opens; the tab last chosen SHALL stay active while the person moves between pages. The tab "Navigation tree" SHALL show the navigation tree unchanged.

Trace: US-132 AC1, REQ-138, ADR-020

#### Scenario: Browser is the default tab

- **WHEN** Michael logs in and the sidebar opens
- **THEN** the tab "Browser" is active and shows "Current state" as its first node

#### Scenario: The navigation tree stays reachable

- **WHEN** Michael chooses the tab "Navigation tree"
- **THEN** the sidebar shows the navigation tree from "Repository"

### Requirement: Top level of the browser

The browser SHALL show "Current state" first, then one node per plateau with status `transition` or `target` in the order of the plateau overview, then the group "Projects". The baseline and realized plateaus SHALL have no node. A plateau or "Projects" without solutions SHALL stay visible with 0, greyed out.

Trace: US-132 AC1, AC2, REQ-138, REQ-140, owner decision 2026-11-18

#### Scenario: Plateaus after the current state

- **GIVEN** the baseline "AS-IS 2026", the transition plateau "2027" valid from 2027-01-01 and the target plateau "TO-BE 2030" valid from 2030-01-01
- **WHEN** Michael opens the browser
- **THEN** the top level is "Current state", "2027", "TO-BE 2030", "Projects", in this order

#### Scenario: No plateau mode

- **GIVEN** no plateau exists
- **WHEN** Michael opens the browser
- **THEN** the top level is "Current state" and "Projects"

#### Scenario: Empty plateau

- **GIVEN** the target plateau "TO-BE 2030" has no solution
- **WHEN** Michael opens the browser
- **THEN** "TO-BE 2030 (0)" is shown greyed out

### Requirement: Solutions in the browser

A solution SHALL appear when its status is neither `implemented` nor `archived`: a plateau solution under its target plateau, a project solution under "Projects", each sorted by name, case-insensitively. A solution SHALL appear only there, never as a top-level node.

Trace: US-132 AC2, AC3, REQ-138, REQ-140, owner decision 2026-11-18

#### Scenario: Plateau and project solutions

- **GIVEN** the plateau solution "CRM Migration" with target plateau "2027" and the project solution "ERP Upgrade", both `draft`
- **WHEN** Michael opens the browser
- **THEN** "CRM Migration" is listed under "2027" and "ERP Upgrade" under "Projects"

#### Scenario: Live solution leaves the browser

- **GIVEN** the project solution "ERP Upgrade" went live and has status `implemented`
- **WHEN** Michael opens the browser
- **THEN** "ERP Upgrade" is not listed, and its entities count under "Current state"

#### Scenario: Archived solution is hidden

- **GIVEN** the solution "Old Portal" has status `archived`
- **WHEN** Michael opens the browser
- **THEN** "Old Portal" is not listed

### Requirement: Categories and counts

"Current state" SHALL have the categories Components (element entities), Connections, Catalogs, Diagrams and Dashboards, without deleted objects; of catalogs and dashboards only shared ones and the reader's own. A solution SHALL have the category Components (its deltas). Each SHALL show its count; an empty one SHALL be greyed out, not hidden.

Trace: US-133 AC1, AC2, US-176 AC1, AC2, REQ-139, REQ-218, owner decisions 2026-11-18 to 2026-12-23

#### Scenario: Categories of the current state

- **GIVEN** 4 element entities, 2 connections and no catalog, and one more element entity that is deleted
- **WHEN** Kurt expands "Current state"
- **THEN** it shows "Components (4)", "Connections (2)" and "Catalogs (0)", the last one greyed out

#### Scenario: Components of a solution

- **GIVEN** "CRM Migration" has a delta `new` "CRM Cloud", a delta `modified` for "SAP ERP" and a delta `retiring` for "Legacy CRM"
- **WHEN** Kurt expands "CRM Migration"
- **THEN** it shows exactly "Components (3)"

#### Scenario: Solution without deltas

- **GIVEN** "ERP Upgrade" has no delta
- **WHEN** Kurt expands "ERP Upgrade"
- **THEN** it shows "Components (0)" greyed out

#### Scenario: Category Diagrams

- **GIVEN** the diagrams "Order to Cash" and "Procure to Pay"
- **WHEN** Kurt expands "Current state"
- **THEN** it shows "Diagrams (2)"

#### Scenario: No diagrams

- **WHEN** Kurt expands "Current state" and there is no diagram
- **THEN** it shows "Diagrams (0)" greyed out

#### Scenario: Dashboards of others

- **GIVEN** two shared dashboards, a personal one of Kurt and a personal one of Michael
- **WHEN** Kurt, who also holds `settings:manage`, expands "Current state"
- **THEN** it shows "Dashboards (3)", and neither the count nor the list reveals the one of Michael

#### Scenario: No dashboards

- **WHEN** Kurt expands "Current state" and there is no dashboard he sees
- **THEN** it shows "Dashboards (0)" greyed out

### Requirement: Contents of a category

A category SHALL list its objects by name (ignoring case), then ID, in pages of 1 to 200 (default 50) with "Load more". "Components" of "Current state" SHALL list the root level; elements with children expand. Items SHALL show metatype abbreviation, folder icon or delta type. A click SHALL select an entity or delta, a double click or Enter open its history; a catalog SHALL open.

Trace: US-133 AC1, AC2, US-135 AC1, US-136 AC1, US-170 AC7, REQ-139, REQ-141

#### Scenario: Delta types in a solution

- **GIVEN** the deltas of "CRM Migration" from above
- **WHEN** Kurt expands "Components (3)"
- **THEN** it lists "CRM Cloud" marked new, "Legacy CRM" marked retiring and "SAP ERP" marked modified, in this order

#### Scenario: Second page

- **GIVEN** 51 element entities without a parent
- **WHEN** Kurt expands "Components (51)" of "Current state" and chooses "Load more"
- **THEN** the first page lists 50 entities and the second page the 51st

#### Scenario: Open an entity

- **GIVEN** a catalog is open
- **WHEN** Kurt clicks "SAP ERP" under "Current state"
- **THEN** the properties panel shows "SAP ERP" and the catalog stays open
- **AND** a double click or Enter opens the change history of "SAP ERP"

#### Scenario: Entity of a solution

- **GIVEN** the deltas of "CRM Migration" from above
- **WHEN** Kurt clicks "Legacy CRM" under "Components (3)", and later double-clicks it and the proposed "CRM Cloud"
- **THEN** the panel shows "Legacy CRM" in the state of "CRM Migration", the double click opens the change history of "Legacy CRM" in the repository, and the one of the proposed "CRM Cloud" shows its one entry

#### Scenario: Nested components

- **GIVEN** "Finance module" has the parent "SAP S/4HANA", and "Finance landscape" is a structuring aid holding "Payroll"
- **WHEN** Kurt expands "Components" of "Current state"
- **THEN** the root level lists "Finance landscape" with a folder icon and "SAP S/4HANA", and expanding them shows "Payroll" and "Finance module"

#### Scenario: Child of a deleted parent

- **GIVEN** "Finance module" has the parent "SAP S/4HANA", and "SAP S/4HANA" was deleted
- **WHEN** Kurt expands "Components" of "Current state"
- **THEN** "Finance module" is listed at the root level

### Requirement: Who reads the browser

Reading the browser SHALL need `entity:read`; without it the sidebar SHALL show the browser of the portal to a holder of `portal:read` and else no tab "Browser". Catalogs SHALL count and list only instance catalogs and the reader's own personal ones. Names SHALL be shown as text, never as markup.

Trace: US-132, US-133, US-175, ADR-032, owner decision 2026-11-18, design D4 of us-175-portal-frame

#### Scenario: Reader without entity:read

- **WHEN** a person without `entity:read` reads the browser
- **THEN** the answer is 403

#### Scenario: Another person's personal catalog

- **GIVEN** Kurt has the personal catalog "Kurt's Candidates" and there is one instance catalog
- **WHEN** Franz expands "Current state"
- **THEN** it shows "Catalogs (1)", and Kurt sees "Catalogs (2)"

#### Scenario: Markup in a solution name

- **GIVEN** a solution named `<img src=x onerror=alert(1)>`
- **WHEN** Franz opens the browser
- **THEN** the name is shown literally, and no script runs

### Requirement: Limits of the browser queries

A page of a category SHALL hold 1 to 200 objects; 0 or 201 SHALL give 400, as SHALL a page below 0. A category that the scope does not have SHALL give 422 naming `category`; a `solutionId` missing for a solution or given for the current state SHALL give 422 naming `solutionId`. A solution that does not exist SHALL give 404; one that is `implemented` or `archived` SHALL still list its deltas.

Trace: US-133, ADR-032

#### Scenario: Page size at the limits

- **WHEN** Kurt reads a category with `pageSize` 200, then with 201, then with 1, then with 0
- **THEN** 200 and 1 are accepted, and 201 and 0 give 400

#### Scenario: Category a solution does not have

- **WHEN** Kurt reads the category `connections` of the solution "CRM Migration"
- **THEN** the answer is 422 naming `category`

#### Scenario: Unknown solution

- **WHEN** Kurt reads the components of a solution ID that does not exist
- **THEN** the answer is 404

### Requirement: Arrange components in the browser

Holders of `entity:write` SHALL set the parent of a component of "Current state" by dragging it onto another component or onto "Components" (root level), or with "Move to…" for keyboard and touch. They SHALL create a structuring aid with "New structuring aid"; holders of `entity:delete` too SHALL delete one after a warning naming its number of children.

Trace: US-135 AC1–AC3, US-136 AC1–AC3, REQ-141

#### Scenario: Drag a component onto another one

- **WHEN** Michael drags "Finance module" onto "SAP S/4HANA"
- **THEN** "Finance module" is shown under "SAP S/4HANA", and "Connections" counts one more connection when the composition was created

#### Scenario: Invalid drop target

- **GIVEN** "Finance module" has the parent "SAP S/4HANA"
- **WHEN** Michael drags "SAP S/4HANA" onto "Finance module"
- **THEN** the drop is refused and nothing is sent

#### Scenario: Delete a structuring aid

- **GIVEN** the structuring aid "Finance landscape" with 3 children
- **WHEN** Kurt chooses "Delete" on it
- **THEN** a warning says that its 3 children move to the root level and are not deleted, and after confirming they are at the root level

#### Scenario: Reader without entity:write

- **WHEN** Franz, holding only `viewer`, opens the browser
- **THEN** he can neither drag components nor sees "Move to…", "New structuring aid" or "Delete"

### Requirement: Diagrams in the browser

The category Diagrams SHALL list the diagrams by name, case-insensitively, then by ID, in pages of 1 to 200 (default 50) with "Load more", each with the notation of its viewpoint as marker. A diagram SHALL open its page. A solution SHALL NOT have the category Diagrams: reading it SHALL give 422 naming `category`.

Trace: US-133, REQ-139, owner decision 2026-11-19

#### Scenario: Diagrams listed

- **GIVEN** the diagrams "Procure to Pay" with a `bpmn2` viewpoint and "Order to Cash" with an `archimate3` viewpoint
- **WHEN** Kurt expands "Diagrams (2)"
- **THEN** it lists "Order to Cash" marked `archimate3`, then "Procure to Pay" marked `bpmn2`

#### Scenario: Open a diagram

- **WHEN** Kurt chooses "Order to Cash" under "Diagrams"
- **THEN** the page of the diagram opens

#### Scenario: Second page

- **GIVEN** 51 diagrams
- **WHEN** Kurt expands "Diagrams (51)" and chooses "Load more"
- **THEN** the first page lists 50 diagrams and the second page the 51st

#### Scenario: Category of a solution

- **WHEN** Kurt reads the category `diagrams` of the solution "CRM Migration"
- **THEN** the answer is 422 naming `category`

### Requirement: Dashboards in the browser

The category Dashboards SHALL list the shared dashboards and the reader's own by name, case-insensitively, then by ID, in pages of 1 to 200 (default 50) with "Load more". A click SHALL open a dashboard and select it for the properties panel. A solution SHALL NOT have the category: reading it SHALL give 422 naming `category`.

Trace: US-176 AC1, AC2, AC3, REQ-218, design D1, D2

#### Scenario: Open a dashboard

- **WHEN** Kurt clicks "IT Costs" under "Dashboards (3)"
- **THEN** the dashboard opens in a tab of the work area, and the properties panel shows its details

#### Scenario: Second page

- **GIVEN** 51 shared dashboards
- **WHEN** Kurt expands "Dashboards (51)" and chooses "Load more"
- **THEN** the first page lists 50 dashboards and the second page the 51st

#### Scenario: Page size at the limits

- **WHEN** Kurt reads the category with `pageSize` 200, 201, 1 and 0
- **THEN** 200 and 1 are accepted, and 201 and 0 give 400

#### Scenario: Category of a solution

- **WHEN** Kurt reads the category `dashboards` of the solution "CRM Migration"
- **THEN** the answer is 422 naming `category`

### Requirement: Explorer follows dashboards

When a dashboard the reader sees is created, renamed, shared or deleted, also by the reader, the browser and the navigation tree SHALL show it within 2 seconds (p95) without a reload, keeping what is expanded and the focus; an open dialog or a drag SHALL defer the read. A collapsed explorer or a tab not shown SHALL read nothing and SHALL read once when shown. An older answer SHALL NOT replace a newer one.

Trace: US-176 AC5, REQ-198, design D4

#### Scenario: Shared meanwhile

- **GIVEN** Kurt has "Dashboards (3)" expanded
- **WHEN** Michael shares his personal dashboard "Cloud Spending"
- **THEN** the category shows 4 and lists it, and it stays expanded

#### Scenario: Deleted meanwhile

- **GIVEN** "IT Costs" is placed in "Finance", and Kurt has the navigation tree open
- **WHEN** Anna deletes "IT Costs"
- **THEN** the entry disappears, and the open folders stay open

#### Scenario: Own change

- **WHEN** Kurt creates the shared dashboard "Run Costs" on the page "Dashboards"
- **THEN** his explorer counts and lists it without a reload

#### Scenario: Personal dashboard of another person

- **WHEN** Michael renames his personal dashboard
- **THEN** the explorer of Franz, who does not hold `settings:manage`, reads nothing, and no explorer shows its name

#### Scenario: Dialog open

- **GIVEN** Kurt has the dialog "Move to…" of the tree open
- **WHEN** a shared dashboard placed in "Finance" is deleted
- **THEN** the tree reads nothing until he closes the dialog, and then reads once

#### Scenario: Collapsed explorer

- **GIVEN** Kurt has collapsed the explorer
- **WHEN** a shared dashboard is created
- **THEN** nothing is read, and expanding the explorer shows the new count

#### Scenario: Answer overtaken by an own move

- **WHEN** Kurt moves an entry while a read after a hint is on its way, and that read answers last
- **THEN** the tree shows his move

#### Scenario: Background read fails

- **WHEN** the read after such a change fails
- **THEN** the explorer keeps what it shows
