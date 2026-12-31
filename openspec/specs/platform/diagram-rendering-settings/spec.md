# platform/diagram-rendering-settings Specification

## Purpose

Defines how an administrator configures the PlantUML server and the Draw.io editor of the instance, how both are tested, how the server reaches the PlantUML server under outbound request controls, and the section "Diagram rendering" of the system settings.

## Requirements

### Requirement: Diagram rendering settings

`settings:manage` SHALL read and set the PlantUML server URL, up to 20 allowed internal hosts and the Draw.io editor URL with `If-Match`, audited with the old and new values. A URL SHALL have at most 2000 characters; empty means not configured. Neither URL SHALL be preconfigured.

Trace: REQ-068, REQ-078 AC8, REQ-178 AC4, owner decisions Q9 and 2026-12-05

#### Scenario: Configure both

- **WHEN** Kurt, holding `settings:manage`, sets `https://plantuml.example.org` and `https://drawio.example.org` with the current version
- **THEN** the settings are stored with the next version, and the change is audited with the old and the new URLs

#### Scenario: Default

- **WHEN** the settings of a new instance are read
- **THEN** neither a PlantUML server nor a Draw.io editor is configured, and the list of allowed hosts is empty

#### Scenario: Stale version

- **WHEN** Kurt saves with a version that another administrator has replaced, or without `If-Match`
- **THEN** the save is rejected with 412 or 428, and nothing is stored or audited

#### Scenario: URL length

- **WHEN** Kurt saves a URL of 2000 characters and one of 2001 characters
- **THEN** the first is stored, and the second is rejected with 400

#### Scenario: Without permission

- **WHEN** a person without `settings:manage` reads or changes the settings
- **THEN** the request is rejected with 403

### Requirement: PlantUML server URL rules

The PlantUML server URL SHALL be an absolute HTTPS URL, or HTTP when its host is an allowed host, without user info, query or fragment. An allowed host SHALL be a hostname or IP literal of 1–253 characters, without scheme, port or path. A violation SHALL be rejected with 422 naming the field.

Trace: REQ-178 AC4, owner decision 2026-12-05

#### Scenario: Plain HTTP

- **WHEN** Kurt sets `http://plantuml:8080` without allowing `plantuml`, and then with `plantuml` allowed
- **THEN** the first is rejected with 422 naming the URL, and the second is stored

#### Scenario: User info

- **WHEN** Kurt sets `https://user:secret@plantuml.example.org`
- **THEN** it is rejected with 422 naming the URL

#### Scenario: Allowed hosts limit

- **WHEN** Kurt saves 20 allowed hosts, and then 21
- **THEN** the first is stored, and the second is rejected with 400

### Requirement: Draw.io editor URL rules

The Draw.io editor URL SHALL be an origin: a scheme, a host and an optional port, without path, query, fragment or user info. The scheme SHALL be HTTPS, or HTTP with a loopback host. A violation SHALL be rejected with 422 naming the field.

Trace: REQ-078 AC10, REQ-180 AC3, owner decision 2026-12-05

#### Scenario: Valid origins

- **WHEN** Kurt sets `https://drawio.example.org`, or `http://localhost:8081`
- **THEN** it is stored

#### Scenario: Invalid origins

- **WHEN** Kurt sets `http://drawio.example.org`, `https://drawio.example.org/edit` or `https://user@drawio.example.org`
- **THEN** it is rejected with 422 naming the Draw.io editor URL

### Requirement: Outbound request controls

Every request to the PlantUML server SHALL resolve the host once at request time, connect only to the checked addresses, and be refused for loopback, link-local, private, unique-local, CGNAT and cloud metadata addresses unless the host is allowed. It SHALL NOT follow redirects, SHALL time out after 10 s and SHALL accept only an SVG of at most 2 MB.

Trace: REQ-178 AC1 AC2 AC3 AC4

#### Scenario: Metadata address

- **WHEN** the URL `https://169.254.169.254/` is configured, or a host that resolves to `10.0.0.5` at request time
- **THEN** no request is sent, and the rendering fails with `address-not-allowed`

#### Scenario: Redirect

- **WHEN** the server answers with a redirect to `http://10.0.0.5/`
- **THEN** the redirect is not followed, and the rendering fails with `invalid-response`

#### Scenario: Allowed internal host

- **WHEN** `plantuml` resolves to `10.0.0.7` and is allowed
- **THEN** the request is sent, while other private addresses stay refused

#### Scenario: Response size

- **WHEN** the server answers with an SVG of 2 MB, and then with one of 2 MB and 1 byte
- **THEN** the first is returned, and the second fails with `invalid-response`

### Requirement: Connection tests

`settings:manage` SHALL test the PlantUML server URL, also unsaved, in the backend with a fixed diagram under the outbound controls. The client SHALL test the saved Draw.io editor URL by waiting up to 10 s for the editor's `init` message. Each test SHALL report success or one reason of `address-not-allowed`, `unreachable`, `timeout`, `invalid-response` or `not-https`, and never the server's response.

Trace: REQ-178, REQ-078 AC10, owner decision 2026-12-05

#### Scenario: Successful PlantUML test

- **WHEN** Kurt tests a reachable PlantUML server
- **THEN** the test reports success

#### Scenario: Failed PlantUML test

- **WHEN** Kurt tests a host that does not answer
- **THEN** the test reports `unreachable` or `timeout`, without the server's response

#### Scenario: Draw.io test

- **WHEN** Kurt tests the saved Draw.io editor URL, once with a running editor and once with a host that sends no `init` within 10 s
- **THEN** the first reports success, and the second `timeout`

### Requirement: Section "Diagram rendering"

SCR-038 "System settings" SHALL show the section "Diagram rendering" to holders of `settings:manage`, with the PlantUML server URL, the allowed internal hosts, the Draw.io editor URL, a "Test connection" for each URL, "Save" and the 412 dialog. The Draw.io test SHALL be disabled while its field holds an unsaved change.

Trace: REQ-178, owner decision 2026-12-05

#### Scenario: Section

- **WHEN** Kurt opens the system settings
- **THEN** the section "Diagram rendering" shows both URLs, the allowed hosts and a "Test connection" for each URL

#### Scenario: Not in the menu

- **WHEN** a person without `settings:manage` opens the admin menu
- **THEN** "System settings" is not listed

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
