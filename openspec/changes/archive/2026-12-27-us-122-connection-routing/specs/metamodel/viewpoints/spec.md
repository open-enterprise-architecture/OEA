# Delta: metamodel/viewpoints

## ADDED Requirements

### Requirement: Default course of connections per viewpoint

A viewpoint SHALL store `defaultRouting`, the course of new connections: `orthogonal` (right-angled), `straight` or `curved`. A write SHALL replace it like the other fields; an omitted value stores `orthogonal`. The package section `viewpoints` SHALL carry it. SCR-031 SHALL show it as "Course of new connections". It SHALL change no existing edge.

Trace: US-122 AC4, REQ-122 AC4

#### Scenario: Default stored

- **WHEN** Kurt sets "Curved" for "Cloud Security View"
- **THEN** the viewpoint returns `defaultRouting` `curved` with a new version, and `viewpoint.updated` names `defaultRouting`

#### Scenario: Default used

- **GIVEN** the viewpoint of "Order to Cash" stores "Curved"
- **WHEN** Anna draws a connection
- **THEN** the view returns the viewpoint with `defaultRouting` `curved`, the new line is curved, and the lines drawn before keep their course

#### Scenario: No choice made

- **WHEN** Kurt creates a viewpoint without `defaultRouting`
- **THEN** the viewpoint returns `defaultRouting` `orthogonal`, and SCR-031 shows "Right-angled" preselected

#### Scenario: Unknown value

- **WHEN** an API call writes `defaultRouting` "zigzag"
- **THEN** the response is 400, and nothing changes

#### Scenario: Package

- **WHEN** a package with `defaultRouting` `straight` in a viewpoint is imported, one without the field, and one with "zigzag"
- **THEN** the first viewpoint returns `straight`, the second `orthogonal`, and the third package is refused without a change
