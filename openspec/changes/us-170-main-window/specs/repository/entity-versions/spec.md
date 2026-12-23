# Spec Delta

## MODIFIED Requirements

### Requirement: Diff and state on the page "Change history"

On the page SCR-026, clicking a version SHALL select it, show its complete state in the left column and expand its diff. A removed or old value SHALL be shown in red and struck through, a new value in green, and a restricted field with the badge "Restricted" and no values. The state SHALL list all fields of the version; an empty property SHALL be shown as "—".

Trace: US-099 AC1, AC2, US-100 AC1, REQ-099, REQ-100, US-170 AC9, change us-170-main-window design D6

#### Scenario: Expand a version

- **WHEN** the reader clicks version 5, which changed `Owner` from `Kurt` to `Michael`
- **THEN** the entry shows "Owner", `Kurt` in red and struck through, and `Michael` in green

#### Scenario: Show the complete state

- **WHEN** the reader clicks version 4
- **THEN** the left column lists all fields of version 4, and `Owner` without value is shown as "—"

#### Scenario: Group entry

- **WHEN** the reader clicks an entry of a diagram session with versions 7 and 8
- **THEN** it expands to both versions, and the left column shows the state of version 8

### Requirement: Compare mode on the page "Change history"

The page SCR-026 SHALL offer "Compare". In this mode the reader SHALL select two versions; the page SHALL then show the comparison of the earlier with the later one in the left column, and selecting a third version SHALL replace the version selected first. Leaving the mode SHALL show the state of the selected version again.

Trace: US-099 AC3, REQ-099, owner decision 2026-11-14, US-170 AC9, change us-170-main-window design D6

#### Scenario: Compare two versions on the page

- **WHEN** the reader chooses "Compare" and selects versions 7 and 2
- **THEN** the left column shows the comparison from version 2 to version 7

#### Scenario: Leave the mode

- **GIVEN** version 5 is selected and the comparison from version 2 to version 7 is shown
- **WHEN** the reader leaves the compare mode
- **THEN** the left column shows the state of version 5 again
