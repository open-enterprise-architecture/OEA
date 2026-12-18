## MODIFIED Requirements

### Requirement: Collapsed sub-processes

A shape of a sub-process SHALL be collapsed and expanded per diagram (`collapsed`, saved with the layout): collapsed, it SHALL be drawn at 90 × 60 pt with the "+" marker, its nested shapes and the edges and hierarchy lines touching them SHALL be hidden, and its stored size and the repository SHALL be unchanged. `collapsed` on a shape that is not a sub-process SHALL be rejected with 422.

Trace: US-074, REQ-076 AC8, owner decision 2026-11-27, US-162

#### Scenario: Collapse

- **GIVEN** the sub-process "Check credit" holds two tasks joined by a sequence flow
- **WHEN** Anna collapses "Check credit" and saves
- **THEN** it is drawn at 90 × 60 pt with "+", its tasks and their flow are hidden, the view returns it with `collapsed` true and its expanded size, and the tasks keep the parent "Check credit"

#### Scenario: Expand

- **GIVEN** "Check credit" is collapsed
- **WHEN** Anna expands it
- **THEN** it has its expanded size again, and its tasks and their flow are shown

#### Scenario: Collapsed in another diagram only

- **GIVEN** "Check credit" is shown in two diagrams
- **WHEN** Anna collapses it in one of them
- **THEN** it stays expanded in the other

#### Scenario: Flag on another type

- **WHEN** an API call saves a task shape with `collapsed` true
- **THEN** the response is 422 naming the shape's `collapsed`, and nothing changes

#### Scenario: Collapsed in a lane

- **GIVEN** the sub-process "Check credit" of 270 × 150 pt in the lane "Sales"
- **WHEN** Anna collapses "Check credit" and makes "Sales" lower
- **THEN** "Sales" stays as high as the expanded "Check credit" requires, and the save is accepted

#### Scenario: Collapse audited

- **WHEN** Anna collapses "Check credit" without other changes
- **THEN** `diagram.operation-applied` is audited once for the `collapsed` of its shape

#### Scenario: Flow to a hidden shape

- **GIVEN** a sequence flow from a task outside "Check credit" to a task inside it
- **WHEN** Anna collapses "Check credit"
- **THEN** the flow is hidden and kept, and it is shown again after expanding
