## ADDED Requirements

### Requirement: Offline key

`GET /me/offline-key` SHALL return to a logged-in person holding `entity:write` the key that encrypts their offline changes on the device: 32 bytes derived from the current key-encryption key and the person ID, with its key ID; with the `keyId` of a former key-encryption key still configured, that one. Others SHALL get 403, a request without a session 401. The response SHALL NOT be cached.

Trace: US-164 AC5, AC6, AC9, REQ-203, REQ-188, design D3

#### Scenario: Same key after a new login

- **WHEN** Franz gets the offline key, logs out, logs in again and gets it again
- **THEN** both responses hold the same key and key ID, with `Cache-Control: no-store`

#### Scenario: Different persons

- **WHEN** Franz and Kurt get their offline keys
- **THEN** the keys differ

#### Scenario: Key rotation

- **GIVEN** the key-encryption key was rotated and the former one is still configured
- **WHEN** Franz asks for the offline key with the former key ID, and then with a key ID that is not configured
- **THEN** the first response holds the key derived from the former key-encryption key, and the second is 404

#### Scenario: Format of the key ID

- **WHEN** Franz asks for the offline key with a key ID of 16 hex digits that is configured, of 15 digits, of 17 digits and of 16 characters with one that is not a hex digit
- **THEN** the first response holds the key, and the other three are 400

#### Scenario: Not for others

- **WHEN** Anna, without `entity:write`, a service account and the local system admin account ask for an offline key
- **THEN** each response is 403

#### Scenario: Without login

- **WHEN** a request without a session asks for an offline key
- **THEN** the response is 401

#### Scenario: Without key-encryption key

- **WHEN** no key-encryption key is configured and Franz asks for the offline key
- **THEN** the response is 503, and his canvas keeps changes made offline in memory only

## MODIFIED Requirements

### Requirement: Display of presence

The diagram page SHALL list the participants, named for assistive technology, own first, and SHALL show the session state ("Live", "Reconnecting…", an editor's offline state or why it ended) in a status region. Pointers and selection outlines SHALL be hidden from assistive technology and not block canvas input. Participant colours SHALL reach 3:1 against the canvas, labels 4.5:1, light and dark.

Trace: US-161 AC1, AC2, US-164 AC1, REQ-130

#### Scenario: More than five participants

- **WHEN** Kurt is in a diagram with six other participants
- **THEN** he sees himself first marked "(you)", five avatars in total, and "+2", which lists all names

#### Scenario: Access withdrawn

- **WHEN** Michael's connection is closed with `access-withdrawn`
- **THEN** his page shows "Access to this diagram was withdrawn." and does not reconnect

#### Scenario: Offline state of an editor and of a reader

- **WHEN** Franz, who may edit, and Anna, who may only read, lose their connections
- **THEN** Franz's status region shows "Offline" until he changes something, and Anna's shows "Reconnecting…"
