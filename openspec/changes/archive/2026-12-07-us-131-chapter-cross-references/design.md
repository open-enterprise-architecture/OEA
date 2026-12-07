# Design

## Context

- Entity documentation (S19): a document per entity and collection, a tree of chapters (depth up to 5, title 1 to 200 characters, optional alias, content up to 100 000 characters) with versions. SCR-069 (`EntityDocumentationPage.vue`) shows the tree and the selected chapter, selected by the query `?chapter=<id>` (`select()` asks before discarding unsaved changes). `ChapterEditor.vue` edits one chapter with `UEditor` of Nuxt UI 4.13.1 (TipTap 3.35.0, `@tiptap/markdown`, which parses with the `marked` instance of `state/editor.ts`). `MarkdownView.vue` renders read-only and the preview through `renderDocument()` of `shared/state/markdown.ts`, which uses **markdown-it** (not `marked`) and DOMPurify with an allowlist (links only `http`, `https`, `mailto`, always `target="_blank"`); fenced diagram blocks become placeholders into which components are teleported. `VersionsPanel.vue` renders a version with `MarkdownView`.
- Solutions copy repository documents into solution documents (`SolutionDocumentation.copy`, `copyFromSolution` in plateau mode, seeding from templates); every copy gives the chapters **new IDs** (`solution_document_chapters.id` is the primary key, `base_chapter_id` and `source_chapter_id` keep the lineage). The go-live (`SolutionDocumentMerge.apply`, project mode) and the plateau go-live (`mergePlateau`, `applyInMemory`, called from `PlateauGoLive`) map a chapter back to its repository chapter by `base_chapter_id` or the chapters created from a source (`liveChaptersOf`, `createdFrom`); a chapter created in the solution gets a new random ID (`Draft.id = UUID.randomUUID()`). Conflicts compare texts byte-exactly (`changed`, `same()`, the origin text) and SCR-070 merges the raw Markdown in `<pre>` panes.
- The entity details tab "Documentation" (SCR-012) lists documents only and renders no content.

## Goals / Non-Goals

**Goals:** US-131 AC1 to AC4 with REQ-134 realigned.

**Non-Goals:** references across documents or collections (REQ-134 BR-15); entity mentions (change 2); a search operation in the API; rendering references in the portal (SCR-051 is change 4, which reuses this rendering); rendering references in the merge panes of SCR-070.

## Decisions

### D1 Storage format

`{{<name>#chapter:<referenceId>}}` in the Markdown. The separator is `#`, not `|` as in REQ-134: a `|` would split a GFM table cell, and references in tables must work. `<name>` is the chapter title at insertion with `{`, `}`, `|` and line breaks replaced by a space (fallback for readers of the raw text only, never displayed when the target resolves); it is 1 to 200 characters (the title limit) and may contain `#` (the last `#chapter:` delimits). `<referenceId>` is a UUID, matched case-insensitively. Pattern: `\{\{([^{}|\n]{1,200})#chapter:([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})\}\}`; anything else stays text. The longest reference has 249 characters; the content limit stays 100 000.

Two parsers, one pattern (exported once from `shared/state/chapterReference.ts`):

- **Editor:** an inline atom node `chapterReference` (attributes `referenceId`, `name`) with `markdownTokenizer` (level `inline`, start `{{`), `parseMarkdown` and `renderMarkdown` of TipTap 3.35 (`@tiptap/markdown`). `renderMarkdown` writes the stored `name` unchanged, so opening and saving a chapter does not change its text. `marked` runs no inline tokenizers in code spans and code blocks, so there it stays text.
- **Read view:** an inline rule of markdown-it in `renderDocument()` (not in `renderMarkdown()` of the dashboard text widget) that emits `<span data-oea-chapter="<referenceId>"></span>`; outside a link label only (inside one it stays text, no nested link). The sanitizer keeps `data-oea-chapter` only on `span` and only for a UUID. The name never enters the HTML.

### D2 Editor

A suggestion with the `Suggestion` utility of `@tiptap/suggestion` 3.35.0 (added as a direct dependency pinned to the version Nuxt UI brings; already in `THIRD-PARTY-LICENSES.md`), char `{{`, `allowSpaces: true`, `allowedPrefixes: null` (also after `[` in a Mermaid label), rendered as a Nuxt UI list under the cursor. It lists the chapters of the open document (the loaded tree; the current chapter included, a reference to itself is allowed), filtered case-insensitively by title and alias: matches whose title or alias starts with the query first, then those containing it, each in tree order; at most 20 shown, the first preselected; Arrow keys move, Enter or click inserts, Escape closes and leaves the typed text. Without a match the list is closed. In text the selection inserts the node of D1 with the `referenceId` of the chapter; in a code block (also inline code) it inserts the plain current title. In the editor the node shows the current title from the chapter map (or the red "[deleted chapter]") as a non-navigating chip.

`ChapterEditor` gets a prop `chapters: ChapterReferenceTarget[]` (`referenceId`, `id`, `title`, `alias`), passed by `EntityDocumentationPage` from the tree of the shown document.

### D3 Rendering and navigation

`MarkdownView` gets the optional prop `chapters` and emits `navigate(chapterId)`. It collects the `[data-oea-chapter]` placeholders like the block placeholders and teleports a `ChapterReference.vue` into each: for a resolved reference an `<a>` with the `href` of the same page with `?chapter=<id>` (resolved by the router, no `target`), whose click is prevented and emitted as `navigate`; the page calls `select(id)`, which asks before discarding unsaved changes and scrolls the tree entry into view. An unresolved reference (no chapter with this `referenceId` in the map: deleted, of another document, or no map passed) shows the i18n text "[deleted chapter]" / "[gelöschtes Kapitel]" in `text-error`, no link. The name is set by Vue text interpolation, never by `v-html`.

Where references render:

| View | Map | Navigation |
|---|---|---|
| SCR-069 read view and editor preview | the tree of the shown document | `select(id)` |
| SCR-069 "Versions" panel (`VersionsPanel` passes the map on) | the current tree | `select(id)` (closes the panel) |
| SCR-069 in a solution, "Show repository state" | the tree of the shown repository document | `select(id)` |
| SCR-070 merge panes, dashboard text widget | none: raw Markdown / text | – |
| SCR-012 tab "Documentation" | not applicable (no content) | – |

### D4 Copies keep references: the reference ID

**Check result.** Chapter IDs survive inside a document: moving, renaming, restoring a chapter version (`restoreDocumentChapter`, `restoreSolutionDocumentChapter`: same chapter, earlier text, whose references point into the same document), removing a template (the chapter stays), the orphaned document of plateau mode and its reassignment (`reassignSolutionDocument` moves the document with its chapters), and the deletion and restore of an entity with its documentation. Template seeding writes empty content, so it holds no references. IDs do **not** survive: the copy into a solution document (`copy`, `copyFromSolution`), the restore of a removed chapter in a solution, and the go-live of a chapter created in a solution (new random ID). A rewrite of the text on every copy would put the base, origin and current texts of a solution chapter into different ID spaces, so the byte-exact conflict detection and the three-way merge of SCR-070 would report every chapter with a reference as changed.

**Decision: no rewriting on copy; references point to a reference ID that every copy keeps.**

- Migration V62: `solution_document_chapters.reference_id UUID NOT NULL`, backfilled with `COALESCE(base_chapter_id, id)` (no content holds references yet), unique per document (`UNIQUE (document_id, reference_id)`). A repository chapter's reference ID is its `id`.
- `SolutionDocumentStore.insertChapter` takes the reference ID. `SolutionDocumentation.copyLevel` (repository → solution): the repository chapter's `id`. `copyLevelFromSolution` (plateau, predecessor solution → solution): the source chapter's `reference_id`. A chapter added in the solution and a seeded chapter: its own `id`. Restore of a removed chapter: its `base_chapter_id`, else the `reference_id` of its source chapter if it still exists, else its own `id`.
- Go-live (`SolutionDocumentMerge.merge`/`apply`) and plateau go-live (`mergePlateau`, `applyInMemory`, so that later solutions of the plateau see the same IDs): a chapter matched to a repository chapter keeps that chapter's ID (for a copied chapter that is its reference ID); a **created** chapter gets its reference ID as its repository ID unless a repository chapter already has that ID (the pure merge gets a predicate `taken`; deleted repository chapters are removed, so their IDs are free again and older references to them resolve once more), else a new random ID.
- Only where a chapter of the document ends up with a repository ID other than its reference ID (a seeded chapter matched by template to an existing repository chapter; a taken ID), the go-live rewrites `#chapter:<referenceId>}}` to `#chapter:<repository id>}}` in the content of the chapters it writes, after the merge, so the comparison is not affected. The backend does not parse Markdown: a match inside a code block is rewritten too, which only changes the ID of a reference-shaped text.
- The three-way merge (SCR-070) compares texts that all use reference IDs, so no reference creates a conflict by itself.

**Contract:** `SolutionDocumentChapterNode` and `SolutionDocumentChapter` get the required read-only `referenceId` (UUID). The frontend adapter (`documentationAdapter.ts`) sets `referenceId = id` for repository chapters, so the page builds one map `referenceId → { id, title, alias }` for both. No new operation, no new permission.

### D5 Story status sync

US-070 (all AC realized in S19) and US-129 (Draw.io came with `us-078-plantuml-drawio`) are set to done; US-131 to done with this change.

## Security

- The read view gets no HTML from the source: the placeholder carries only a UUID checked by the sanitizer on `span`; the name comes from the loaded chapters and is set as text; the link target is built by the router for the same page, never a URL from the text.
- The editor node renders its attributes as text; the suggestion inserts the node through the TipTap API, not as HTML.
- No new operation and no new permission: who reads the document reads the titles of its chapters. `referenceId` is exposed only where the chapter is readable.
- Input limits: name 1 to 200 characters, the ID a UUID; the content limit of 100 000 characters is unchanged.

## Data Model

`solution_document_chapters.reference_id` (V62; `docs/data-model.puml` and `business-objects/document-collection.md` note it, as the document chapter of a solution). References themselves are text in the chapter content.

## Risks / Trade-offs

- A reference into a chapter the reader cannot see: not possible, all chapters of a document share its visibility.
- In the rare rewrite case of D4 a later solution of the same plateau that copied the earlier solution's text sees the rewritten state as changed and gets a documentation conflict; it is resolvable in SCR-070.
- A reference copied by hand into another document shows "[deleted chapter]" (BR-15), as designed.
- The merge panes of SCR-070 show the raw form `{{name#chapter:<id>}}`.
