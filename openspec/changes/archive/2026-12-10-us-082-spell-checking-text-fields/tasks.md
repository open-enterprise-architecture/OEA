# Tasks

## 1. Frontend

- [x] 1.1 Extract the shared scheduler `state/spellScheduler.ts` from `state/spellCheck.ts` (D3); the extension uses it; `resetSpellScheduler()` is called in `test/setup.ts`.

  Verification: `spellCheck.spec.ts` and `ChapterEditor.spell.spec.ts` pass with at most import changes; new unit tests with fake timers for the scheduler: 2 requests from two fields at the same time and a third waits; the cache holds 500 entries and the 501st evicts the least recently used; a text of 20 000 code units is one request and one of 20 001 two, the cut at the last whitespace and never inside a surrogate pair; an empty and a whitespace-only text send nothing, a text of 1 character is sent; a request open at 14 999 ms is kept and at 15 000 ms aborted and counted as a failure; after a failure no retry at 29 999 ms and one at 30 000 ms; a failure seen by one client is reported to all and the next answer clears it; a field's new pass aborts its older request (also a waiting one) but not the request of another field or of the chapter editor.
- [x] 1.2 Move the underline CSS from `ChapterEditor.vue` into a shared stylesheet loaded with the app; extract the suggestion panel into `SpellSuggestionPanel.vue` (D1, D4); the chapter editor uses both unchanged in behaviour.

  Verification: `ChapterEditor.spell.spec.ts` and the SCR-069 spell stories pass unchanged; panel tests: a message and a suggestion holding `<b>x</b>` are shown as text; 0 suggestions show "No suggestions", 5 suggestions show 5 buttons.
- [x] 1.3 `SpellTextarea.vue` (D1, D4, D6) with the mirror, the underlines, the panel and the failure icon, and a `fetchFn` prop.

  Verification: component tests: no request after 499 ms, one after 500 ms; disabled, check off, `spellChecking` false: no request, and `spellcheck` is `false` only when the check is off; underline spans with the three classes at the right offsets, also after umlauts and an emoji; a match ending beyond the text is dropped; style hints hidden → no `oea-spell-style`; a click with the caret in a match and `Mod-.` open the panel, outside a match nothing opens; a suggestion replaces the text, emits `update:modelValue` once and the underline is gone; no replacement when the text changed meanwhile; with `maxlength` 20, a suggestion giving exactly 20 characters is applied and one giving 21 is disabled; "Ignore" drops the underline until the text changes; Escape closes the panel, returns the focus to the textarea and does not close a surrounding `UModal`; field text, message and suggestion with HTML are shown as text (no element created); 502 and a network error show the icon and keep `spellcheck`; the `lang` attribute follows the language override and the UI language; no `console` call carries the text.
- [x] 1.4 Use `SpellTextarea` in `EntityDetailsPanel.vue`, `SolutionDeltaDialog.vue`, `SolutionModifyDialog.vue` and `PropertyInput.vue` (D2); `PropertyInput` gets an optional `fetchFn` passed by the three.

  Verification: the existing tests of the four components pass; new tests: the description and a `text` property are `SpellTextarea`, a `text` property as tags (details panel, affected attributes) and a `string` property are not; the read-only details panel and a disabled property send no check; the description still takes 2000 characters and not 2001 (`maxlength`).
- [x] 1.5 Profile page section "Spell checking" (D5); i18n en/de.

  Verification: component tests: each switch and the language apply at once and save through `updateMySpellCheckingPreferences` with the full preferences; a failed save shows the error toast and keeps the change for the session; the system admin account sees the note, its change applies for the session and nothing is sent; a change applies to an open chapter editor and to a `SpellTextarea` (shared state).
- [x] 1.6 Stories: the fetch fakes of `test/diagrams.ts` and `test/solutions.ts` answer `GET /rendering/capabilities` and `POST /documentation/spell-check` (through `renderingApi` of `test/rendering.ts`). SCR-021: a new story after `DetailsEditing` with `ME_DIAGRAM_WRITER`, an underlined description in the details panel and the open suggestion panel. SCR-061: a new story after `NewEntityDialog` with an underlined description in the dialog "New entity" (a `text` property only if the fixtures get one without breaking other stories). SCR-005: a story with the section. Existing first stories stay the screen images. SCREENS.md entries of SCR-005, SCR-021 and SCR-061.

  Verification: `test:stories` passes including a11y; a story test checks that an underline lies under its word (mirror alignment); `check_screens.py` passes.

## 2. Documentation

- [x] 2.1 Manual en and de: the spell checking of descriptions and free-text properties in `usage/diagrams.md` (details panel) and `usage/solutions.md` (dialogs "New entity" and "Modify entity"), each linking to the section in `usage/entity-documentation.md#spell-checking`; the preferences in `usage/login.md#your-profile`; `administration/spell-checking.md`: the fields that are checked and that their text is sent to the server. The SCR-038 texts `systemSettings.spellChecking.description` and `notice` (en/de) name descriptions and free-text properties next to the chapter text. REQ-080 (scope paragraph, AC3 "chapter text", implementation and verification status, version, change history) and US-082 (ACs, implementation notes, status); `requirements/traceability.md`.

  Verification: `check_manual.py`, `validate_links.py`, `generate_traceability.py --check`, markdownlint pass; the VitePress build passes.

## 3. Checks

- [x] 3.1 All local checks of AGENTS.md "Before Pushing" and of the CI job "Requirements completeness"; `openspec validate us-082-spell-checking-text-fields --strict`; frontend unit tests, type check, build, `test:stories`, `test:csp`; backend `mvn verify` only if backend files changed.

  Verification: all pass.
