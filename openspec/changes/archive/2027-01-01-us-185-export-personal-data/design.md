# Design: US-185 Export the personal data of a person

## Context

About 60 tables refer to `persons`, the audit log by key only (ADR-033). A person can also be an element of the person metatype, linked to an account or not. There is no page for persons; accounts are managed through the API.

Owner decisions 2027-01-01: the export needs `person:manage` and `audit:read`; the own export needs no permission; persons without an account are covered; a lean page "Persons" carries the export; own notes and comments are in the file with their text, edited chapters and entities only as references; a value the exporting person may not read is marked as restricted.

## Decisions

### D1: Operations

| Operation | Access |
|---|---|
| `GET /admin/persons/{personId}/personal-data` | `person:manage` and `audit:read` |
| `GET /me/personal-data` | every person; 403 for the local system admin account and service accounts, which are no persons |
| `GET /admin/person-elements?q=` | `person:manage` and `audit:read`; up to 50 elements of the person metatype without an account, deleted ones included |
| `GET /admin/person-elements/{entityId}/personal-data` | `person:manage` and `audit:read` |

An unknown ID, a service account and an entity that is no person answer 404. The status of the account does not matter. `listPersons` serves the list of accounts.

### D2: The file

JSON with English keys, `format: oea-personal-data`, `formatVersion: 1`. Fields without a value are left out.

| Section | Content |
|---|---|
| `account` | every field of the account except the WebAuthn handle |
| `identities`, `credentials` | bindings; kind, label, status and times of passwords, passkeys and apps |
| `roleAssignments`, `approvalRequests` | all, ended ones included |
| `sessions` | times, client, IP address, user agent, groups and roles from the IdP |
| `notifications` | kind, times, role |
| `auditEvents` | events the person caused, with details and IP address, without changed values |
| `auditEventsAboutPerson` | events others caused on the account, without IP address |
| `architecture` | the element with values, history, documentation, connections, references, diagrams and changes of solutions |
| `texts` | own sticky notes and comments with text, mentions without the text of the other |
| `references` | every other row that names the person: kind, ID, name, relation, time |

`architecture` and the sections of the account are missing where there is no element or no account.

### D3: Completeness

`references` is filled from a list of pairs of table and column. A test reads every foreign key to `persons` from the database and fails if a column is neither in the list, nor in a section, nor in the list of exclusions with a reason. A new table therefore cannot be forgotten.

| Excluded | Reason |
|---|---|
| `login_transactions`, `webauthn_challenges` | live for minutes during a login |
| `documentation_text_updates` | unreadable intermediate state while writing, dropped afterwards; the saved versions are in |
| `diagram_operations` | covered by the versions of the diagram |
| `entity_system_field_history`, `entity_property_value_history` | covered by the version of the entity |
| `machine_credentials.person_id` | service accounts only |

Failed logins with an unknown identifier are stored as a keyed HMAC and cannot be attributed.

### D4: Nothing about others

Another person is `person-<id>`, the exported one `self`, the local account `system-admin`. An element of the person metatype other than the exported one is `person-element-<id>`; the name of a connection to such an element is left out. The payload of notifications holds names and is reduced to known fields. Free text (notes, comments, reasons, documentation) is not changed; the file says in `notes` that it can name others.

### D5: Restricted values

`PropertyAccess` decides per value, as elsewhere, for current values, history, connections, references and proposed values. A withheld value is `{"property": …, "restricted": true}`. A value readable only through an override role is audited as `property-override-access` with the channel `personal-data`.

### D6: Size and time

The file is never cut, since it has to be complete. All rows come from one state of the database (read-only, repeatable read) and are read with a cursor. They are written compressed into memory and sent decompressed: audit events shrink to a fraction, and an error is known before the first byte. At most 2 exports are built at the same time and 10 per principal and minute, else 429; above 50 seconds 503 without a file.

### D7: Audit

`person.data-exported` is written before the file is sent, in its own transaction; without it there is no file. It has the person or the element as target and `own` as detail. It also stands for the reading of the audit log; no `audit.read` is written. An export that fails is not audited as done.

### D8: Page

"Persons" (`/admin/persons`, `person:manage`) lists the human accounts with name, e-mail address and status and filters them in the browser; at most 100 rows are shown at once, the filter finds the others. A second section searches persons without an account from two characters on. "Export data" is offered with `audit:read` in addition; without it the page says what is missing. The button and its messages are shared with the profile.

## Assumptions

- A new person proposed in a solution that is not live yet is not found by the search. The element exists from the go-live on.
- The export of a person without an account contains no `references`: an element does not act.
