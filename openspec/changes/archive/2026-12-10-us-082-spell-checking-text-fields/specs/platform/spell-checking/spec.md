## ADDED Requirements

### Requirement: Spell checking in text fields

The entity description and free-text properties SHALL be checked in the entity details panel and the dialogs of a new and a modified entity delta: while editable with `spellChecking` and the check on, a changed non-empty field is sent 500 ms after the last input and its matches underlined by category. A click or `Mod-.` SHALL show message and suggestions as text; a failure SHALL keep the browser check.

Trace: US-082, REQ-080 AC1 AC3 AC4 AC5, owner decision 2026-12-10

#### Scenario: Description underlined

- **WHEN** Michael types "Das ist ein Fehlr." into the description of an entity in the details panel and stops for 500 ms, and the server reports a `misspelling` on "Fehlr"
- **THEN** "Fehlr" is underlined red, and no check was sent after 499 ms

#### Scenario: Replace by a suggestion

- **WHEN** Michael clicks into the underline under "Fehlr" and chooses "Fehler"
- **THEN** the field reads "Das ist ein Fehler.", the underline is gone, and one undo restores "Fehlr"

#### Scenario: Suggestion beyond the limit

- **WHEN** a description of 2000 characters has an underline whose suggestion is one character longer than the underlined text
- **THEN** the suggestion cannot be chosen and the text stays unchanged

#### Scenario: Free-text property

- **WHEN** Michael edits a free-text property in the dialog of a new entity delta
- **THEN** it is checked like the description, while a property entered as tags in the details panel is not

#### Scenario: Escape in a dialog

- **WHEN** the suggestions of a field in the dialog of a modified entity delta are open and Michael presses Escape
- **THEN** only the suggestions close, the dialog stays open and the focus returns to the field

#### Scenario: Read-only field

- **WHEN** Michael views an entity in the details panel without `entity:write`
- **THEN** no check is sent

#### Scenario: Server unreachable

- **WHEN** the check answers 502
- **THEN** the field keeps `spellcheck`, shows no error message and shows the icon that extended checking is unavailable

#### Scenario: Check off

- **WHEN** Michael has switched the spell checking off
- **THEN** the fields have `spellcheck="false"` and send no check

## MODIFIED Requirements

### Requirement: Spell checking preferences

A person SHALL switch the check on and off, hide style hints and override the check language in the editor toolbar and on the profile page, stored per person, returned in `GET /me`; service accounts and the system admin account SHALL get 403 on storing. Off SHALL remove the browser check and send nothing. Without an override, the language SHALL follow the UI language (`en-US`, `de-DE`, `fr`, `it`).

Trace: US-082, REQ-080 AC2 AC4 AC7, REQ-079

#### Scenario: Switch off

- **WHEN** Michael switches the spell checking off and reloads the page
- **THEN** the editor root has `spellcheck="false"`, no check is sent and the button shows the check as off

#### Scenario: Language override

- **WHEN** Michael, with the UI in German, chooses `de-CH`
- **THEN** the checks are sent with `de-CH` and the root has `lang="de-CH"`

#### Scenario: Hide style hints

- **WHEN** Michael hides style hints
- **THEN** `style` matches are not underlined, while spelling and grammar matches are

#### Scenario: Invalid language

- **WHEN** a person stores the language `de-CH`, and then `xx-yy` or `de-ch`
- **THEN** the first is stored, and the others answer 400 and change nothing

#### Scenario: Service account

- **WHEN** a service account stores spell checking preferences
- **THEN** the request answers 403

#### Scenario: Profile page

- **WHEN** Michael switches the spell checking off on the profile page
- **THEN** it is stored, and the chapter editor and the text fields use the check as off

#### Scenario: System admin account on the profile page

- **WHEN** the system admin account switches the spell checking off on the profile page
- **THEN** the change applies for the session, a note says it is not stored, and nothing is sent

### Requirement: Section "Spell checking"

SCR-038 "System settings" SHALL show the section "Spell checking" to holders of `settings:manage`, with the LanguageTool server URL, the allowed internal hosts, "Test connection", "Save" and the 412 dialog, and the hint that chapter text, entity descriptions and free-text properties are sent to this server.

Trace: REQ-080 AC3 AC6, owner decisions 2026-12-07 and 2026-12-10

#### Scenario: Section

- **WHEN** Kurt opens the system settings
- **THEN** the section "Spell checking" shows the URL, the allowed hosts, "Test connection" and the hint that chapter text, descriptions and free-text properties are sent to the server

#### Scenario: Test result

- **WHEN** Kurt tests an unsaved URL whose host does not answer
- **THEN** the section shows the reason `unreachable` or `timeout` as text, and nothing is stored
