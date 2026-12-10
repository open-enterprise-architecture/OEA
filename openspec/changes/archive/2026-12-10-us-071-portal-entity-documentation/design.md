# Design

## Context

- `us-071-portal-entity-view` (S20 change 4, first part) adds SCR-051 at `/portal/entities/:id` with the tabs "Overview" and "Connections" as an extendable list, `PortalEntities` and the injection key `PORTAL_ENTITY_LINK` for `EntityName`. This change depends on it.
- The documentation is read through `listEntityDocuments`, `getEntityDocument` and `getDocumentChapter` (`EntityDocumentation`, no principal; a deleted entity answers 404) with `entity:read`. `EntityDocumentationPage.vue` reads a document through a `DocumentationAdapter` (`repositoryAdapter`, `solutionAdapter`). `MarkdownView.vue` renders a chapter with `MermaidBlock`, `PlantumlBlock` (`/rendering/capabilities`, `/rendering/plantuml`), `DrawioBlock` (preview frame), `OeaDiagramBlock`, `ChapterReference` (query parameter `chapter`) and `EntityMention` (names from `resolveEntityNames` through `mentionNames.ts`; a click opens SCR-012).
- `OeaDiagramBlock` calls `fetchDiagram` (`GET /diagrams/{id}`) and `fetchDiagramView` (`GET /views/diagrams/{id}`, `getDiagramView`, `entity:read`) and draws `DiagramCanvas` with `editable: false`. Even then the canvas selects shapes, opens `EntityDetailsPanel` (`fetchDiagramEntityDetails`), the n-ary connection panel, "Show children" (`fetchDiagramEntityChildren`), and for BPMN reads the organization model and the metatypes (metamodel API). All of these are work-area operations.
- `DiagramView` already contains the diagram (`Diagram`: name, version, viewpoint), the viewpoint configuration, the shapes with entity name, metatype and the BPMN assignments (entity names), and the edges; shapes of deleted entities and edges of deleted connections are left out; `collection` follows the reader's property visibility. Diagrams belong to the repository only: there is no solution diagram and `getDiagramView` takes no solution parameter.
- `getPortalDiagramView` (`GET /portal/diagrams/{id}`, `DiagramView`, `portal:read`) is in the contract as `x-oea-status: planned` for SCR-052.
- Owner decisions 2026-12-10: SCR-051 shows the documentation; mentions lead to the portal view; embedded OEA diagrams are rendered read-only in the portal in change 4.

## Goals / Non-Goals

**Goals:** the tab "Documentation" of SCR-051 with all block types rendered read-only, embedded OEA diagrams included; mentions as links to the portal view; the portal operations behind it.

**Non-Goals:**

- the diagram viewer page SCR-052 (D4);
- solution documentation, chapter versions, any state other than the current state of the repository;
- interaction with an embedded diagram beyond pan and zoom;
- any write operation.

## Decisions

### D1 – Portal operations

All operations have the tag `Portal`, 401, 403 and 429, are read-only and answer the current state of the repository; none takes a solution or plateau parameter.

| Operation | Path | Parameters | Answer |
|---|---|---|---|
| `listPortalEntityDocuments` (new) | `GET /portal/entities/{id}/documentation` | `EntityDetailsIdParam`, `DocumentLocaleQuery` | `EntityDocumentList`, `offered` always empty; 400, 404 |
| `getPortalEntityDocument` (new) | `GET /portal/entities/{id}/documentation/{collectionId}` | as `getEntityDocument` | `EntityDocument`, `availableTemplates` and `revisedIn` always empty, no `ETag`; 400, 404 |
| `getPortalDocumentChapter` (new) | `GET /portal/entities/{id}/documentation/{collectionId}/chapters/{chapterId}` | as `getDocumentChapter` | `DocumentChapter`, no `ETag`; 400, 404 |
| `resolvePortalEntityNames` (new) | `POST /portal/entity-names` | body `PortalEntityNameQuery` (`ids`, `deltaIds`, each `maxItems: 200`, no `solutionId`) | `EntityNameList` in the repository, as `resolveEntityNames` without `solutionId`; 400 |
| `getPortalDiagramView` (planned → implemented) | `GET /portal/diagrams/{id}` | `UuidIdParam` | `DiagramView`, no `ETag`; 400, 404 |

All five have `{"access": "permission", "permissions": ["portal:read"]}`. Besides:

- **Rendering is not duplicated.** `getRenderingCapabilities` and `renderPlantuml` change to `{"access": "permission", "anyOfPermissions": ["entity:read", "portal:read"]}`. They return no repository data (the capabilities are configuration flags, the PlantUML source comes from the client), and a portal copy would duplicate the outbound path of REQ-178 and its rate limit. Limits, 409, 422 and 502 are unchanged. The S9 rule "work API and portal API stay apart" concerns repository reads and is kept for them.
- **One diagram operation is enough.** `DiagramView` carries the diagram's name and version, so the block needs no `getDiagram`; the non-interactive canvas (D4) needs no entity details, children, connection panel or organization model. No further operation is added.
- **Names under `/portal/entity-names`**, not `/portal/entities/names`, so the path cannot be read as `/portal/entities/{id}`.

### D2 – Backend

- **Documentation:** `PortalEntities` calls `EntityDocumentation.list`, `get` and `chapter` unchanged (a deleted entity is 404 there for everyone); the portal mapping empties `offered`, `availableTemplates` and `revisedIn` (no action is offered, and the names of active solutions are not shown to portal readers) and sets no `ETag`. The mappings are shared with `EntityDocumentationController`.
- **Names:** `EntityMentions.resolve(ids, deltaIds, null)`, same limits (1 to 200 IDs together, an ID 1 to 2147483647), so only active entities and gone-live deltas resolve; no proposed name is returned.
- **Diagram:** `io.oea.app.portal.PortalDiagrams` calls `DiagramViews.view(principal, id)` with the reader's principal, so `collection` follows the reader's visibility, shapes of deleted entities and edges of deleted connections are left out, and an unknown or deleted diagram is 404. The mapping is shared with `DiagramController`. Not audited (as `getDiagramView`).
- `PortalController` implements the operations. No migration.

### D3 – Tab "Documentation"

On `PortalEntityPage.vue`:

- shown only when `listPortalEntityDocuments` lists a document (never for a connection);
- the documents of the entity; one selected shows its chapter tree (`ChapterTree` with `writable: false`) and the selected chapter rendered by `MarkdownView` without `editable`: Mermaid, PlantUML, the Draw.io preview without "Open in Draw.io", chapter references, mentions and OEA diagrams;
- a third `DocumentationAdapter` kind `portal` (fetch document and chapter only) reads through the portal operations;
- `mentionNames.ts` gets the resolver function injected, the portal passing `resolvePortalEntityNames`; `EntityMention` honors `PORTAL_ENTITY_LINK` and links to `/portal/entities/{id}` instead of opening SCR-012;
- tab, document and chapter are kept in the query (`tab=documentation`, `document`, `chapter`; `chapter` is the parameter `ChapterReference` already uses).

### D4 – Embedded OEA diagrams

- `OeaDiagramBlock` gets its loader injected (default the work API as today); the portal adapter passes `getPortalDiagramView`. In the portal the block reads only that operation and takes name and version from `DiagramView.diagram`.
- `DiagramCanvas` gets a prop `interactive` (default `true`). With `false` it draws the shapes, edges, containers, hierarchy lines and BPMN assignments as stored, allows pan, zoom and "Fit", and has no selection, focus ring, context menu, details panel, n-ary connection panel, "Show children", keyboard move or marker for incomplete or conflicting shapes, and reads nothing (no organization model, no metatypes). The work area keeps `interactive` `true`, so SCR-021 and SCR-069 are unchanged.
- In the portal the block has no "Open diagram" link. The diagram viewer page SCR-052 is not part of this change: a standalone page needs its own route, story, inventory entry, navigation to it and manual section, which is not almost free; it stays planned with its own entry in the backlog.
- A diagram that is deleted, unknown or not readable shows "Diagram not available", as today.

### D5 – Router

`portalTarget` sends a reader with `portal:read` and without `entity:read` from `/entities/{id}/documentation/{collectionId}` (SCR-069) to `/portal/entities/{id}?tab=documentation&document={collectionId}`, as it does for dashboards, so a shared documentation link works for portal readers. A reader with `entity:read` stays on SCR-069.

## Security

- Every new operation needs `portal:read`; the two rendering operations accept `entity:read` or `portal:read`; `check_openapi_authorization.py` and its test cover them.
- **Visibility on diagrams:** the view is built with the reader's principal; `collection` is `false` for a value the reader may not read; a shape shows the entity name and metatype only, which are not restricted; no property values are sent. A test proves `collection` for a reader without and with the read role.
- **Current state only:** no parameter selects a solution or a plateau; diagrams have no solution state; `revisedIn` is empty, so no solution name reaches a portal reader; delta mentions resolve only when gone live; a deleted diagram, a deleted entity and their shapes answer 404 or are left out.
- **Rendering:** PlantUML keeps the outbound controls of REQ-178, the source limit of 1 to 100,000 characters and the `!include`/`!import` rejection; the SVG is sanitized by `sanitizePlantumlSvg`; Mermaid, the Draw.io preview sandbox and the Markdown sanitizing are those of SCR-069; no new `v-html`.
- **No work-area call from the portal:** a test renders a chapter with every block type in the portal and fails on any request outside `/portal/**` and `/rendering/**`.
- **CSP:** `test:csp` opens the tab with a chapter holding a Draw.io and an OEA diagram block.
- **Enumeration:** unknown and deleted entities, documents, chapters and diagrams answer the same 404.

## Risks / Trade-offs

- **`DiagramCanvas` is large:** the non-interactive mode touches its event handlers; it is guarded by one prop and tested on the existing canvas tests unchanged plus a non-interactive test.
- **Rendering shared with the work area:** a later change to `renderPlantuml` applies to the portal too, which is intended.
- **An embedded diagram cannot be opened in full size** until SCR-052 exists; pan and zoom in the 400 px frame cover reading.
