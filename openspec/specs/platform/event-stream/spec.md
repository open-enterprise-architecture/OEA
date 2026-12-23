# platform/event-stream Specification

## Purpose

The event stream tells open clients that something they may read was changed, invalidates their caches and signals the end of a session or a change of access, without carrying content.

## Requirements

### Requirement: Stream of change hints

The system SHALL offer persons and the local system admin account with a session cookie an event stream that announces committed changes of entities, connections, catalogs and dashboards, collected for 500 ms into one event. A change that was rejected or rolled back SHALL NOT be announced. More than 200 identifiers of a kind SHALL be replaced by the mark that anything may have changed.

Trace: US-167 AC1, AC2, REQ-198, REQ-202 AC3, design D1, D2, D3

#### Scenario: Entity changed

- **WHEN** Kurt changes "SAP ERP" while Franz has a stream open
- **THEN** Franz's stream announces the entity and its entity type within 2 seconds

#### Scenario: Connection changed

- **WHEN** Kurt connects "SAP ERP" to "Billing"
- **THEN** the stream announces the connection and both entities

#### Scenario: Rejected change

- **WHEN** a change of "SAP ERP" is rejected or rolled back
- **THEN** no stream announces it

#### Scenario: Large import

- **WHEN** one import changes 200 entities, and another one 201
- **THEN** the first event lists 200 entities, and the second one says that anything may have changed

#### Scenario: Service account

- **WHEN** a service account opens the stream
- **THEN** it is refused with 403

### Requirement: Cache invalidation

The stream SHALL send `metamodel_updated` after a committed change of the metamodel and `i18n_invalidated` with the locale after committed label changes.

Trace: US-167, ADR-025, design D2

#### Scenario: Labels changed

- **WHEN** an administrator saves German labels
- **THEN** every stream sends `i18n_invalidated` for `de`

### Requirement: Hints reveal no content

An event SHALL carry identifiers only, never a name, a value, a property or an author. Entities and shared catalogs and dashboards SHALL be announced only to those who may read entities in the client or the portal, a personal catalog only to its owner, and a personal dashboard only to its owner and to those who may see the personal dashboards of others.

Trace: US-167 AC7, REQ-203 AC3, design D2

#### Scenario: Hidden property

- **GIVEN** the property "Cost" is hidden from Anna
- **WHEN** Kurt changes "Cost" of "SAP ERP"
- **THEN** Anna's stream contains neither the value nor the property

#### Scenario: Personal dashboard

- **GIVEN** Anna may not see the personal dashboards of others
- **WHEN** Kurt changes or deletes his personal dashboard
- **THEN** Kurt's streams announce it, and Anna's stream does not

### Requirement: End of access

The stream SHALL send `session_ended` and close within 5 seconds after its session ended, and SHALL send `access_changed` and apply the new permissions within 5 seconds after the permissions of the person or the property visibility changed. An open stream SHALL NOT count as activity of the session.

Trace: US-167 AC9, REQ-164, REQ-165, REQ-203 AC4, design D2, D4, D5

#### Scenario: Logout elsewhere

- **WHEN** Franz's session is revoked
- **THEN** his stream sends `session_ended` and closes within 5 seconds

#### Scenario: Permission withdrawn

- **WHEN** Franz loses the permission to read entities
- **THEN** his stream sends `access_changed` and announces no further entity

### Requirement: Limits of the stream

The system SHALL accept at most 10 streams per session (429) and at most a configured number per instance, 1,000 by default (503). It SHALL close a stream that does not take an event within 2 seconds, without delaying other streams or the change. It SHALL refuse a foreign origin, and the operator SHALL be able to turn the stream off (404).

Trace: US-167, REQ-186, REQ-202, REQ-203 AC6, design D1, D4

#### Scenario: Streams of one session

- **WHEN** a session with 9 open streams opens a 10th and then an 11th
- **THEN** the 10th is accepted, and the 11th is refused with 429

#### Scenario: Foreign origin

- **WHEN** a request with the session cookie and the `Origin` of another site opens the stream
- **THEN** it is refused with 403

#### Scenario: Turned off

- **GIVEN** the operator turned the stream off
- **WHEN** a client opens it
- **THEN** it gets 404, and the views work without live updates

### Requirement: Hints for solutions

The event stream SHALL name, to holders of `entity:read` and with identifiers only, every solution whose deltas, documents, open issues or status a committed write changed, the solutions of a plateau that went live, and the other active solutions whose conflicts change because a delta of the same entity changed. More than 200 solutions SHALL be replaced by the mark that anything may have changed.

Trace: US-168 AC9, REQ-198, REQ-203, design D5

#### Scenario: Delta captured

- **WHEN** Kurt captures a delta in a solution
- **THEN** the streams of readers name the solution, without the entity, a name or a value of the delta

#### Scenario: Conflicting solution

- **GIVEN** "CRM migration" and "Sales portal" are active and "CRM migration" holds a delta of "SAP ERP"
- **WHEN** Kurt captures a delta of "SAP ERP" in "Sales portal"
- **THEN** the streams name both solutions

#### Scenario: Rolled back

- **WHEN** the capture of a delta is rejected or rolled back
- **THEN** no stream names the solution

#### Scenario: Many solutions

- **WHEN** one write names 200 solutions, and another one 201
- **THEN** the first event lists 200 solutions, and the second one says that anything may have changed

#### Scenario: Portal reader

- **WHEN** a delta changes and a person holds only `portal:read`
- **THEN** the person's stream does not name the solution
