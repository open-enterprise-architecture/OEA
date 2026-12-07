# Tasks

## 1. Contract and backend (D4)

- [x] 1.1 Contract: the required read-only `referenceId` (UUID) on `SolutionDocumentChapterNode` and `SolutionDocumentChapter` in `api/openapi.yaml`; Redocly lint, `python3 scripts/check_openapi_authorization.py`, `python3 scripts/test_check_openapi_authorization.py`.

  Verification: lint and both scripts pass; no operation added.
- [x] 1.2 Migration V62: `solution_document_chapters.reference_id UUID NOT NULL`, backfilled with `COALESCE(base_chapter_id, id)`, `UNIQUE (document_id, reference_id)`; `docs/data-model.puml` and `business-objects/document-collection.md` note the column.

  Verification: migration test: a copied chapter gets its `base_chapter_id`, an added one its `id`; a second chapter of the same document with the same reference ID is rejected by the constraint, one in another document is accepted.
- [x] 1.3 Reference IDs on copy (`SolutionDocumentStore.insertChapter`, `SolutionDocumentation.copyLevel`, `copyLevelFromSolution`, the creation and seeding of a chapter, the restore of a removed chapter) as in D4; the chapter responses carry `referenceId`.

  Verification: integration tests: repository copy → reference ID = repository chapter ID; plateau copy of a chapter created in the predecessor solution → the predecessor chapter's reference ID, also over two plateaus; added and seeded chapter → own ID; restored removed chapter → its base chapter ID; the content is copied byte-identically (no rewrite).
- [x] 1.4 Go-live and plateau go-live (`SolutionDocumentMerge.merge`, `apply`, `mergePlateau`, `applyInMemory`) as in D4: a created chapter takes its reference ID as repository ID unless taken, else a new ID with the rewrite of D4 in the content written.

  Verification: integration tests: a reference to a chapter created in the solution resolves in the repository after the go-live (repository ID = reference ID); the same after a plateau go-live with two solutions of one plateau and with a source that never goes live; a seeded chapter matched by template to an existing repository chapter → the reference in the written content is rewritten to the repository ID, a reference-shaped text with a non-UUID ID stays unchanged; an unchanged chapter with a reference causes no documentation conflict, a chapter changed on both sides still does; a conflict resolved in SCR-070 keeps the reference.

## 2. Format and rendering (D1, D3)

- [x] 2.1 The pattern of D1 (`shared/state/chapterReference.ts`), the markdown-it rule and the sanitizer rule in `renderDocument()`, the TipTap node `chapterReference` with `markdownTokenizer` and `renderMarkdown`.

  Verification: unit tests (parameterized): a name of 1 and of 200 characters is recognized, 0 and 201 stay text; a name with `{`, `}`, `|` or a line break stays text, one with `#` is recognized; an upper-case UUID is recognized, a 35-character or non-hex ID stays text; inside inline code, a code block and a link label it stays text; two references in one line; a reference in a table cell; `renderMarkdown()` of the text widget leaves it as text; the sanitizer drops `data-oea-chapter` with a non-UUID value or on another element; the editor round trip of a chapter with references gives back the same Markdown.
- [x] 2.2 `ChapterReference.vue`, `MarkdownView` (`chapters`, `navigate`), `VersionsPanel` and `EntityDocumentationPage` passing the map of the shown document (repository: `referenceId = id` in `documentationAdapter.ts`); i18n `documentation.reference.deleted` (en "[deleted chapter]", de "[gelöschtes Kapitel]").

  Verification: component tests: an existing target shows its current title as a link with `?chapter=<id>` and the click selects the chapter, with the discard dialog when the editor has unsaved changes; a renamed target shows the new title; a deleted target, an ID of another document and a view without map show the red "[deleted chapter]" without a link; a source name `<script>x</script>` never reaches the DOM; in a solution document the reference ID of a copied chapter resolves to the solution chapter; the versions panel renders and navigates.

## 3. Editor (D2)

- [x] 3.1 The `{{` suggestion (`@tiptap/suggestion` 3.35.0 as a direct dependency, `ChapterEditor` prop `chapters`), in text, inline code and code blocks; the node shows the current title or "[deleted chapter]".

  Verification: component tests: `{{Buil` lists "Building block view" first and preselected; `{{bbv` finds it by its alias; a prefix match comes before a contains match; Enter inserts `{{Building block view#chapter:<referenceId>}}`; a title with `|` and `{` is inserted with spaces in their place; Escape leaves `{{Buil` as text; 20 matching chapters show 20, 21 show 20; no match closes the list; the current chapter is offered; in a Mermaid block after `[` and in inline code the plain title is inserted; a reference whose target is renamed shows the new title in the editor while the saved Markdown is unchanged.
- [x] 3.2 SCR-069 story (`frontend/src/screens/SCR-069-entity-documentation.stories.ts`): a state with the open suggestion and a chapter with a resolved and a deleted reference.

  Verification: `python3 scripts/check_screens.py` passes; the story renders in light and dark.

## 4. Wrap-up

- [x] 4.1 Manual *Documenting entities* (`manual/usage/entity-documentation.md`, `manual/de/usage/entity-documentation.md`): a section on referring to chapters (`{{`, search by name and alias, code blocks, "[deleted chapter]", references in solutions); US-131 in `covers.stories`; VitePress build.
- [x] 4.2 Doc sync: REQ-134 realigned (format `{{name#chapter:<id>}}`, "[deleted chapter]" without ID, code blocks and inline code, alias search, no search operation, the reference ID of D4); US-131, US-070 and US-129 done (D5); SCREENS.md SCR-069 names the `{{` chapter references; `THIRD-PARTY-LICENSES.md` regenerated after adding `@tiptap/suggestion`.
- [x] 4.3 `python3 scripts/generate_traceability.py`, `python3 scripts/validate_links.py`, `python3 scripts/check_screens.py`, `python3 scripts/generate_third_party_licenses.py --check`, markdownlint on the changed Markdown, `openspec validate us-131-chapter-cross-references --strict`, `openspec validate --specs --strict`.
