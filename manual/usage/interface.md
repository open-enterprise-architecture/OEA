---
title: Main window, start page and shortcuts
covers:
  screens: [SCR-001, SCR-010, SCR-055]
  stories: [US-170]
---

# Main window, start page and shortcuts

This page describes what is the same on every page: the main window with its menu bar, explorer, work area and properties panel, the start page, and the keys and mouse actions that work across the screens. The pages of the individual screens describe the rest.

## The main window {#the-main-window}

After login, every page of the application stands in the same frame: the **menu bar** across the top, the **explorer** on the left, the page you work on in the **work area** in the middle, and the **properties panel** on the right. Each area scrolls on its own, so the menu bar stays where it is.

- **Explorer:** the [browser and the navigation tree](./navigation#the-explorer).
- **Work area:** the page of the menu entry you chose, for example a catalog, a diagram or the change history of an entity. The pages follow the width of the work area, so they stay readable when you open or widen a panel.
- **Properties panel:** the properties of what you selected last, see [Select and open](#select-and-open).

The frame does not show on the login page, the setup page and the pages to change the password or set up the second factor. The [portal](./portal) shows the explorer but no properties panel.

### Select and open {#select-and-open}

A click on a name selects it, and a double click opens it. The properties panel follows your last click. Navigating alone, for example with a menu or the browser's back button, keeps what you selected.

| You | An entity (in a catalog, the explorer, the lineage, a diagram) | A catalog, a diagram or a dashboard in a list or the explorer |
|---|---|---|
| click, or Tab and Space | selects it: the panel shows its **current state**, or its state in the solution if you chose it in a solution; the work area stays | opens it and selects it |
| double click, or Tab and Enter | opens its [change history](./change-history) in the work area, with *Back* to the page you came from | |

The panel shows the name, type, version, description and values of the entity, *Restricted* for a value you may not read, and the missing mandatory values. *History* opens the change history, *Show details* the window [Entity details](./entity-details). For a diagram, catalog or dashboard it shows the name, description, viewpoint or scope, creator or owner and last change, and *Open*. Before your first click it says *Nothing selected*. Clicking a shape or connection in a [diagram](./diagrams#the-canvas) shows its details panel here, in the place of the properties.

A right click on an entity name does not select it; it opens the context menu, see [Context menus](#context-menus). A click on a button inside a name does not select either.

### Collapse, resize and narrow windows {#panels}

- **Collapse:** the button at the top of a panel collapses it to a strip of 40 px; the button on the strip expands it. The focus moves to the other button.
- **Resize:** drag the edge between a panel and the work area, or focus the edge with Tab and use the arrow keys (16 px per key, towards the work area widens), *Home* (narrowest), *End* (widest) and a double click (default width). The explorer is 288 px wide at first, between 200 and 480 px; the properties panel 320 px, between 260 and 560 px. The work area keeps at least 480 px. OEA remembers widths and collapsed panels in this browser.
- **Narrow window:** below 1,024 px the panels lie over the work area. The menu buttons at the left (*Open navigation*) and right of the menu bar open them, Escape or a click beside the panel closes them, and choosing an entry closes the explorer. A click that only selects keeps it open.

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
| | *Service accounts* | the [service accounts](../administration/service-accounts) | `service-account:manage` |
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
| Edge between a panel and the work area | Arrow keys; Home, End | resize the panel by 16 px; to the narrowest or widest width. See [Collapse, resize and narrow windows](#panels) |
| Panel over the work area (narrow window) | Escape | closes the panel; the focus returns to its button |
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
| Diagram canvas | drag the background to pan; the mouse wheel zooms; drag a shape to move it and the handles of a selected shape to resize it; drag from a handle at the side of a shape to another shape to draw a connection; drag an entity type of the palette onto the canvas. See [Diagrams](./diagrams#the-canvas) |
| Diagram canvas | double click an edge to add a bend point, double click a bend point to remove it, double click the circle of n-connections to open its panel. See [Diagrams](./diagrams#connections) |
| Navigation tree | drag a folder or an entry to another place. See [Navigation tree](./navigation#reorganize-the-tree) |
| Browser, *Current state > Components* | drag a component onto another one, or onto *Components*. See [Navigation tree](./navigation#arrange-components) |
| Dashboard in edit mode | drag the handle of a widget to move it, the corner at the bottom right to resize it. See [Dashboards](./dashboards#arrange-the-widgets) |
| Chapter tree of a document | drag a chapter onto another one (into it, or above or below it). See [Documenting entities](./entity-documentation#chapters-and-nesting) |
| Dialog *Configure columns* and the dialog of a document collection | drag a row to change the order; the arrow buttons of the row do the same. See [Catalogs](./catalogs#configure-columns) |
