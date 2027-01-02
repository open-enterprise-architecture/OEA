---
title: Main window, start page and shortcuts
covers:
  screens: [SCR-001, SCR-010, SCR-055]
  stories: [US-170, US-172, US-173, US-174, US-169, US-175, US-176, US-179]
---

# Main window, start page and shortcuts

This page describes what is the same on every page: the main window with its menu bar, explorer, work area and properties panel, the start page, and the keys and mouse actions that work across the screens. The pages of the individual screens describe the rest.

## The main window {#the-main-window}

After login, every page of the application stands in the same frame: the **menu bar** across the top, the **explorer** on the left, the page you work on in the **work area** in the middle, and the **properties panel** on the right. Each area scrolls on its own, so the menu bar stays where it is.

- **Explorer:** the [browser and the navigation tree](./navigation#the-explorer).
- **Work area:** the pages you opened, each in a [tab](#tabs): a catalog, a diagram or the change history of an entity. The pages follow the width of the work area, so they stay readable when you open or widen a panel.
- **Properties panel:** the properties of what you selected last, see [Select and open](#select-and-open).

The frame does not show on the login page, the setup page and the pages to change the password or set up the second factor. The [portal](./portal#frame) stands in the same frame: with only `portal:read` its explorer and its properties panel are read-only.

### Select and open {#select-and-open}

A click on a name selects it, and a double click opens it. The properties panel follows your last click. Navigating alone, for example with a menu, the browser's back button or by changing tabs, keeps what you selected.

| You | An entity (in a catalog, the explorer, the lineage, a diagram) | A catalog, a diagram or a dashboard in a list or the explorer |
|---|---|---|
| click, or Tab and Space | selects it: the panel shows its **current state**, or its state in the solution if you chose it in a solution; the work area stays | opens it and selects it |
| double click, or Tab and Enter (in a catalog where you may edit, Enter [edits the cell](./catalogs#edit-cells)) | opens its [change history](./change-history) in a new [tab](#tabs) beside the page, with *Back* to the page you came from | |

The panel shows the name, type, version, description and values of the entity, *Restricted* for a value you may not read, and the missing mandatory values and connections. *History* opens the change history, *Show details* the window [Entity details](./entity-details). For a diagram, catalog or dashboard it shows the name, description, viewpoint or scope, creator or owner and last change, and *Open*. Where you may change it, the panel offers inputs, see [Change in the properties panel](#edit-in-panel). Before your first click it says *Nothing selected*. Clicking a shape or connection in a [diagram](./diagrams#the-canvas) shows its details panel here, in the place of the properties.

A right click on an entity name does not select it; it opens the context menu, see [Context menus](#context-menus). A click on a button inside a name does not select either.

### Change in the properties panel {#edit-in-panel}

Where you may change what you selected, the panel shows inputs instead of text. This works for an entity (in the repository and in a solution), a diagram, a catalog and a dashboard, in every view, not only beside a diagram. You need the permission that the page of the object asks for: `entity:write` for an entity and a diagram (and a role with write access to the property for a value), `catalog:manage` for a shared catalog (a personal catalog is your own), and the right to edit for a dashboard.

<Screenshot name="properties-panel-edit" alt="Properties panel with a changed description, the buttons Save and Discard" />

- **What you can change:** the name (1 to 255 characters), the description (up to 2,000 characters for an entity, a diagram and a dashboard, 1,000 for a catalog) and the values of the properties your role may write. A value you may not read shows *Restricted* and has no input. Where nothing may be changed, the panel stays as text; in a solution it also says why, for example *This solution is completed; its content can no longer be changed.* For an imported entity it says that the package locks the name and the description while your own properties can be changed.
- **Save and discard:** *Save* and *Discard* appear as soon as an input differs from what is stored. *Save* stores only what you changed; the version of the entity grows by one. A refused value shows its message at the field and keeps what you typed, and the focus moves to the first such field. *Discard* sets every input back.
- **Add a missing connection:** if the entity lacks a [mandatory connection](../administration/metamodel-editing#mandatory-connections), the panel offers a field for it. Search for the entity at the other end and choose *Add connection*; the connection is written at once, without *Save*. This also works for an imported entity, but not in the state of a solution.
- **In a solution:** if you selected the entity in the state of a solution, the button reads *Save in solution*. A modified entity is captured in the solution, the change of a proposed entity goes to its change, and the repository stays as it is. A retiring entity, an entity of a completed solution and a proposal of another solution are read-only, with the reason shown.
- **Changes of others:** if someone saves a field you are editing, your value stays and a notice shows theirs with *Take over* and *Keep mine*. Fields you did not touch update at once. If the entity is deleted meanwhile, your inputs stay, but cannot be saved.
- **Changes kept without a connection:** when a change in a solution could not be sent, the status line under the menu bar says *Offline – N changes kept on this device*, *Session ended – N changes kept on this device* (with *Log in again*), *Merging…* or *N changes saved, M not applied*, with a link to each solution that holds changes. It is read aloud politely and uses text, not only color. Logging out with changes kept asks first (*N changes made offline will be lost*); see [Changes without a connection](./solutions#offline). In the properties panel of a solution the same applies.
- **Chapters kept without a connection:** a chapter you wrote offline in a document is kept on the device, and the status line adds one line each, in the same polite region: *Offline – N chapters kept on this device*, *Session ended* with *Log in again*, *Merging kept chapters…*, *N chapters merged*, *N texts not applied* with a link to the page **Texts not applied**, and a note when kept chapters were deleted because you may no longer change them or could not be read. See [Written without a connection](./entity-documentation#written-without-a-connection).
- **Unsaved inputs are not lost silently:** before you select another object or log out, a question names the object and offers *Save*, *Discard* and *Stay*; closing or reloading the browser tab asks too. Collapsing the panel, changing tabs and opening another page keep your inputs without a question. If your session ends, your inputs stay in this browser tab; after you log in again as the same person, they are merged with the current values. Another person logging in never sees them. OEA does not store them on disk.
- **Renamed objects:** a renamed diagram, catalog or dashboard shows its new name at once in the explorer and the tabs. A page that is open on the same object takes the new name and version over, so that its next save does not fail because of your change.

With only `portal:read`, the properties panel in the [portal](./portal#frame) shows what you selected read-only. With `entity:read` you have the same panel on the portal pages as everywhere else, editing included if your permissions allow it.

### Tabs and two sides {#tabs}

Every page you open stands in a **tab** above the work area, and no page replaces another. A catalog stays open, with its filter and position, when you open the history of one of its entities; a page that is open already is activated instead of being opened a second time. OEA never limits the number of tabs and never closes one by itself.

- **Open:** choose a menu entry or an entry in the explorer, follow a link, or double-click an entity. The page opens in a new tab beside the one you are on.
- **Switch:** click a tab, or move the focus into the tabs with Tab, move with the left and right arrow keys, *Home* and *End*, and press Enter or Space. A tab shows again what you left: filter, position, the open section, the selection in a diagram and what you typed and did not save. A tab with an input that is not saved carries a dot with the text *unsaved inputs*. The button at the end of the tabs, *Open pages*, lists all tabs by name (with a search field from 10 tabs on).
- **Close:** the cross of the tab, the middle mouse button, the Delete key, or the menu of the tab (right click, Shift+F10 or the menu key), which also has *Close others*. The tab used last becomes active. When you close the last tab, the start page opens; the start page alone cannot be closed.
- **Unsaved inputs:** closing a tab, logging out, and following a link to a page without the frame (login) ask first when something is not saved, and name what: *Save* where the page can save it, *Discard* or *Stay*. If saving fails, the tab stays open with your input. Changing tabs never asks. When you close or reload the browser tab, the browser asks. Chapters of a document and the settings forms are protected; a form in a dialog is covered by the dialog.
- **Two sides:** drag a tab to the left or right third of the work area, or choose *Move to the side* in its menu. Both sides stay visible; a click or the focus in one makes it active, and new pages open there. The border between the sides moves by mouse, or with the arrow keys (16 px), *Home*, *End* and a double click; each side stays at least 360 px wide. The properties panel follows your last click in either side. If the work area is narrower than 720 px, the tabs of both sides show as tabs of one; nothing is closed or loaded again, and the sides return when there is room.
- **Back and reload:** the address names the active tab with its view state. The browser's *Back* leads to the tab you were on before and opens it again if you closed it. After a reload the tabs of this browser tab are open again, on their sides and with the same one active; unsaved inputs are not restored. Logging out, or logging in as another person, forgets the tabs; when your session merely ends, you find them again after you log in.
- **Tabs in the background:** they are out of reach for the keyboard and for screen readers, react to no key (for example Ctrl+Z), and leave the presence list and the live session of a diagram after one minute, unless a change is not sent yet or the properties panel shows that diagram. When you show a tab again, it shows what it had and reads again in the background.

### Collapse, resize and narrow windows {#panels}

- **Collapse:** the button at the top of a panel collapses it to a strip of 40 px; the button on the strip expands it. The focus moves to the other button.
- **Resize:** drag the edge between a panel and the work area, or focus the edge with Tab and use the arrow keys (16 px per key, towards the work area widens), *Home* (narrowest), *End* (widest) and a double click (default width). The explorer is 288 px wide at first, between 200 and 480 px; the properties panel 320 px, between 260 and 560 px. The work area keeps at least 480 px. OEA remembers widths and collapsed panels in this browser.
- **Narrow window:** below 1,024 px the panels lie over the work area. The menu buttons at the left (*Open navigation*) and right of the menu bar open them, Escape or a click beside the panel closes them, and choosing an entry closes the explorer. A click that only selects keeps it open.

## The message log {#message-log}

The log lies under the work area, between the explorer and the properties panel. It is closed at first; the strip *Message log* opens it, and the same button closes it. You need the permission `entity:read`; the log is not part of the web portal.

- **Height:** drag its upper edge, or focus it with Tab and use the arrow keys (16 px per key, up enlarges), *Home* (lowest, 120 px), *End* (highest, 480 px) and a double click (200 px). The work area above it keeps at least 240 px. OEA remembers the height and whether the log is open in this browser.
- **Narrow window:** below 1,024 px the log lies over the work area at the bottom. The button *Message log* in the menu bar opens it, Escape closes it and returns the focus to the button.

### Tab Validation {#log-validation}

The tab lists what is open in the repository, with the number of rows: a **missing mandatory value** (error), a **missing mandatory connection** (error), a **missing recommended value** (warning) and an **open issue of a solution** (error) that blocks the go-live. Each row shows the severity, the entity with its type, the field, the message and the solution. You see only what you may read: a value you may not read is neither listed nor counted.

- **Filter:** by severity, by type, and with *Only this view* by what the page in the work area shows, for example the entities of a catalog, the shapes of a diagram or the changes of a solution. *Only this view* is disabled on a page without such a scope.
- **Load more:** the log loads 50 rows and then 50 more, up to 1,000. Above that it asks you to narrow the filter.
- **Live update:** the list follows the changes of others without a reload; a solved problem leaves it within 2 seconds. A screen reader hears the changed number.
- **Keys:** the list has one tab stop; Up, Down, *Home* and *End* move between the rows, Enter opens the row.

A click on a row selects the entity and shows it in the properties panel. A **double click or Enter** also opens its change history and puts the cursor into the field concerned, in the properties panel, or in the details panel of a diagram that is open beside it and draws the entity (the shape or the connection is selected and shown). If you have unsaved inputs in the properties panel, OEA asks first, as for every other selection. A row of an open issue opens the solution with the dialog of its open issues and the cursor at this issue; without the permission to resolve it, the solution opens with the issue marked in its list. A proposed entity of a solution opens its change history in the solution. If the field is not available any more, the panel says so.

### Tab Recent changes {#log-recent}

The tab lists the latest changes of the repository, newest first, with time, entity, type, version, person and the changed fields. Values are not shown; a field you may not read is named *(restricted)*, and a field that is hidden from you is left out. A **creation** is version 1, a restored version says *Restored from version N*. A **deletion** and the **restore of a deleted entity** are rows of their own, for example *Deleted, with 7 dependent objects*: the children and connections taken along are counted and have no row. An entity that is deleted now is marked *(deleted)* in all its rows. Deletions from before the log recorded them are listed; their restores are not.

A double click or Enter opens the change history of the entity, also for a deleted one. The tab follows the changes of others and loads more with *Load more*.

### Values of selection lists

A value of a selection list shows in your language in every view: in the properties panel, the details panel of a diagram, the change history, comparisons and tables of dashboards. A value without a translation shows as it is stored.

## The header {#the-header}

The menu bar runs across the top of every page. Its links stand in five menus; a menu shows only the links you may use, and a menu without any is not shown. Below 1,024 px one menu *Menu* holds all of them under the names of the groups.

| Menu | Entry | Opens | Shown with |
|---|---|---|---|
| *OEA* | | the start page | everybody |
| *Repository* | *Catalogs* | the [catalogs](./catalogs) | `entity:read` |
| | *Dashboards* | the [dashboards](./dashboards) | `entity:read` |
| | *Diagrams* | the [diagrams](./diagrams) | `entity:read` |
| | *Deleted entities* | the [deleted entities](./deleted-entities) | `entity:restore` |
| | *Portal* | the [portal](./portal) | `portal:read` |
| *Solutions* | *Solutions* | the [solutions](./solutions) | `entity:read` |
| | *Plateaus* | the [plateaus](./plateaus) | `plateau:write`, `plateau:go-live` or `solution:write` |
| *Analysis* | *Data lineage* | the [data lineage](./data-lineage) | `entity:read` |
| | *Enterprise Continuum* | the [Enterprise Continuum](./continuum), the library of building blocks | `entity:read` |
| *Metamodel* | *Metamodel* | the [metamodel](../administration/metamodel-editing) | `entity:read` or `metamodel:write` |
| | *Property visibility* | [property visibility](../administration/property-visibility) | `visibility:configure` |
| | *Override roles* | the [override roles](../administration/property-visibility#override-roles) | `visibility:configure` |
| *Administration* | *Authorization roles* | [roles and permissions](../administration/roles-and-permissions) | `role:assign` |
| | *Approval requests* | the [approval requests](../administration/four-eyes-approval) | `role:assign` |
| | *Persons* | the [persons and their personal data](../administration/persons) | `person:manage` |
| | *Service accounts* | the [service accounts](../administration/service-accounts) | `service-account:manage` |
| | *Audit log* | the [audit log](../administration/audit-log) | `audit:read` |
| | *System settings* | the [system settings](../administration/diagram-rendering) | `settings:manage` |

At the right of the menu bar are the bell with the unread [notifications](../administration/four-eyes-approval#notifications), your name, which opens your [profile](./login#your-profile), and *Log out*, which ends your session and opens the login page; without a session it shows *Log in* instead. Open a menu with Enter, Space or the Down key and move through it with the arrow keys; the page you are on is marked as the current one.

The header has **no global search, no language menu and no switch for the color scheme**. You find things through the lists, the [explorer](./navigation) and the search fields of the individual pages. You change the language of the user interface in your [profile](./login#your-profile).

## The start page

The start page (the address `/`, reached with *OEA* in the menu bar) shows:

- a short text about the release;
- the notice *Setup required* with the button *Set up the instance* while the instance has no system admin account yet; the button opens the setup page (see [First administrator](../setup/first-administrator));
- the card *Import starter configuration* for a person with `metamodel:write` while the instance has no entity type of its own (see [Metamodel packages](../administration/metamodel-packages#import-the-starter-configuration));
- the state of the *Backend*: *UP* when the backend answers, *DOWN* when it does not.

## Keyboard and mouse {#keyboard-and-mouse}

Every action that you do with the mouse can also be done with the keyboard. Move with Tab and Shift+Tab, press Enter or Space on a button, and use the keys below where the screens offer them.

### Context menus

| Action | Keys and mouse |
|---|---|
| Open the context menu of an entity name (*Show details*, *Show lineage*) | right click, or Tab to the name and Shift+F10 or the context menu key. See [Entity details](./entity-details#open-the-details) |
| Open the menu of a selected shape or edge in a diagram | right click, or Shift+F10 or the context menu key. See [Diagrams](./diagrams#connections) |
| Open the menu of a box in the lineage graph | right click, Shift+F10 or the context menu key. See [Data lineage](./data-lineage#page) |
| Open the menu of a folder or an entry in the explorer | the button *…* next to it, see [Navigation tree](./navigation#folders) |

### Keys

| Where | Key | Effect |
|---|---|---|
| Diagram canvas, shape selected | Arrow keys; with Shift | move the shape by 1 pt; by 10 pt. See [Diagrams](./diagrams#the-canvas) |
| Diagram canvas, shape or edge selected | Delete | *Remove from diagram* |
| Diagram canvas, shape or edge selected, with `entity:delete` | Ctrl+Delete | *Delete from repository* |
| Diagram canvas | Escape | closes the context menu; the details panel in the properties panel stays |
| Diagram canvas, name of a new shape | Enter; Escape | confirms the name; discards the shape |
| Diagram canvas, edge or the circle of n-connections | Enter or Space | selects the edge; opens the panel of the n-connections |
| Details panel and connection panel of a diagram | Escape | in the properties panel: returns the focus to the canvas; beside the canvas of an embedded diagram: closes the panel |
| Name of an entity | Space; Enter | selects it, see [Select and open](#select-and-open); opens its change history |
| Cell of a catalog, with `entity:write` | F2 or Enter; arrow keys | edits it; move to the next cell. See [Edit in the table](./catalogs#edit-cells) |
| Edge between a panel and the work area | Arrow keys; Home, End | resize the panel by 16 px; to the narrowest or widest width. See [Collapse, resize and narrow windows](#panels) |
| Panel over the work area (narrow window) | Escape | closes the panel; the focus returns to its button |
| Message log, list | Up, Down; Home, End; Enter | move between the rows; open the row (history and field). See [The message log](#message-log) |
| Upper edge of the message log | Arrow keys; Home, End | change the height by 16 px; to the lowest or highest. See [The message log](#message-log) |
| Lineage graph | Enter or Space | selects the focused box |
| Window *Entity details* | Escape | closes the window; the focus returns to the name |
| Dashboard in edit mode, handle of a widget | Arrow keys; with Shift | move the widget by one cell; resize it by one cell. See [Dashboards](./dashboards#arrange-the-widgets) |
| Chapter tree of a document | Up and Down | select the chapter above or below |
| Chapter tree of a document | Alt+Up, Alt+Down | move the chapter among its siblings |
| Chapter tree of a document | Alt+Left, Alt+Right | move the chapter one level up, or into the sibling above. See [Documenting entities](./entity-documentation#chapters-and-nesting) |
| Dialog of a document collection, chapter row | Alt+Up, Alt+Down | move the chapter. See [Editing the metamodel](../administration/metamodel-editing#document-collections) |
| Dialog of a property, field for a new value of a selection list | Enter | adds the value |
| Link of the editor of a document | Enter in the address field | applies the link |
| Rows with *History* in a catalog | Ctrl, Shift or Alt with the click, or the middle mouse button | opens the history the way your browser opens a link, for example in a new tab |

### Drag and drop and double click

| Where | Action |
|---|---|
| Name of an entity | double click opens its [change history](./change-history), a click selects it. See [Select and open](#select-and-open) |
| Edge between a panel and the work area | drag to resize the panel, double click for the default width |
| Row of the message log | a click selects the entity, a double click opens its history and puts the cursor into the field. See [The message log](#message-log) |
| Upper edge of the message log | drag to change the height, double click for 200 px |
| Diagram canvas | drag the background to pan; the mouse wheel zooms; drag a shape to move it and the handles of a selected shape to resize it; drag from a handle at the side of a shape to another shape to draw a connection; drag an entity type of the stencil list onto the canvas (a pop-up asks for its name). See [Diagrams](./diagrams#the-canvas) |
| Diagram canvas | double click an edge to add a bend point, double click a bend point to remove it, double click the circle of n-connections to open its panel. See [Diagrams](./diagrams#connections) |
| Navigation tree | drag a folder or an entry to another place. See [Navigation tree](./navigation#reorganize-the-tree) |
| Browser, *Current state > Components* | drag a component onto another one, or onto *Components*. See [Navigation tree](./navigation#arrange-components) |
| Dashboard in edit mode | drag the handle of a widget to move it, the corner at the bottom right to resize it. See [Dashboards](./dashboards#arrange-the-widgets) |
| Chapter tree of a document | drag a chapter onto another one (into it, or above or below it). See [Documenting entities](./entity-documentation#chapters-and-nesting) |
| Dialog *Configure columns* and the dialog of a document collection | drag a row to change the order; the arrow buttons of the row do the same. See [Catalogs](./catalogs#configure-columns) |
