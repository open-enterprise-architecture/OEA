# Design

## Context

`MainWindow.vue` renders one `RouterView` in the work area, keyed by the path for routes with `meta.remount`. 38 pages and their components use `useRoute`, `useRouter` and `RouterLink`; the view state is written with `router.replace` (ADR-044). `DiagramPage` and `EntityDocumentationPage` ask in `onBeforeRouteLeave` and listen to `beforeunload` themselves. `useLiveView` and `usePresence` react to `document.visibilityState`; the diagram session does not. The live stream is one per browser. Most lists and administration pages have no live view: they are current only because each visit mounts them.

## Goals / Non-Goals

**Goals:** AC1 to AC8 of US-173 and the measurement of REQ-225, without a change of the server.

**Non-Goals:** editing in the panel (US-174), the portal for readers without `entity:read` (US-175), more than two sides.

## Architecture Constraints

ADR-053 decides the architecture; ADR-044 stays valid per tab; ADR-047 is unchanged (the client closes and opens the session as on leaving and entering the page). The module boundaries of US-170 (D8 there) hold: `shared/workspace/` gives pages what they need by injection, `app/tabs/` holds the tabs, no feature imports `app/`.

## Decisions

### D1 – Tabs and pages

`app/tabs/tabs.ts` holds the state: tabs (`id`, `key`, address, title, side, time of the last use), the active side, the active tab per side, the ratio. Pure functions change it; the component renders it.

`app/tabs/TabPage.vue` renders one page: it resolves the component and props of the matched record and provides the route and router of the tab (D2), whether the page is in view (D7) and its registry (D6). All pages are siblings in one list keyed by the tab ID, each a scroll container and the container of the container queries, placed by CSS on its side. Moving a tab changes only its style.

A page not in view keeps its size and position and gets `content-visibility: hidden`, `visibility: hidden` and `inert`. Scroll position and the measures of the canvas survive this; `display: none` loses them. Nodes of the canvas set `visibility: visible` themselves, therefore both properties. This is verified in the browser (story), not in jsdom.

The frame decides as today (`useFrame`): with the frame every page is in a tab, also the pages of the portal for a session with `entity:read`; without it (login, setup, password, second factor, a session without `entity:read`) the plain `RouterView` shows. Leaving the frame for one of these pages by a link asks for unsaved inputs like closing (D6) and unmounts the pages; on return the tabs are opened from the storage (D4). An address that matches no route opens no tab.

**A session that ends keeps the pages.** `refreshSession` sets `session.me` to `undefined` when the session ends (`applicationLive.ts` on `session-ended`, any page on mount), which turns `framed` off. Today the `RouterView` stays and with it the page: the diagram keeps its offline editing and "Log in again" (US-164, `collaboration-editing`: "the canvas SHALL keep the unconfirmed changes and let the editor keep editing"). Therefore the list of tabs stays mounted while the session is unknown or has ended, with the panels hidden as today; it unmounts only when the address leads to a page without the frame, or when the session of another person or one without `entity:read` is known. Decision of this change.

**Properties panel and portal.** `hasProperties` follows the address today, so a portal page hides the panel. With two sides this would hide and mount the panel on every click between a portal page and another page, change the width of both sides and read the selection again. The panel shows unless every page in view belongs to the portal; `main-window` is modified accordingly. Decision of this change.

`TabPage.vue` keys the page by the key of its tab and its route record: a tab that becomes another page (D2, `replace`) or another section of the continuum mounts it anew; a change within the route keeps it.

**Identity.** The key is the route name with its path, normalized (trailing slash, encoding), without the query. Exceptions in the route `meta`: the metamodel (`/metamodel/:section?/:id?`) and the four pages of the continuum (`/continuum` and its `analysis`, `trm` and `import`), which are sections of one page with their own tab bar, have one key each, whose entry is `/metamodel` and `/continuum`; the lineage includes its query parameter `start`, so that a lineage without a start is a key of its own and choosing a start in it makes the tab that of the start (`LineagePage.vue` writes `start` with `router.replace`). `meta.remount` goes away, because each object has its own page. A change between routes of one key (continuum) replaces the component as today, after the question of D6.

The landmark `main` moves from the pages to the frame, which has exactly one around the work area, also without tabs; the pages get a plain element as root. Two pages in view would otherwise be two main landmarks.

### D2 – Route and router per tab

`app/tabs/tabRouter.ts` is the only place that uses `routerKey`, `routeLocationKey` and `routerViewLocationKey` (public exports of vue-router 5.5.3). `useRoute` and `useRouter` inject them; `RouterLink` and `useLink` take router and route from `routerKey` and `routeLocationKey`; Nuxt UI renders `ULink`, and with it `UButton`, menu items and alert actions with `to`, through `RouterLink` and `useRoute` (`@nuxt/ui/dist/runtime/vue/overrides/vue-router/Link.vue`). Injection follows the component tree, not the document: content that `UModal`, `UPopover`, `UDropdownMenu` or `<Teleport>` puts into the body keeps the router of its page. Toasts, the details modal and the dialogs of `app/` get the application router. `TabPage.vue` provides `routerViewLocationKey` as well, for the experimental `RouterLink`.

The router of a tab is the application router with its own `currentRoute` (the route of the tab), `resolve`, `push`, `replace` and `back`. `resolve` resolves relative locations against the route of the tab: `useLink` and a dozen pages and sections call `router.replace({ query })` without a path, which the application router would resolve against the active tab.

| Call in a page | Same key as its tab | Another key, with the frame | A page without the frame (`/login`, …) |
|---|---|---|---|
| `push`, link, tab active | address of the tab, history entry | opens or activates the tab of that key beside the calling one, history entry | the application router, after the question of D6 for all tabs |
| `replace`, tab active | address of the tab, no history entry | the tab becomes that page; if that page is open already, it is activated and this tab closes | as `push` |
| any call, tab not active (other side or background) | changes only its tab, no history entry | `push` opens the tab without activating it; `replace` as above, without activating | ignored |
| `back` | `back` of the application router when the tab is active, else nothing | | |

`replace` to another page is for pages that have ended: after deleting a diagram (`DiagramPage.vue:250`) or dashboard (`DashboardPage.vue:296`), for a delta that has become an entity (`ProposedEntityHistoryPage.vue:63`, already `replace`), after discarding a solution document opened by its ID and for a document assigned to another subject (`EntityDocumentationPage.vue:484`, `:501`, `:503`). These calls change from `push` to `replace`. `PortalEntityPage.vue:280` checks `window.history.state.back` before `router.back()`; it is reached only from the active tab, so the check stays valid.

**Coupling with the application router.** A navigation that a tab router starts carries its tab: the tab router resolves the location, records the tab for this resolved address and calls the application router with the full address; `afterEach` gives the result, after redirects, to that tab as it is. A cancelled or superseded navigation leaves the tab unchanged. Every other navigation – menus, explorer, properties panel, details modal, toasts, a typed address – follows these rules:

- A `beforeEach` after the guards of `guards.ts` redirects an address that names nothing beyond its key – no query except `from` and the parameters of the key, and for the metamodel and the continuum the entry path – to the address of the open tab of that key: the tab is activated as it is. `from` alone is taken into the tab and changes nothing else. If that tab is the active one, the redirect is the current address and vue-router records no entry.
- Any other address applies to the open tab of its key, or opens one on the active side beside the active tab.
- "Back" and "Forward" are never redirected and always apply the address of the entry: vue-router turns a redirected `popstate` into a `push`, which would add an entry (`setupListeners` in `vue-router.js`). They are recognized by a listener of `router.options.history.listen` with `information.type === 'pop'`, registered before the first navigation, so that it runs before the guards.
- `afterEach` gives the resulting address to the tabs; when it equals the address of the tab, nothing changes. No rule writes an address from `afterEach`, so no navigation starts another.

Guards run on the application router and, for a change in the background, are asked through `router.resolve` and the same functions of `guards.ts`.

`onBeforeRouteLeave` and `onBeforeRouteUpdate` inject the matched record that only `RouterView` provides; in a tab they register nothing (vue-router warns "No active route record was found"). D6 replaces both uses (`DiagramPage.vue:199`, `EntityDocumentationPage.vue:263`), and the test over the sources (D7) forbids them in `features/`.

Activating a tab by hand is a `push` of its address, so "Back" returns. Closing the active tab is a `replace` with the address of the next one, so "Back" does not reopen it at once; an older entry of a closed tab opens it again.

"Back to …" links of the histories (`from`) become `shared/workspace/BackLink.vue`: it activates the tab of that page as it is, or opens the address named. Origin nesting of `selection.ts` stays.

`router.currentRoute` in pages and in `historyTarget` calls inside pages reads the route of the tab; in the explorer and the panel the active one.

### D3 – Tab bar

One bar per side above its pages: `role="tablist"` with the name "Open pages" (with two sides "Open pages, left" and "…, right"), tabs with `aria-selected`, `aria-controls` and roving `tabindex`; the page is the `tabpanel`. Left, right, Home and End move the focus, Enter or Space activates (manual activation, because activating may read), Delete closes, Shift+F10 or the context menu key opens the menu. The focus stays in the bar after activating, and goes to the tab that becomes active after closing.

A tab shows the icon of its kind, its title cut at 12 rem with the full title as tooltip, a dot with the accessible text "unsaved inputs", and a close button for the mouse (`aria-hidden`, not focusable: a `tablist` holds only tabs; keyboard users have Delete and the menu). The middle mouse button closes. The bar scrolls horizontally and brings the active tab into view.

At the end of the bar a button "Open pages (N)" opens a menu: every tab of the side by name with a search field from 10 entries on, "Move to the side", "Close", "Close others". The context menu of a tab offers the last three for this tab. No shortcut of the browser is taken.

**Titles.** `usePageTitle(() => name)` from `shared/workspace` names the tab; until the page knows it, the stored title or the name of the route (`meta.title`, a key of the translations) shows. Titles: the name of the object; "History: SAP ERP"; "<collection>: SAP ERP"; "Comparison: <solution>"; the menu name for lists and administration.

With one single tab the bar shows as well, so that the work area does not jump. The start page is a page like others; when the last tab closes, it opens. Closing the start page as the only tab does nothing, its close button does not show.

### D4 – Kept for a reload

`sessionStorage` under `oea.tabs.v1`: person or account ID, tabs (address, title, side), active side, active tab per side, ratio. Written on each change, at most every 250 ms and on `pagehide`. Read when the session is known and again when the frame returns after a page without it; the address of the browser wins: its tab is activated or opened. Entries that are damaged, belong to another person, match no route or lead to a page without the frame are dropped. Without storage the tabs work until the reload.

Only pages in view are mounted, the others when first shown. The entry is deleted by logout and by the login of another person. A session that ends otherwise (idle timeout, revoked, "Log in again" of a diagram) keeps it, so that the same person finds the tabs after the login; the `returnTo` of the login is the address of the browser and wins. A login without `returnTo` leads to `/me` as today, which opens the profile beside the restored tabs. A page of a tab renders only for the person it was opened for; the person is the `principalKey` of `applicationLive.ts`.

Written at most every 250 ms: two changes 249 ms apart are written once, two changes 250 ms apart twice.

A duplicated browser tab copies the storage and then goes its own way.

### D5 – Two sides

The left side is the first; a second one exists while a tab is on it. Its width is a ratio (default 0.5), kept with the tabs. The edge is the control of US-170: `PanelResizer.vue` is generalized to take value, limits and a setter; arrow keys move by 16 px, Home and End to the limits, a double click to the middle. Each side is at least 360 px wide, the edge takes no width; from a work area of 720 px on two sides show.

Below that the tabs of both sides show in one bar – first those of the left, then of the right – with the active tab in view. The assignment stays and applies again when there is room. In this state "Move to the side" is disabled with the reason as its description.

The width comes from `shownWidths` (US-170), which knows the work area without measuring it; in the narrow window (below 1,024 px) it is the window.

Dragging uses the drag and drop of HTML as in the explorer with a data type of its own, so that a drop on explorer or canvas does nothing. A drop on a bar puts the tab at that place; a drop on the outer third of the work area, left or right, puts it on that side, shown by a highlighted area. With one tab in all, a move would leave an empty side: the drop areas do not show and the menu entry is disabled. The pages do not receive the pointer while a tab is dragged (a cover over the work area), otherwise canvas and embedded frames would take it.

A pointer press or focus in a side makes it active; the address becomes the one of its tab with `replace`. It is no history entry: "Back" is for pages, not for clicks between two visible sides.

### D6 – Unsaved inputs

`shared/workspace/unsaved.ts`: `useUnsavedInputs({ dirty, names, save? })` registers with the tab and leaves with the component. It replaces both `onBeforeRouteLeave` and `beforeunload` in the pages; one listener for `beforeunload` in `app/` asks when any registered input is dirty. The question is one dialog in `app/tabs/` with the name of the tab, the names given and "Save" (only with `save`), "Discard" and "Stay". `save` answers whether it succeeded; the page shows the reason.

Registered: chapters of a document (with `save`), pending inputs of a diagram (names; no `save`, because mandatory values are missing), and every form of a page that is not in a dialog. The inventory is task 2.3; from the code it covers at least: the sections of the system settings (rendering, spell checking, collaboration versions, four-eyes approval), the sections of the metamodel that edit in place (organization, lineage, continuum model, translations), the visibility pages (property visibility with its sections for history visibility and person link mapping, override roles), the TRM category form of `TrmPage` (create and edit), the merge of documentation conflicts and the comment composer of a diagram. The forms to create a catalog, dashboard or diagram and every other form in a `UModal` are not registered: the modal covers the window and its focus trap keeps bar, menu and logout out of reach. The edit mode of a dashboard saves each arrangement at once; it is `busy` for D8, not an input. The profile has only a language select and spell-checking switches and selects, each saving at once, and no free-text field (the password has its own page outside the frame); the person metatype select of the property visibility saves at once and its edit form is a modal. Neither is registered. Search and filter fields are view state, no inputs. The question of `EntityDocumentationPage` before another chapter of the same document stays (`documentation-rendering`).

"Close others" closes the clean ones and then asks for each other one. Logout asks once with the names of the tabs ("Discard" or "Stay"), before the question about changes kept offline (US-164); "Discard" discards only when the logout goes ahead, so "Cancel" in the second question keeps the inputs. Both logouts ask, the one of the menu bar (`AppHeader.vue:56`) and the one of the profile (`ProfilePage.vue:125`): `shared/workspace` offers `confirmInputsLost()`, which `app/tabs` implements, so that `features/identity` does not import `app/`. The reload after a changed draw.io editor URL (`SystemSettingsPage.vue:145`) asks the same way before it reloads. A session that has ended cannot be asked about: the pages stay as they are (D1) until the person leaves for the login, which asks like logout.

**Dialogs.** A modal dialog lies over the whole window, so another tab cannot be chosen by mouse or keyboard. "Back" or "Forward" while a modal dialog is open keeps the page: a guard refuses the `pop` navigation, vue-router restores the entry, and the dialog stays. The guard refuses only `pop` navigations; a dialog that opens a page itself (the details modal, `EntityDetailsModal.vue:166` to `:312`) navigates and then closes. Pages that navigate from a dialog of their own close it when they navigate; all such places are checked, because the page now stays mounted.

### D7 – In view and in the background

`shared/workspace/inView.ts`: `usePageInView()` returns a ref that is true for the page shown on a side; outside a tab (stories, panel, modal, portal) it is true. The panels that `DiagramCanvas` teleports into the properties host (`DiagramCanvas.vue:3450`) are children of the hidden page in the component tree but shown in the panel; the canvas provides "in view" to them while they show there (`panelsShown`). `inert`, `visibility` and `content-visibility` apply to the document, so the teleported panels stay usable while their page is hidden.

- `useLiveView` reads only in view; becoming visible triggers the read that waits.
- `usePresence` treats a page out of view like a hidden browser tab: it leaves after 60 s and joins again.
- The session of the diagram gets `pause()` and `resume()`. After 60 s out of view it pauses when the selection does not belong to its canvas (`ownsSelection`) and nothing is on its way, held offline or pending; these conditions are checked again when they change. `pause` closes the socket like `close()` but keeps the session for `resume`: `lost()` is not entered, so `couldEdit` and `offlineEditing` stay false and nothing counts as lost or as offline; the status is a new `paused`, which the canvas treats like `connecting` without a notice. `resume` connects at once, also when the socket of the pause has not closed yet; the page is read-only until the `welcome`. The `welcome` compares the operation number of the last read (`viewRead`) with the server and leads to `resync`, that is to a new read of the view (`DiagramPage` `load`), when they differ, as after a reconnect; the threads are read again by the existing watcher on the status `live`. The undo stack stays as after a reconnect. Edit access withdrawn meanwhile shows as `withdrawn` or with `canEdit` false; a diagram that has 50 participants meanwhile answers `diagram-full` and shows as full, as today. A hidden browser tab keeps the session as today.
- Listeners on `document` and `window` for keys and pointer in pages act only in view. With two sides both are in view: the keys of a canvas belong to the canvas of the active side; undo with the focus outside the canvas acts only there. A test over the sources lists the allowed listeners.
- Overlays that a page puts into the body close when it leaves the view: the menu of the canvas (`DiagramCanvas.vue:3494`), the suggestion lists of the chapter editor (`ChapterEditor.vue:349`), and menus, popovers and tooltips of Nuxt UI. Modal dialogs keep their page in view (D6).
- When the page that holds the focus leaves the view by "Back" or a link, the focus goes to the root of the page shown (`tabindex="-1"`); after closing a tab, to the tab that becomes active (D3).
- Timers for polling in pages stop out of view.
- Fixed `id` attributes in pages become `useId()`, because two pages of a kind can be in the document (28 in `features/`). A test over the sources guards this. `getElementById` and `querySelector` on the document in a page search in its own root.

Vue Flow skips a resize while its viewport is hidden (`checkVisibility()` in `useResizeHandler`), and its nodes set `visibility` themselves while they are measured; the observer of the node sizes may report while a page is hidden. The story test of task 1.3 checks in Chromium and Firefox that a canvas hidden, resized by the other side and shown again keeps its viewport and node sizes.

### D8 – Current when shown

`shared/workspace/refresh.ts`: `useRefreshWhenShown(read, { busy })` for pages without a live view: when the page comes into view again, it reads in the background, keeps what it shows, and replaces it when the answer is there; not while an input is unsaved, a dialog is open, an editor or form is open or a save runs (then afterwards), and not more than once in 2 s (a second showing after 2,000 ms reads at once; an earlier one reads when the 2 s are over, so that a list shows what was created right before). A failure keeps the shown data. A 404 on this read shows the object as not available.

The read follows the showing, an input of the person: it is not marked as a background read, so switching tabs counts as activity for the idle timeout (`identity/sessions`, "SHALL mark every request it starts without user input"). The reads of `useLiveView` stay background reads.

What a plain read again would destroy, and how it is kept:

- loaded further pages of a list with cursors ("Load more": deleted entities, changes of the metamodel, the timeline) – read again with `readAgain` (`shared/live/readAgain.ts`) up to the loaded number;
- page, sort, scroll position and open rows of lists – kept, the rows are replaced in place;
- the selected element (a TRM category, a metatype, a chapter) – kept by its ID, shown as not available when it is gone;
- the viewport of the lineage graph – kept, new nodes are laid out as after a change of the depth;
- forms and editors – not read while open (`busy`), and their saved state is the base of `dirty`.

Every page without `useLiveView` uses it, or the list of exceptions names the reason: the diagram (its session reads on `resume`), pages that are only a form (profile), the results of an import (`ContinuumImportPage`), and the pages without the frame. Sections of one page (metamodel, continuum, system settings) use it per section.

`EntityHistoryPage` additionally follows the stream: it uses `useLiveView` for its entity, so that a new version shows in the open history without a reload (UC-25, step 9). A loaded further page of the timeline and the selected version stay.

### D9 – Measurement

`frontend/scripts/measure-main-window.mjs` (Playwright, installed) logs in to a running instance, opens 10 tabs, and measures from the input to the frame in which the result is painted, 100 times each: select an entity, switch to the catalog tab, frames while an edge moves beside a diagram of 150 shapes (the edge of the explorer and the border between two sides). It prints p50, p95 and the target and fails above the target. `scripts/` gets the generated data for it through the existing APIs or the seed of the performance tests of the backend: 10,000 entities, an entity with 50 properties, a catalog page of 50 rows, a diagram of 150 shapes. 50 concurrent sessions read entity details meanwhile. The measured values and the machine are recorded in the pull request and in REQ-225.

CI runs no measurement against wall-clock targets, because shared runners make it unreliable; a test checks instead that switching sends no request before the page shows and mounts nothing again.

## Data Model

No change. The tabs are stored in the browser only.

## Risks / Trade-offs

- [Tabs without a limit use memory without a limit] → accepted by the owner (ADR-053); the list and "Close others" make tidying up easy; the measurement notes the memory of 10 and 40 tabs.
- [Pages mounted for hours show old data] → D8; a write on an old version is refused by `If-Match` (ADR-052) as today.
- [Two pages of a kind share state in modules (`metamodel`, `navigation`, capabilities)] → checked per store in task 2.4; the stores are caches of the server state and may be shared, state of one page may not.
- [The walkthrough of the manual and tests find elements of hidden pages] → selectors are limited to the page in view.
- [Size: one change over all pages] → the sections of the tasks are in the order in which the client works after each of them; section 3 (two sides) is the seam if the change has to be split.
- [The coupling relies on behavior of vue-router that is not documented: the order of history listeners, and that a redirected `popstate` becomes a `push`] → both are tested in task 1.2 against the installed version, so that an update shows a change.
- [A paused diagram frees its place among the 50 participants] → returning to a full diagram shows it as full and retries, as for every other participant (`collaboration-session`).
- [`content-visibility: hidden` and `ResizeObserver` behave differently per browser] → the story test of task 1.3 runs in Chromium and Firefox.

## Implementation notes

Deviations and additions found while implementing; the decisions above stand.

- A page learns whether it holds the active side through a second injection `PAGE_ACTIVE` next to `PAGE_IN_VIEW` (with two sides both are in view, but undo belongs to the active one). The tab context also has an optional `isOpen(address)`, which the back link uses to link to the bare path of an open tab.
- Logout reaches the controller through `announceLoggedOut()` called by `endSession`, so that `app/` and `shared/state` stay free of each other; `confirmInputsLost()` asks before the logout button of the menu bar and of the profile.
- A paused diagram session is resumed by a one-second poll of the conditions (selection ownership, input, held changes), not by events of the canvas.
- The border between the sides controls the grid of the work area through an id from `useId`; the one `main` landmark stays in `MainWindow`, pages use a `div`. A story that mounts a page without the main window wraps it in a `main`.
- The drop areas of a drag lie in the second row of the work-area grid (`row-start-2`), below the tab bars, so that the bars stay targets; they appear one tick after `dragstart` (a DOM change inside `dragstart` can end the drag in Chromium). A real-browser drag test (`npm run test:browser`, project `browser`, Chromium and Firefox) checks reorder, the other bar, the outer thirds, Escape and the explorer as target.
- The browser keeps the scroll position of a page under `content-visibility:hidden` itself, also after the page moved to the other side; `TabPage` has no restore code. (Firefox brings a focused input into view one frame after `fill`, which moved a page in an early browser test; that was the test, not the product.)
- Titles follow D3 for every route with a parameter: the page names its tab through `usePageTitle` ("History: <name>", "<collection>: <entity>", "Comparison: <solution>", the object's name otherwise). The table in `sources.spec.ts` lists each such route with the test that proves it; `metamodel` keeps the menu name (reason there); `solution-document` names its tab "<collection>: <entity>" with the name of the subject the document had, also when it is no longer in the baseline.
- A link of a page to a page that is open and names nothing beyond its key ("Back to the catalog") activates that tab as it is: `navigateFrom` resolves the address of the open tab, like the guard does for the application router, so that the filter of the catalog stays.
- A menu, popover or tooltip of Nuxt UI sits in the body and does not follow its page: when a page leaves the view `TabWorkArea` dismisses it as Escape does, unless a modal dialog is open.
- Two canvases side by side need distinct landmarks: the canvas is named "Diagram canvas: <name>" (`diagrams.canvas.labelNamed`).
- The page of a solution uses the width of its work area (`@5xl:max-w-7xl`), so that its table "Changes" is not cut off; story `WideWorkArea`.
- `useRefreshWhenShown` also stays idle while the tab holds an unsaved input (`TabContext.hasUnsavedInputs`), whatever the page passes as `busy`. All pages without a live view now use it or have a reason in `sources.spec.ts`.
- `ProfilePage` and `PropertyVisibilityPage` register no unsaved input: every choice of the profile saves at once and the edit form of the visibility is a modal dialog (modals are not registered, D6). The sections on that page for history visibility and person link mapping are registered.
