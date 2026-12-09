## ADDED Requirements

### Requirement: Mention setting of a metatype

Each element metatype SHALL have the setting "Mentionable before go-live" (`mentionableBeforeGoLive`), off by default and not inherited. `metamodel:write` SHALL set it with `If-Match` for any scope; a connection metatype SHALL answer 422. A change SHALL raise the version and be audited with before and after. A package SHALL set it at the first import; a re-import SHALL keep it.

Trace: US-073, REQ-070, owner decision 2026-12-07

#### Scenario: Turn the setting on

- **WHEN** a metamodel administrator turns the setting on for "Logical Application"
- **THEN** the metatype shows `mentionableBeforeGoLive` true and a version raised by 1, and the change is audited as `metamodel.metatype-mention-before-go-live-changed`

#### Scenario: Default off and not inherited

- **GIVEN** the setting of "Logical Application" is on
- **WHEN** a metamodel administrator creates the subtype "Logical Service"
- **THEN** its setting is off

#### Scenario: Connection metatype

- **WHEN** the setting is turned on for the connection metatype "Data Flow"
- **THEN** the request answers 422 naming `mentionableBeforeGoLive` and nothing changes

#### Scenario: Without permission or stale version

- **WHEN** a person without `metamodel:write`, or with an outdated `If-Match`, sets the setting
- **THEN** the request answers 403 or 412 and the setting is unchanged

#### Scenario: Shipped by a package

- **GIVEN** a package ships "Logical Application" with the setting on
- **WHEN** it is imported, the administrator turns the setting off, and the package is imported again
- **THEN** the setting is on after the first import and stays off after the re-import
