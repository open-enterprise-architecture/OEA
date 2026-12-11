---
title: Header, start page and shortcuts
covers:
  screens: [SCR-001, SCR-055]
  stories: []
---

# Header, start page and shortcuts

This page describes what is the same on every page: the header, the start page, and the keys and mouse actions that work across the screens. The pages of the individual screens describe the rest.

## The header

The header runs across the top of every page. Which entries it shows depends on your permissions; an entry you may not use is not shown.

| Entry | Opens | Shown with |
|---|---|---|
| *OEA* | the start page | everybody |
| menu button (narrow screens) | the sidebar, see [Navigation tree](./navigation#the-sidebar); its label is *Open navigation* | `entity:read` |
| *Portal* | the [portal](./portal) | `portal:read` |
| *Catalogs* | the [catalogs](./catalogs) | `entity:read` |
| *Dashboards* | the [dashboards](./dashboards) | `entity:read` |
| *Diagrams* | the [diagrams](./diagrams) | `entity:read` |
| *Data lineage* | the [data lineage](./data-lineage) | `entity:read` |
| *Enterprise Continuum* | the [Enterprise Continuum](./continuum), the library of building blocks | `entity:read` |
| *Deleted entities* | the [deleted entities](./deleted-entities) | `entity:restore` |
| *Solutions* | the [solutions](./solutions) | `entity:read` |
| *Plateaus* | the [plateaus](./plateaus) | `plateau:write`, `plateau:go-live` or `solution:write` |
| *Metamodel* | the [metamodel](../administration/metamodel-editing) | `entity:read` or `metamodel:write` |
| *Property visibility* | [property visibility](../administration/property-visibility) | `visibility:configure` |
| *Override roles* | the [override roles](../administration/property-visibility#override-roles) | `visibility:configure` |
| *Authorization roles* | [roles and permissions](../administration/roles-and-permissions) | `role:assign` |
| *Service accounts* | the [service accounts](../administration/service-accounts) | `service-account:manage` |
| *System settings* | the [system settings](../administration/diagram-rendering) | `settings:manage` |
| your name | your [profile](./login#your-profile) | logged in |
| *Log out* | ends your session and opens the login page | logged in |
| *Log in* | the login page | not logged in |

On a narrow screen the sidebar with the browser and the navigation tree is hidden; the menu button at the left of the header opens it, and choosing an entry closes it again.

The header has **no global search, no language menu and no switch for the color scheme**. You find things through the lists, the [sidebar](./navigation) and the search fields of the individual pages. You change the language of the user interface in your [profile](./login#your-profile).

## The start page

The start page (the address `/`, reached with *OEA* in the header) shows:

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
| Open the menu of a folder or an entry in the sidebar | the button *…* next to it, see [Navigation tree](./navigation#folders) |

### Keys

| Where | Key | Effect |
|---|---|---|
| Diagram canvas, shape selected | Arrow keys; with Shift | move the shape by 1 pt; by 10 pt. See [Diagrams](./diagrams#the-canvas) |
| Diagram canvas, shape or edge selected | Delete | *Remove from diagram* |
| Diagram canvas, shape or edge selected, with `entity:delete` | Ctrl+Delete | *Delete from repository* |
| Diagram canvas | Escape | closes the context menu and the details panel |
| Diagram canvas, name of a new shape | Enter; Escape | confirms the name; discards the shape |
| Diagram canvas, edge or the circle of n-connections | Enter or Space | selects the edge; opens the panel of the n-connections |
| Details panel and connection panel of a diagram | Escape | closes the panel |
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
| Diagram canvas | drag the background to pan; the mouse wheel zooms; drag a shape to move it and the handles of a selected shape to resize it; drag from a handle at the side of a shape to another shape to draw a connection; drag an entity type of the palette onto the canvas. See [Diagrams](./diagrams#the-canvas) |
| Diagram canvas | double click an edge to add a bend point, double click a bend point to remove it, double click the circle of n-connections to open its panel. See [Diagrams](./diagrams#connections) |
| Navigation tree | drag a folder or an entry to another place. See [Navigation tree](./navigation#reorganize-the-tree) |
| Browser, *Current state > Components* | drag a component onto another one, or onto *Components*. See [Navigation tree](./navigation#arrange-components) |
| Dashboard in edit mode | drag the handle of a widget to move it, the corner at the bottom right to resize it. See [Dashboards](./dashboards#arrange-the-widgets) |
| Chapter tree of a document | drag a chapter onto another one (into it, or above or below it). See [Documenting entities](./entity-documentation#chapters-and-nesting) |
| Dialog *Configure columns* and the dialog of a document collection | drag a row to change the order; the arrow buttons of the row do the same. See [Catalogs](./catalogs#configure-columns) |
