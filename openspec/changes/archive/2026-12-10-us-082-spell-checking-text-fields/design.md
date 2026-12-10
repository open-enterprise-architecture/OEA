# Design

## Context

Change 3 `us-082-spell-checking` (archived `2026-12-10-us-082-spell-checking`) delivered the check endpoint `POST /documentation/spell-check` (`checkSpelling`, `anyOfPermissions` `entity:write`, `solution:write`), the LanguageTool settings, `RenderingCapabilities.spellChecking` (read once per page load by `ensureCapabilities` in `state/rendering/capabilities.ts`), the personal preferences (`Me.spellChecking`, `PUT /me/preferences/spell-checking`, applied and saved by `changeSpellPreferences` in `state/spellPreferences.ts`) and the ProseMirror extension `frontend/src/features/documentation/state/spellCheck.ts` of the chapter editor. The suggestion panel and the failure icon (`i-lucide-triangle-alert`, tooltip `documentation.spell.unavailable`) are inline markup of `ChapterEditor.vue`, and the underline CSS (`.oea-spell`, `.oea-spell-spelling`, `-grammar`, `-style`) is an unscoped `<style>` block of `ChapterEditor.vue`, so it is only loaded with the chapter editor. The owner decided on 2026-12-10 that entity descriptions and free-text properties get the LanguageTool check too.

These fields are `UTextarea`s:

- the entity description and the properties of the entity details panel of the diagram editor (`EntityDetailsPanel.vue`, SCR-021, editable while the panel's `editable` prop is true, i.e. with `entity:write`);
- the description and the properties of the dialog of a new entity delta (`SolutionDeltaDialog.vue`) and of a modified entity delta (`SolutionModifyDialog.vue`), both in a `UModal` on SCR-061, editable with `solution:write`;
- the properties go through `PropertyInput.vue` (used only by these three components); a `text` property is a `UTextarea`, or `UInputTags` when the screen passes `tags` (only the details panel does, for the BPMN property "affected attributes").

The description has `maxlength` 2000 (`CANVAS_LIMITS.entityDescription`, `DESCRIPTION_MAX`). `PropertyInput` sets no `maxlength` on a `text` property; the server validates the `maxLength` of the definition, which may be absent, so a property text can exceed the 20 000 code units of one check.

## Goals / Non-Goals

**Goals:** the LanguageTool check, its underlines and suggestions in the fields above, with the behaviour of the chapter editor; the preferences also on the profile page, since the fields have no toolbar.

**Non-Goals:**

- other text fields (names, descriptions of catalogs, diagrams, dashboards, roles, plateaus, metamodel objects, solution vision, restore reasons): they keep the browser check only; REQ-080 names entity descriptions and free-text properties;
- `string` and `url` properties (single-line `UInput`) and `text` properties shown as tags;
- read-only display of a description or property;
- any contract, backend or migration change.

## Decisions

### D1 – `SpellTextarea`

A component `frontend/src/features/documentation/components/SpellTextarea.vue` with the props, `v-model` and attributes of `UTextarea` it is used with (`rows`, `autoresize`, `maxlength`, `disabled`, `highlight`, `data-testid` passed to the textarea) plus `fetchFn`, rendering a `UTextarea` in a `relative` wrapper and, behind it, a mirror layer:

- the mirror is an `aria-hidden` element positioned over the textarea's content box with the same font, line height, letter spacing, padding, border width, `white-space: pre-wrap`, `overflow-wrap: break-word` and width (copied from the computed style of the textarea at mount and on resize); its text is transparent, and each match is a `span` with the classes `oea-spell oea-spell-spelling`, `-grammar` or `-style`;
- the mirror is built with Vue text interpolation only (no `v-html`, no `innerHTML`), so neither the field text nor anything from the server becomes markup;
- the underline CSS moves from `ChapterEditor.vue` into a shared stylesheet loaded with the app (`frontend/src/style.css`, imported in `main.ts`, or a file it imports), so it applies on pages without the chapter editor; the chapter editor keeps its look;
- the textarea background is transparent so the underlines show; the mirror follows `scrollTop` and the size of the textarea (a `ResizeObserver`, also for `autoresize`);
- the mirror never takes pointer events; the textarea keeps focus, selection, IME and the browser's own check;
- `spellcheck` and `lang` are set on the textarea from the preferences, as on the editor root (D6 of change 3): `spellcheck="false"` only when the person switched the check off;
- the component calls `ensureCapabilities(fetchFn)` on mount; when the field is disabled, the check is off or `spellChecking` is false, it sends nothing and draws no underlines;
- a text that is empty or only whitespace is not sent (the contract needs at least 1 character);
- a match whose range ends beyond the checked text is dropped.

`fetchFn` is passed from `EntityDetailsPanel`, `SolutionDeltaDialog` and `SolutionModifyDialog` (which have it) through a new optional `fetchFn` prop of `PropertyInput`.

Alternatives: a `contenteditable` or a small ProseMirror instance per field would give decorations for free, but changes the behaviour of the form fields (validation, `maxlength`, autoresize, tests) of four components; the mirror keeps the `UTextarea` unchanged.

### D2 – Where it is used

`SpellTextarea` replaces `UTextarea` for the description in `EntityDetailsPanel.vue`, `SolutionDeltaDialog.vue` and `SolutionModifyDialog.vue`, and for a `text` property not shown as tags in `PropertyInput.vue` (used by the same three). Everything else stays `UTextarea`.

### D3 – Shared scheduling

The parts of `state/spellCheck.ts` that do not need ProseMirror – the request with its 15 s timeout, the cache of 500 entries keyed by language and text, the limit of 2 concurrent requests, the retry at most once per 30 s after a failure, the splitting of a text over 20 000 code units at the last whitespace before the limit (never inside a surrogate pair), the mapping of the answer and the failure state – move into a module `state/spellScheduler.ts`. There is one scheduler per page (a module-level instance), so all fields and the chapter editor share the cache, the concurrency limit and the failure state; a failure seen by one client shows the indicator in all of them, and the next successful answer clears it. `resetSpellScheduler()` clears cache, queue and failure state; `test/setup.ts` calls it next to `resetCapabilities()`.

Each field keeps its own pause of 500 ms after its last input; a new pass of a field aborts its older request (also one still waiting for a slot), but not the requests of other fields or of the chapter editor. The extension uses the scheduler as one client with the same semantics (its newer pass aborts its older one). The constants and the helpers the existing tests import (`SPELL_*`, `MatchCache`, `unitsOf`, `batchesOf`, `collectBlocks`) stay importable from `state/spellCheck.ts` (re-exported where moved), so `spellCheck.spec.ts` and `ChapterEditor.spell.spec.ts` pass unchanged apart from imports.

A field is one unit: its text is sent as is (no masking: descriptions and properties hold no mentions or references); offsets are UTF-16 code units as in change 3. A field whose text changed drops its underlines until its next answer.

### D4 – Suggestions

The suggestion panel of `ChapterEditor.vue` is extracted into `components/SpellSuggestionPanel.vue` (category and message as text, up to 5 suggestion buttons, "No suggestions", "Ignore", Escape), positioned by its parent; the chapter editor keeps its `fixed` position and its tests. `SpellTextarea` renders the panel inside its own wrapper (no teleport), `absolute` below the match's `span` in the mirror: viewport coordinates would be wrong inside the transformed content of a `UModal`, and a teleported panel would leave the modal's focus trap.

A click in the textarea that leaves the caret (collapsed selection) inside a match, or `Mod-.` with the caret inside one, opens the panel and moves the focus to its first button; a click outside a match closes it. A suggestion replaces the match only if the text at its offset is still the checked text and the result does not exceed the field's `maxlength` (otherwise the suggestion button is disabled): the component focuses the textarea, selects the range and calls `document.execCommand('insertText')`, so the browser's undo reverts it and `v-model` receives one `input` event; where that returns `false`, `setRangeText` and an `input` event. "Ignore" drops this match until the field's text changes. Escape closes only the panel (`stopPropagation`, so a surrounding `UModal` stays open) and returns the focus to the textarea with the caret where it was.

### D5 – Preferences on the profile page

The profile page (SCR-005) gets a section "Spell checking" below the language with a switch "Check spelling", a switch "Show style hints" and a language select ("Automatic (<language>)" plus the 7 languages), changed through `changeSpellPreferences` like the toolbar of the chapter editor (shared state `state/spellPreferences.ts`): a change applies at once and is saved in the background; a failed save shows the error toast `documentation.spell.saveFailed` and keeps the change for the session, as in the toolbar (D8 of change 3). For the system admin account (`principalType` `system-admin-account`) the section works for the session and shows a note that changes are not stored; nothing is sent, as the endpoint answers 403. Service accounts have no profile page. The i18n keys of the toolbar (`documentation.spell.*`) are reused; new keys only for the section title and the note.

### D6 – Failure indicator

While the scheduler is in its failure state and a field is focused or has been checked, the field shows the icon of the chapter editor's toolbar (`i-lucide-triangle-alert`, `text-warning`, `role="img"`, `aria-label` and `title` `documentation.spell.unavailable` "Extended spell checking is unavailable") in its top right corner, `pointer-events: none` on everything but the icon; the browser check stays and no other message is shown.

## Security

- **Authorization:** unchanged. `checkSpelling` allows `entity:write` or `solution:write`, the permissions that make these fields editable; a read-only or disabled field sends nothing. Preferences are saved only for the own person.
- **Data leaving the instance:** descriptions and free-text properties now go to the configured LanguageTool server as well, only after an administrator configured it (audited, change 3). The notice of the section "Spell checking" of SCR-038 and the administration manual name these texts next to the chapter text (MODIFIED requirement "Section \"Spell checking\"").
- **Output:** the mirror and the panel render the field text, messages and suggestions as text only; a suggestion is inserted as text. No HTML from the server or from the field reaches the DOM.
- **Logging:** the frontend logs neither the text nor the answer (no `console` output with them); the backend is unchanged (no text in logs, D2 of change 3).
- **Input limits:** unchanged in the contract (text 1–20 000 code units, 7 languages, at most 200 matches, 5 suggestions of at most 100 characters, message at most 500 characters). The client splits longer texts (D3), sends no empty text, drops matches beyond the text and never lets a suggestion exceed the field's `maxlength` (D4).
- **Load:** one request per changed field after 500 ms, bounded by the shared limit of 2 concurrent requests, the cache, the retry pause and the per-principal rate limit of the backend.

## Risks / Trade-offs

- **Mirror drift:** a font or padding difference between mirror and textarea moves the underlines. Mitigation: the mirror copies the computed style of the textarea at mount and on resize; a story test checks that an underline lies under its word.
- **Panel in the details panel:** the panel lies inside the scrolling `aside` of the details panel and may need scrolling to be seen fully near its bottom; accepted to keep focus and position correct in modals.
- **Many fields:** a dialog with many `text` properties sends one request per changed field; the shared limit of 2 concurrent requests and the cache bound the load.
- **Capabilities:** `GET /rendering/capabilities` needs `entity:read`; a person with `solution:write` but without `entity:read` gets no LanguageTool check and keeps the browser check.
- **`execCommand`:** deprecated but supported by all target browsers; the fallback keeps the replacement working without the undo step.
