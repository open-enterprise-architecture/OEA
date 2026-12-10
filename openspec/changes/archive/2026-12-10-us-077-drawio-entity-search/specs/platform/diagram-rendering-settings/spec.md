## ADDED Requirements

### Requirement: Draw.io entity search setting

`settings:manage` SHALL switch "Entity search in Draw.io labels" (`drawioEntitySearch`, default off) with `If-Match`, audited with old and new value, only with a Draw.io editor URL. On, the editor URL SHALL load the OEA plugin without `offline=1`; off, it SHALL stay unchanged. The Draw.io connection test SHALL then also wait for the plugin and report `plugin-missing`.

Trace: US-077, REQ-078 AC8 AC10, owner decisions 2026-12-07

#### Scenario: Switch on

- **WHEN** Kurt, holding `settings:manage`, switches the entity search on with a Draw.io editor URL and the current version
- **THEN** the setting is stored with the next version and audited with the old and new value

#### Scenario: Without editor URL

- **WHEN** Kurt switches it on while no Draw.io editor URL is set
- **THEN** the request answers 422 naming `drawioEntitySearch` and nothing changes

#### Scenario: Default

- **WHEN** the settings of a new installation are read
- **THEN** `drawioEntitySearch` is false and the editor URL holds `offline=1` and no `p`

#### Scenario: Plugin test

- **WHEN** Kurt tests the Draw.io editor URL with the setting on, once with the plugin mounted and once without
- **THEN** the first reports success, and the second `plugin-missing`
