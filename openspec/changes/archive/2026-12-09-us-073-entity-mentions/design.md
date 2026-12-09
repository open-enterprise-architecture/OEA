# Design

## Context

- Change 1 (`us-131-chapter-cross-references`) added the chapter reference `{{name#chapter:<id>}}`: one pattern in `shared/state/chapterReference.ts`, the TipTap atom node `chapterReference` with a `{{` suggestion (`@tiptap/suggestion` 3.35.0) in `features/documentation/state/chapterReference.ts`, a markdown-it inline rule in `renderDocument()` emitting a sanitized placeholder `span`, the teleported `ChapterReference.vue` in `MarkdownView`, and the rare rewrite of `#chapter:<id>}}` in the content the go-live writes (`SolutionDocumentMerge`). This change follows the same patterns.
- `searchEntities` (`GET /views/entities`, `q` up to 255 characters, `metatypeId`, `page`, `pageSize` 1 to 200, `entity:read`, not audited) answers active **element** entities ordered by name, then ID, as `DiagramEntityPage` (`id`, `name`, `metatype`).
- The details modal (SCR-012) opens through `useEntityDetails().open(subject, context)`; the subject is an `entityId` or, in a solution, a `deltaId`; `getSolutionEntityDetails` reads an entity of the solution's content or a proposed entity (delta `new` of the solution or of a solution of a predecessor plateau).
- A delta `new` has a UUID and `entityId` `null` until the go-live; `SolutionGoLive` creates the entities and passes `createdEntities` (delta → entity ID) to `SolutionDocumentMerge.bind` and `apply`; `PlateauGoLive` applies the solutions of a plateau in order (`mergePlateau`, `applyInMemory`).
- Solution documents are copied byte-identically from the repository or a predecessor-plateau solution; the go-live compares base, origin and current texts byte-exactly and SCR-070 merges raw Markdown.
- Metatype settings: `showParallelChanges` is a per-metatype setting with its own operation, kept by a re-import and not inherited (US-044). It is the model for D5.

## Goals / Non-Goals

**Goals:** US-073 AC1–AC6 and REQ-070 AC1–AC8; mentions in solution documents, including proposed entities, with the owner decisions of 2026-12-07.

**Non-Goals:** the Draw.io label search (change 2b `us-077-drawio-entity-search`); the portal rendering (REQ-070 AC9, change 4, which reuses this rendering); mentions of connections (the searches return element entities); mentions in the dashboard text widget (`renderMarkdown()` leaves them as text) and in SCR-070 (raw text); relevance ranking of the search.

## Decisions

### D1 Format and trigger

Two forms in the Markdown:

- `[[<name>#entity:<id>]]`: `<id>` the entity ID, 1 to 2147483647, decimal without leading zero.
- `[[<name>#delta:<uuid>]]`: the delta `new` of a proposed entity, a UUID matched case-insensitively.

`<name>` is the name at insertion with `[`, `]`, `|` and line breaks replaced by a space (fallback for readers of the raw text, never displayed when the target resolves), 1 to 255 characters (the entity name limit); `#` is allowed, the last `#entity:` or `#delta:` delimits. Pattern: `\[\[([^\[\]|\n\r]{1,255})#(?:entity:([1-9][0-9]{0,9})|delta:(<uuid>))\]\]`, plus a numeric check ≤ 2147483647; anything else stays text. The longest mention has 302 characters; the content limit stays 100 000.

Trigger `[[` (owner decision 2026-12-07, REQ-070; US-073 and the earlier sprint row named `/@`). Separator `#` instead of REQ-070's `|`: a `|` splits a GFM table cell. Conflicts checked: `[[x]]` has no meaning in GFM; the markdown-it rule runs before `link`, and inside a link label a mention stays text (no nested link), as in change 1; Mermaid `A[[Subroutine]]` and PlantUML `[[url]]` are code, where neither parser runs inline rules (typing them: D6).

Two parsers, one pattern exported from `shared/state/entityMention.ts`:

- **Editor:** an inline atom node `entityMention` (attributes `entityId`, `deltaId`, `name`) with `markdownTokenizer` (level `inline`, start `[[`), `parseMarkdown` and `renderMarkdown`, which writes the stored form unchanged, so opening and saving a chapter does not change its text.
- **Read view:** an inline rule of markdown-it in `renderDocument()` (not in `renderMarkdown()`) emitting `<span data-oea-entity="<id>"></span>` or `<span data-oea-delta="<uuid>"></span>`; the sanitizer keeps these attributes only on `span` and only for a value matching `^[1-9][0-9]{0,9}$` or a UUID. The name never enters the HTML.

### D2 Search

A second `Suggestion` (char `[[`, `allowSpaces: true`, `allowedPrefixes: null`, own plugin key) in `features/documentation/state/entityMention.ts`, with the query sent as `q` and `pageSize=10`, debounced 150 ms; an empty query lists the first 10 by name; a query over 255 characters sends no request and closes the list; an answer to an older query is discarded. Items show name, metatype and `#<id>` (or "proposed" for a delta); the first is preselected; Arrow keys move, Enter, Tab or click inserts, Escape closes and leaves the typed text; no match closes the list; a failed search shows "Search failed" in the list and keeps the text. Order: by name ignoring case, then ID (REQ-070's relevance order is dropped).

- **Repository document:** `searchEntities`.
- **Solution document** (also in plateau mode): the new `searchSolutionMentionTargets` (`GET /solutions/{id}/mention-targets`, `q` up to 255, `page`, `pageSize` 1 to 200, `entity:read`, not audited; 404 for an unknown solution). It answers one page of `SolutionMentionTarget` (`entityId` or `deltaId`, the other `null`; `name`; `metatype`):
  - the element entities of the solution's content (the baseline with the solution's own deltas applied, as `getSolutionEntityDetails`), with the planned name of a delta `modified`; retiring entities included, entities not in the content left out;
  - the proposed entities (delta `new` of the solution, and in plateau mode of a solution of a predecessor plateau that are in its content) whose metatype has `mentionableBeforeGoLive` (D5); a delta that has already gone live appears as its entity.
  The page is in "Show repository state" mode the repository search.

In text the selection replaces `[[query` with the node of D1 (an entity: `#entity:`; a proposed entity: `#delta:`); in a code block or inline code with the plain name.

`ChapterEditor` gets the search function and the name map as props from `EntityDocumentationPage` (as `chapters` in change 1), so tests inject them.

### D3 Rendering

`MarkdownView` collects the placeholders and teleports an `EntityMention.vue` into each:

- **resolved:** a badge (`button`, `text-primary`) with the name from the map as Vue text; click or Enter opens SCR-012 with the badge as opener: in a repository document `open({ entityId })`; in a solution document in the solution's context with `entityId` or `deltaId` (owner decision 2026-12-07: names and details in the state of the solution).
- **unresolved** (deleted, unknown, removed delta, or not in the content): red "[deleted]" / "[gelöscht]" (`text-error`), no button.
- **pending or failed resolution:** the stored name in muted style, without action; the chapter stays readable.

The editor node shows the resolved name, or the red "[deleted]", as a non-navigating chip (as in change 1). Where mentions render: SCR-069 read view and preview, "Versions" panel, SCR-069 in a solution, and "Show repository state" (repository names). Not in SCR-070 and the dashboard text widget.

### D4 Name resolution: `resolveEntityNames`

**Check result.** No existing operation returns names for a set of entity IDs: `getEntityDetails`, `getDiagramEntityDetails` and `getSolutionEntityDetails` take one subject and read property values (partly audited); `getDiagramView` returns only shapes of its diagram; `searchEntities`, `searchDiagramEntities`, `listBrowserItems`, `getSolutionLandscape` and the catalog view filter by name or metatype; `findDiagramConnections` returns connections; `listDeletedEntities` pages deleted entities; `getExplorerView` returns tree entries.

**Decision (one operation with an optional solution, not a second one):** `POST /views/entities/names`, operationId `resolveEntityNames`, tag `Entity Details`, `entity:read`. Body `EntityNameQuery`: `ids` (integers 1 to 2147483647), `deltaIds` (UUIDs), optional `solutionId`; `ids` and `deltaIds` together 1 to 200 items; duplicates answered once. Answer `EntityNameList`: `entities` `[{ id, name }]` ordered by ID and `deltas` `[{ deltaId, name, entityId }]` ordered by delta ID; unresolvable IDs are left out (no `deleted` flag, both render "[deleted]", and no name of a deleted entity reaches a reader without `entity:restore`).

- Without `solutionId`: `ids` → active entities (elements and connections) with their repository names; `deltaIds` → only deltas that have gone live and whose entity is active, with the entity's name and ID (a mention left over from a copy that the go-live did not write).
- With `solutionId`: `ids` → entities of the solution's content with the name in its state; `deltaIds` → deltas `new` of the solution or of a predecessor-plateau solution in its content, with the proposed name, and deltas that went live as their entity in the solution's state. 404 for an unknown solution.

400 for 0 or 201 items, an ID outside 1 to 2147483647, a malformed UUID or a `solutionId` that is no UUID; 401; 403 without `entity:read`; 429. A `POST` because 200 IDs are too long for a query string; read only, not audited (names are no property values, property visibility REQ-160 does not apply, as for `searchEntities`), no `If-Match`.

The frontend resolves the distinct IDs of a rendered chapter (and of the editor content when loaded) in one request, more than 200 in sequential batches of 200; at most 7142 mentions fit in a chapter (shortest mention 14 characters), so at most 36 batches.

### D5 Metatype setting "Mentionable before go-live"

Owner decision 2026-12-07: proposed entities are mentionable in their solution's documentation where the metatype allows it, e.g. on for planning-level types like "Logical Application", off for the effective "Application"; entities of other metatypes become mentionable at the go-live.

- `metatypes.mentionable_before_go_live BOOLEAN NOT NULL DEFAULT false` (V63); `MetatypeDetail.mentionableBeforeGoLive` (read-only in instance responses), element metatypes only.
- `PUT /metamodel/metatypes/{id}/mention-before-go-live` (`updateMetatypeMentionBeforeGoLive`, body `{ mentionableBeforeGoLive }`, `metamodel:write`, `If-Match`), as `updateMetatypeParallelChanges`: possible for every scope and while the metamodel is locked, raises the metatype version, audited as `metamodel.metatype-mention-before-go-live-changed` with before and after; a connection metatype answers 422 naming `mentionableBeforeGoLive`.
- Not inherited: an abstract planning type and its effective subtypes are set independently.
- Packages: a package metatype may carry `mentionableBeforeGoLive` (element metatypes only, else the package is invalid naming `/metatypes/<i>/mentionableBeforeGoLive`); the first import sets it, a re-import keeps the instance value (the administrator's choice wins, as for parallel changes).
- The setting governs only what the search offers. Turning it off does not break existing `#delta:` mentions; they still resolve.
- UI: a switch "Mentionable before go-live" in the metatype detail of the metamodel administration, next to "Show parallel changes in the baseline".

### D6 `[[` in code

The suggestion works in text, inline code and code blocks, but not in `drawio` blocks (raw XML: a name with `<` or `&` would break it) or `oea-diagram` blocks (a diagram ID). The list closes as soon as the query contains `]`, and only takes Enter or Tab while it is open with a match. Typing `A[[Subroutine]]` in Mermaid or `[[https://…]]` in PlantUML is therefore never replaced: either nothing matches, the `]]` closes the list, or Escape keeps the text. In a code block a selection replaces `[[query` with the plain name (REQ-070), without quoting. If the name contains characters the diagram language reserves, the author must quote it.

### D7 Solutions, copies and go-live

- **Entity mentions** are global: copies into solution documents, plateau copies, go-lives and SCR-070 merges move them byte-identically, without a rewrite or a reference ID (unlike chapter references). A deleted entity shows "[deleted]" everywhere and resolves again after a restore.
- **Delta mentions** exist only in solution documents, because the repository is written only by the go-live, which rewrites them. Copies between solutions (plateau mode) keep them unchanged. They resolve in every solution that sees the delta, and after its go-live through the delta's entity.
- **Rewrite at the go-live:** project go-live (`SolutionDocumentMerge.apply` with `createdEntities`) and plateau go-live (`mergePlateau`, `applyInMemory`, with the entities created by the solutions applied so far) replace `#delta:<uuid>]]` with `#entity:<id>]]` for every delta with an entity ID (created now or by an earlier go-live) in the content they write. As in change 1 the backend does not parse Markdown, so only the shape `#delta:<uuid>]]` is replaced, also inside code blocks. A delta without an entity (removed, not gone live) is left unchanged and shows "[deleted]" in the repository.
- **No conflict from the rewrite:** before comparing base, origin and current texts (`changed`, `same()`), the go-live applies the same rewrite to all of them. A successor-plateau solution that copied `#delta:` text therefore does not see the predecessor's rewritten repository text as a change. The conflict texts that SCR-070 receives are rewritten the same way. A chapter changed on both sides still conflicts.
- **Removed delta:** its mentions resolve to nothing and show "[deleted]". This also applies to the orphaned documents of plateau mode.

## Security

- `searchEntities`, `searchSolutionMentionTargets` and `resolveEntityNames` need `entity:read` and return names, metatypes and IDs, but no property values and no deleted entities. They are not audited, because they only read names (as `searchEntities`). The solution variants show only what `getSolutionEntityDetails` would show to the same caller.
- `updateMetatypeMentionBeforeGoLive` needs `metamodel:write` and is audited.
- The read view gets no HTML from the source: the placeholders carry only a decimal ID or a UUID checked by the sanitizer on `span`; names are set by Vue text interpolation; the badge opens the details modal, never a URL. The editor inserts nodes and text through the TipTap API.
- Input limits: `ids` plus `deltaIds` 1 to 200, IDs 1 to 2147483647; `q` at most 255 characters; name in the source 1 to 255 characters; content limit 100 000 unchanged.

## Data Model

`metatypes.mentionable_before_go_live` (V63): `docs/data-model.puml` and `business-objects/metamodel-configuration.md` gain the metatype attribute. Mentions themselves are text in the chapter content.

## Risks / Trade-offs

- The rewrite also changes a mention-shaped text in a code block, which only swaps the ID of such a text.
- A re-import does not turn the setting on for an existing metatype, even when a newer package version ships it on; the administrator does that.
- The search orders by name only; with more than 10 matches the exact name may need more typing.
