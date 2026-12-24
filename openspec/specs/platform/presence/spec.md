# platform/presence Specification

## Purpose

Persons who have the same object open outside diagrams see each other and the field somebody edits, without any content being sent or stored.

## Requirements

### Requirement: Participants of an object

The system SHALL show every person who has the same entity, catalog or dashboard open, or the same entity in the state of the same solution (its details or the dialog "Modify entity"), to the others, in the client and the web portal, with display name and a colour that stays the same while the person is present. A person with several connections SHALL appear once.

Trace: US-168 AC1, AC2, REQ-197, design D1, D8

#### Scenario: Two persons in a catalog

- **GIVEN** Kurt has the catalog "Application landscape" open
- **WHEN** Franz opens it
- **THEN** both see each other with name and different colours

#### Scenario: Client and portal

- **GIVEN** Anna has "SAP ERP" open in the web portal
- **WHEN** Kurt opens the details of "SAP ERP" in the client
- **THEN** both see each other

#### Scenario: Several tabs

- **WHEN** Kurt has the same dashboard open in two tabs and Franz opens it
- **THEN** Franz sees Kurt once, in one colour

#### Scenario: Alone

- **WHEN** nobody else has the object open
- **THEN** no participant list is shown

### Requirement: Edited field

The system SHALL mark the field a person edits in the dialog "Modify entity" for the others who edit the same entity in the same solution, with name and colour. It SHALL NOT send what the person types. It SHALL NOT tell a participant about a property that participant may not read.

Trace: US-168 AC3, AC8, REQ-197 AC2, REQ-203 AC3, design D3

#### Scenario: Focus in a field

- **WHEN** Franz places the cursor in "Description"
- **THEN** Kurt sees the field marked with Franz's name, and the marker goes when Franz leaves the field

#### Scenario: Hidden property

- **GIVEN** Franz may not read "Cost"
- **WHEN** Kurt places the cursor in "Cost"
- **THEN** Franz's connection receives nothing about it, also when Franz joins later

#### Scenario: Focus outside the dialog

- **WHEN** a client sends a field marker in the presence of a catalog, or names a field that is neither name, description nor a property
- **THEN** the message is ignored as invalid and relayed to nobody

### Requirement: Access to presence

Joining SHALL need a valid session, an allowed `Origin` and the permission to read this object by the rules of its reads in the client or the web portal. An object that does not exist, a deleted entity and an object that may not be read SHALL be refused alike with 404. A service account SHALL be refused with 403.

Trace: US-168 AC7, REQ-203 AC1, AC6, REQ-187, design D1, D2

#### Scenario: Personal catalog

- **WHEN** Franz tries to join the presence of Kurt's personal catalog
- **THEN** the answer is 404, as for an unknown catalog

#### Scenario: Portal reader in a shared catalog

- **GIVEN** Anna holds only `portal:read`
- **WHEN** she joins the presence of the shared catalog "Application landscape"
- **THEN** she joins, and joining Kurt's personal catalog or the presence of an entity in a solution is refused

#### Scenario: Foreign origin

- **WHEN** a page of another origin opens the connection with a valid session cookie
- **THEN** the handshake is refused with 403

### Requirement: Leaving

A person who closes the object, loses the connection, the session or the permission SHALL disappear for the others within 5 seconds. A person whose object is out of view, in a hidden browser tab or in a tab of the work area in the background, SHALL leave after 60 seconds and be present again when it comes into view.

Trace: US-168 AC7, REQ-197 AC3, REQ-203 AC4, design D2, US-173 AC3, design D7 of us-173-work-area-tabs

#### Scenario: Permission withdrawn

- **GIVEN** Franz and Kurt have the same entity open
- **WHEN** Franz loses the read permission
- **THEN** his connection ends and Kurt no longer sees him within 5 seconds

#### Scenario: Tab in the background

- **GIVEN** Kurt and Franz have the same catalog open
- **WHEN** Kurt works in another tab of the work area for 60 seconds, and then returns to the catalog
- **THEN** Franz no longer sees Kurt after the 60 seconds, and sees him again after the return

### Requirement: Limits of presence

An object SHALL have at most 50 connections and an instance at most the configured number, 1,000 by default. A view whose connection is refused or lost SHALL stay usable without presence. Presence and focus SHALL NOT be stored or audited, and an open connection SHALL NOT count as activity of the session.

Trace: US-168 AC8, REQ-197 AC4, REQ-165, REQ-202, design D3

#### Scenario: Full object

- **GIVEN** 50 connections to an entity
- **WHEN** another person opens it
- **THEN** the view opens without a participant list, and the 50 others are not affected

#### Scenario: Idle person

- **GIVEN** a person leaves an entity open without any input
- **WHEN** the idle timeout is reached
- **THEN** the session ends as without presence
