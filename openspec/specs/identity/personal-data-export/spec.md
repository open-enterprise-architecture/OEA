# identity/personal-data-export Specification

## Purpose

The export of everything OEA stores about a person as one file, for a request for access under the GDPR or the Swiss FADP: what it contains, what it leaves out, who may export, and the page "Persons".

## Requirements

### Requirement: Export the data of a person

The system SHALL export the personal data of a human account, whatever its status, as one JSON file to a caller with `person:manage` and `audit:read`, else 403. An unknown ID and a service account SHALL answer 404.

Trace: US-185 AC1 AC4 AC6, REQ-189 AC1

#### Scenario: Active account

- **GIVEN** Erika has sessions, role assignments and audit events as actor
- **WHEN** Max exports her data
- **THEN** he receives one JSON file with her account, credentials, roles, sessions, audit events and references

#### Scenario: Ended access

- **GIVEN** Erika is offboarded
- **WHEN** Max exports her data
- **THEN** the file has the same sections as before

#### Scenario: One permission missing

- **WHEN** a caller with only one of the two permissions exports the data
- **THEN** the request is rejected with 403 and no file is sent

#### Scenario: Service account

- **WHEN** Max exports the data of a service account or of an unknown ID
- **THEN** the request is rejected with 404

### Requirement: Complete content

The file SHALL contain every stored reference to the person: account, identities, credentials by kind and time, role assignments, approval requests, sessions, notifications, audit events caused by or concerning the person, the linked element, own notes and comments with their text, and for everything else kind, name, relation and time. It SHALL NOT be cut.

Trace: US-185 AC1, REQ-189 AC1, owner decision 2027-01-01

#### Scenario: References

- **GIVEN** Erika created a catalog and edited a chapter
- **WHEN** her data is exported
- **THEN** the file names the catalog with "created" and the chapter with "edited", each with its time, without the text of the chapter

#### Scenario: Own comment

- **GIVEN** Erika wrote a comment and deleted another
- **WHEN** her data is exported
- **THEN** the file has the text of the first and only the times of the second

#### Scenario: More than one block of events

- **GIVEN** Erika caused 2,001 audit events
- **WHEN** her data is exported
- **THEN** the file contains all of them

### Requirement: No secrets and no names of others

The file SHALL NOT contain a password hash, a secret of a second factor, a key or a token. It SHALL name other persons by a pseudonym only. Free text SHALL be exported as written, and the file SHALL say that it can name others.

Trace: US-185 AC2 AC3, REQ-189

#### Scenario: Secrets

- **GIVEN** Erika has a password, an authenticator app, a passkey and a session
- **WHEN** her data is exported
- **THEN** the file names their kind and times and contains none of the stored secrets and hashes

#### Scenario: Who granted a role

- **GIVEN** Kurt granted Erika a role
- **WHEN** her data is exported
- **THEN** the file says `person-<id>` and does not contain "Kurt"

#### Scenario: Connection to another person

- **GIVEN** the element of Erika is connected to the element of Kurt
- **WHEN** her data is exported
- **THEN** the other end is a pseudonym

### Requirement: Restricted values stay restricted

A property value the exporting person may not read SHALL be replaced by a mark that it is restricted, in current values, history, connections and solutions. A value read through an override role SHALL be audited as `property-override-access`.

Trace: US-185 AC1, REQ-126, REQ-128, owner decision 2027-01-01

#### Scenario: Restricted value

- **GIVEN** the element of Erika has a value Max may not read
- **WHEN** Max exports her data
- **THEN** the file names the property as restricted without its current and earlier values

#### Scenario: Override role

- **GIVEN** Max holds an override role
- **WHEN** he exports her data
- **THEN** the file contains the value, and the override is audited

### Requirement: Persons without an account

A caller with `person:manage` and `audit:read` SHALL search the elements of the person metatype without an account, deleted ones included, by 2 to 100 characters of the name, at most 50 results, and export their data. The file SHALL contain the element and the references to it. An element that is no person SHALL answer 404.

Trace: US-185 AC8, REQ-189 AC1

#### Scenario: Person in the architecture only

- **GIVEN** "Anna Muster" exists only as an element with a connection to a role
- **WHEN** Max finds and exports her
- **THEN** the file contains the element, its values and the connection, and no account

#### Scenario: Application

- **WHEN** Max exports the ID of an application this way
- **THEN** the request is rejected with 404

#### Scenario: Length of the search

- **WHEN** Max searches with 1 and with 101 characters
- **THEN** both are rejected with 400, while 2 and 100 characters are accepted

### Requirement: Own export

Every person SHALL export their own data in the profile without a further permission. The file SHALL have the content of the export by the operator, with values under their own rights. The local system admin account and service accounts SHALL be rejected with 403.

Trace: US-185 AC7, REQ-189 AC1

#### Scenario: Without a role

- **GIVEN** Erika holds no role
- **WHEN** she exports her data in the profile
- **THEN** she receives the file with her audit events

#### Scenario: Local system admin account

- **WHEN** the local system admin account calls the own export
- **THEN** the request is rejected with 403

### Requirement: Audit and limits of the export

Every export SHALL be audited as `person.data-exported` with actor and person, without the exported content, before the file is sent. Above 10 exports per principal and minute or 2 at the same time the system SHALL answer 429, above 50 seconds 503, each without a file and without this event.

Trace: US-185 AC5, REQ-189 AC1

#### Scenario: Audited

- **WHEN** Max exports the data of Erika
- **THEN** the audit log has one event with Max as actor and Erika as object, without names and content

#### Scenario: Eleventh export in a minute

- **WHEN** Max exports 11 times within a minute
- **THEN** the tenth export is answered with a file and the eleventh with 429 and without an event

### Requirement: Page for persons

The page "Persons" SHALL list the human accounts with name, e-mail address and status to a holder of `person:manage`, with a text filter, and search persons without an account. Every name SHALL lead to the page of the person. It SHALL offer the export with `audit:read` and otherwise say what is missing.

Trace: US-185 AC1 AC6 AC8, US-191, owner decision 2027-01-01

#### Scenario: Export on the page

- **GIVEN** Max holds both permissions
- **WHEN** he filters by "eri" and chooses "Export data" at Erika
- **THEN** the file is downloaded and a message names it

#### Scenario: Without the audit permission

- **GIVEN** Kurt holds `person:manage` only
- **WHEN** he opens the page
- **THEN** he sees the accounts, no export and the hint that `audit:read` is missing
