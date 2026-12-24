# ADR-053: Tabs of the Work Area – Pages Kept Alive, One Address, Quiet Background

**Status**: proposed
**Date**: 2026-12-24
**Deciders**: [Lukas Mathis – Repository Owner](../MAINTAINERS.md)
**Consulted**: Solution Architect
**Informed**: all contributors
**Refines**: [ADR-044](./ADR-044-view-state-in-url.md) (view state in the URL), for several pages open at once

## Context and Problem

The client shows exactly one page per address. US-173 keeps several pages open in tabs of the work area, also two side by side, inside one browser tab (owner decision 2026-12-23). A tab returned to shows the filter, scroll position, section and inputs it was left with.

Owner decisions of 2026-12-24:

- Every page gets its own tab, lists and administration pages included; nothing is replaced.
- There is no limit of open tabs, and no tab closes by itself.
- The target times of [REQ-225](../requirements/req/REQ-225-main-window-response-time.md) are binding.

About 40 pages and components read and write their address with `useRoute` and `useRouter`, and assume that they are the page shown: they listen to keys on the document, open WebSockets while mounted and read again only when mounted. The address, "Back", links and guards must go on working. The server closes a diagram for the 51st participant and an instance for the 501st, so tabs without a limit must not hold connections without a limit.

## Decision Drivers

- Inputs, scroll position and the state of a canvas survive a change of tab and of side
- Links, "Back", reload and the redirects of the guards behave as today
- The cost of a tab in the background for server and network is close to nothing, because their number is not limited
- Pages change little and stay testable without the frame
- Module boundaries: pages know nothing of `app/`

## Considered Options

### Option 1: Every tab keeps its page mounted; a router and a route per tab

The browser address names the active tab. Each page gets, by injection under the keys of vue-router, a route that is its own address and a router that acts for its tab. Pages out of view stay laid out but are neither painted nor reachable.

- **Pro**: everything a page holds survives, scroll position and canvas included; pages keep `useRoute`, `useRouter` and `RouterLink`
- **Pro**: a move to the other side changes only the position, nothing is mounted again
- **Con**: memory grows with the open tabs; pages need to know whether they are in view
- **Con**: relies on the injection keys `routerKey`, `routeLocationKey` and `routerViewLocationKey`, public exports of vue-router 5 that `useRoute`, `useRouter`, `RouterLink` and the links of Nuxt UI read

### Option 2: `<KeepAlive>` around the `RouterView`

- **Pro**: built in; pages get `onActivated` and `onDeactivated`
- **Con**: takes the page out of the document: scroll positions are lost, and a canvas measures itself anew
- **Con**: shows one page at a time; two sides need a second router view with an address of its own
- **Con**: all pages in the cache see the one global route change under them

### Option 3: Store the state of each page and mount it again

- **Pro**: only visible pages cost memory and connections
- **Con**: every page has to list its state; inputs, undo stack and open sections of 38 pages would need it, and each new page again
- **Con**: every change of tab loads the page, against REQ-225

### Option 4: One frame (`iframe`) per tab

- **Pro**: complete isolation
- **Con**: each tab starts the whole client; selection, explorer and properties panel would need messages between frames; the target times are out of reach

### Option 5: A docking library (for example dockview, Golden Layout)

- **Pro**: dragging and splitting are ready
- **Con**: solves only the arrangement, not address, state and connections; adds a dependency with styles and keyboard behavior of its own beside Nuxt UI ([ADR-040](./ADR-040-ui-component-library-after-primevue-license-change.md))

## Decision

We choose **Option 1: every tab keeps its page mounted, with a router and a route per tab**.

1. **One address.** The address of the browser is the address of the active tab, view state included (ADR-044). Opening and switching create a history entry, a change of the view state none. "Back" goes to the address before; it activates the tab of that address and opens it again when it was closed.
2. **Identity.** A tab stands for one page: route and object, without the query. Opening a page that is open activates its tab. Sections of one page, such as those of the metamodel, share a tab.
3. **Route and router per tab.** A page sees its own address, also in the background, and relative locations resolve against it. A change of its view state in the background changes only its tab. An address of another page opens in the tab of that page. "Back" and "Forward" apply the address of the entry; an address from menu or explorer that names no view state activates the open tab as it is.
4. **Quiet background.** A page that is not in view reads nothing, listens to no keys and leaves presence and the diagram session after 60 s, unless the properties panel shows its canvas or it still has changes to send. When it comes into view it shows what it had, connects and reads again in the background. The person is present in what is in view.
5. **No limit.** The number of tabs is not limited and none closes by itself (owner decision 2026-12-24). After a reload only the pages in view are loaded, each other one when it is first shown.
6. **Two sides at most.** All pages are rendered in one list and placed by CSS, so a move keeps them mounted.
7. **Kept for the browser tab.** Addresses, titles, order, sides and the active tab are kept in `sessionStorage` under the person: they survive a reload, belong to one browser tab, and are deleted by logout and by the login of another person. Inputs are not stored; the browser asks before a reload that would lose them.
8. **Unsaved inputs.** A page registers what is not saved. Closing the tab, logging out and closing the browser tab ask; changing tabs does not.

**Rationale**: only a page that stays mounted keeps inputs and canvas without work in every page, and a router per tab leaves the pages as they are. The quiet background is what makes tabs without a limit affordable: they cost memory in the browser and nothing on the server.

## Consequences

### Positive Consequences

- Changing tabs is a change of visibility: no request before the page shows
- Pages stay ordinary route components, also in stories and tests without the frame
- The server load follows what persons look at, not how many tabs they collect

### Negative Consequences / Trade-offs

- **Memory grows with the tabs.** Knowingly accepted: no limit was wanted. A diagram costs most. The person sees all open tabs in a list and closes others at once.
- **A person in a tab in the background is no longer shown as present** after 60 s, as in a hidden browser tab today.
- Data in a tab in the background are as old as its last view, for the moment between showing it and the answer of the server.
- The number of open tabs multiplies whatever a page does outside its own elements: document listeners, fixed element IDs and dialogs need care in every page; a test over the sources guards the first two.
- `sessionStorage` holds names of objects in readable form until logout or the end of the browser tab.
- An update of vue-router may change the injection keys or the order of its history listeners; both are used in one file and covered by tests.
- `onBeforeRouteLeave` and `onBeforeRouteUpdate` need the record that `RouterView` provides and no longer reach pages; pages register their unsaved inputs instead.
- The pages stay mounted when the session ends, so that a diagram keeps its offline editing (US-164); they unmount only for a page without the frame or another person.

### Follow-up Decisions

- The tabs of the web portal follow with US-175 on the same base

## References

**Concept Chapters**:

- [§12.4 Progressive disclosure](../concept/30-dynamics/12-domain-views.md)

**Related ADRs**: [ADR-011](./ADR-011-frontend-framework.md) (frontend stack), [ADR-020](./ADR-020-explorer-navigation-model.md) (explorer), [ADR-044](./ADR-044-view-state-in-url.md) (view state in the URL), [ADR-047](./ADR-047-real-time-collaboration.md) (diagram session)

**Use Cases / Requirements**:

- [UC-25: Inspect, compare and correct the architecture in one main window](../requirements/use-cases/UC-25-work-in-main-window.md)
- [REQ-213](../requirements/req/REQ-213-work-area-tabs.md), [REQ-214](../requirements/req/REQ-214-work-area-side-by-side.md), [REQ-216](../requirements/req/REQ-216-unsaved-inputs-protected.md), [REQ-225](../requirements/req/REQ-225-main-window-response-time.md)

**Change**: `openspec/changes/archive/2026-12-24-us-173-work-area-tabs`
