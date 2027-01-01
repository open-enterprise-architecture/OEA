# Proposal

## Why

S20 change 3b ([sprint plan](../../../../docs/sprint-plan.md)). Change 3 `us-082-spell-checking` brought the LanguageTool check to the chapter editor. The owner decided on 2026-12-10 that entity descriptions and free-text properties get the check as well (REQ-080 names "entity descriptions, free-text properties"). These are plain text fields (`UTextarea`), not a ProseMirror editor, so they need their own underline layer; the check endpoint, the settings and the personal preferences of change 3 are reused unchanged.

## Traceability

| Artifact | Reference |
|---|---|
| User story | [US-082](../../../../requirements/user-stories/US-082-spell-checking-wysiwyg.md) |
| Requirement | [REQ-080](../../../../requirements/req/REQ-080-spell-checking-wysiwyg.md); REQ-079 (UI language) |
| Use case | [UC-09](../../../../requirements/use-cases/UC-09-document-solution-architecture-arc42.md) |
| Sprint | S20, change 3b |
| Owner decisions | 2026-12-10: descriptions and free-text properties get the LanguageTool check (change 3b) |
| Previous change | `openspec/changes/archive/2026-12-10-us-082-spell-checking` |
| Screens | SCR-021 (diagram editor, entity details panel), SCR-061 (solution, delta dialogs), SCR-005 (profile) |

## What Changes

- **Text fields (D1, D2):** a component `SpellTextarea` wraps `UTextarea` with a mirror layer behind the text that draws the underlines of the LanguageTool matches (spelling red, grammar blue, style gray), rendered as text only. It replaces `UTextarea` in the entity description and in free-text properties (`text`, not as tags) of the entity details panel (SCR-021), the dialog of a new entity delta and the dialog of a modified entity delta (SCR-061). The underline CSS moves from the chapter editor into a shared stylesheet.
- **Shared scheduling (D3):** the pause, the cache, the concurrency, the timeout and the retry of the chapter editor's extension are moved into a module without TipTap that both the extension and the fields use; the chapter editor behaves as before.
- **Suggestions (D4):** a click in an underline, or `Mod-.` with the caret in one, opens the suggestion panel of the chapter editor, extracted into a component and shown inside the field (so it works in modal dialogs); a suggestion replaces the text so that the browser's undo reverts it, never beyond the field's `maxlength`; "Ignore" drops the underline.
- **Preferences (D5):** the fields follow the personal preferences of change 3 (on/off, style hints, language). As the fields have no toolbar, the profile page (SCR-005) gets a section "Spell checking" with the same three preferences and the same saving as the toolbar.
- **Failure (D6):** the browser check stays; the warning icon of the chapter editor's toolbar in the corner of the field shows that extended checking is unavailable.
- **Data leaving the instance:** the notice of SCR-038 and the administration manual name descriptions and free-text properties next to the chapter text.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `platform/spell-checking`: ADDED the check of text fields; MODIFIED the preferences, which are also set on the profile page, and the section "Spell checking" of SCR-038, whose notice names the checked fields.

## Impact

- **Contract and backend:** none. `checkSpelling` already allows `entity:write` and `solution:write`, the two permissions that edit these fields; `updateMySpellCheckingPreferences` and `Me.spellChecking` exist.
- **Frontend:** `SpellTextarea.vue`, `SpellSuggestionPanel.vue` (extracted from `ChapterEditor.vue`), the shared scheduler `state/spellScheduler.ts` extracted from `state/spellCheck.ts`, the underline CSS in the global stylesheet, `PropertyInput.vue`, `EntityDetailsPanel.vue`, `SolutionDeltaDialog.vue`, `SolutionModifyDialog.vue`, `ProfilePage.vue`, i18n (also the SCR-038 notice), the fetch fakes of the stories.
- **Docs:** user manual en/de (diagrams, solutions, profile, administration of spell checking), REQ-080 and US-082 (scope realignment of change 3 resolved), SCREENS.md entries of SCR-005, SCR-021 and SCR-061.
