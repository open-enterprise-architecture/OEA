# diagram/collaboration-session Delta

## MODIFIED Requirements

### Requirement: Offline key

`GET /me/offline-key` SHALL return to a logged-in person holding `entity:write` or `solution:write` the key for their offline changes: 32 bytes derived from the current key-encryption key and the person ID, with its key ID; with the `keyId` of a former key still configured, that one. Others SHALL get 403, a request without a session 401. The response SHALL NOT be cached.

Trace: US-164 AC5, AC6, AC9, US-169 AC8, REQ-203, REQ-188

#### Scenario: Same key after a new login

- **WHEN** Franz gets the offline key, logs out, logs in again and gets it again
- **THEN** both responses hold the same key and key ID, with `Cache-Control: no-store`

#### Scenario: Different persons

- **WHEN** Franz and Kurt get their offline keys
- **THEN** the keys differ

#### Scenario: Only solution:write

- **GIVEN** a role grants Michael `solution:write` and not `entity:write`
- **WHEN** he asks for the offline key
- **THEN** the response holds his key

#### Scenario: Key rotation

- **GIVEN** the key-encryption key was rotated and the former one is still configured
- **WHEN** Franz asks for the offline key with the former key ID, and then with a key ID that is not configured
- **THEN** the first response holds the key derived from the former key-encryption key, and the second is 404

#### Scenario: Format of the key ID

- **WHEN** Franz asks for the offline key with a key ID of 16 hex digits that is configured, of 15 digits, of 17 digits and of 16 characters with one that is not a hex digit
- **THEN** the first response holds the key, and the other three are 400

#### Scenario: Not for others

- **WHEN** Anna, without `entity:write` and `solution:write`, a service account and the local system admin account ask for an offline key
- **THEN** each response is 403

#### Scenario: Without login

- **WHEN** a request without a session asks for an offline key
- **THEN** the response is 401

#### Scenario: Without key-encryption key

- **WHEN** no key-encryption key is configured and Franz asks for the offline key
- **THEN** the response is 503, and his canvas keeps changes made offline in memory only
