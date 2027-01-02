# Tasks: US-187 View diagrams in the web portal

## 1. Contract

- [x] 1.1 `api/openapi.yaml`: `listPortalDiagrams`, `PortalTreeItem` with `diagram`, descriptions (D1, D2). Redocly lint, conventions, authorization check and its test

## 2. Backend

- [x] 2.1 List (D1). Tests: order regardless of case, without deleted diagrams and without a person; page size 1 and 200 accepted, 0 and 201 rejected, page 0 accepted and -1 rejected; 403; empty without the release, also in the test that finds every operation
- [x] 2.2 Tree (D2). Tests: a diagram is shown, a deleted one and a solution are not

## 3. Frontend

- [x] 3.1 Canvas of a reader, panel of the n-connections with the operation of the portal, notes (D3, D5). Tests: click, double click, focus, Enter, edge, empty canvas; no menu and no editing key; panel without "Add" and "×"; notes with and without `showNotes`
- [x] 3.2 Page SCR-052 (D4). Tests: only operations of the portal, not found, failure, without access, hints for shown and other entities, release taken back, title of the tab
- [x] 3.3 Home page, explorer, tree, properties panel, addresses (D6). Tests: 50 diagrams without and 51 with "Load more", none, failure of the first and of a further page
- [x] 3.4 Link of the block in the documentation
- [x] 3.5 Story SCR-052; stories SCR-050 and SCR-051

## 4. Documentation

- [x] 4.1 US-187 (`done`), US-066, US-067, US-076, US-083, UC-10, REQ-063, REQ-077, REQ-081, REQ-220, REQ-242, `docs/screens/SCREENS.md`, `docs/sprint-plan.md`, traceability
- [x] 4.2 Manual en/de: portal, diagrams, web portal

## 5. Verification

- [x] 5.1 All gates of AGENTS.md "Before Pushing", backend `verify`, unit and story tests, `openspec validate us-187-portal-diagrams --strict`
