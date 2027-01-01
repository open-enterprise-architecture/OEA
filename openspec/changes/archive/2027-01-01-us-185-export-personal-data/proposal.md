# US-185 Export the personal data of a person

## Why

A person can ask which data OEA stores about them (GDPR Art. 15 and 20, Swiss FADP). So far this takes database queries over about 60 tables that refer to persons. REQ-189 AC1 asks for a file in a machine-readable format.

## What Changes

- New operations: export for an account, for a person that exists only in the architecture, and for the own account; search of persons without an account.
- One complete JSON file with the account, credentials without secrets, roles, sessions, notifications, audit events, the person in the architecture, own notes and comments, and every reference.
- New page "Persons" (SCR-075) in the menu "Administration" with the accounts and the persons without an account, and the export. Creating accounts, status and roles stay with the API (owner decision 2027-01-01).
- "Export my data" in the profile (SCR-005).
- New audit event `person.data-exported`.

## Capabilities

### New Capabilities

- `identity/personal-data-export`: export of the personal data of a person, and the page "Persons"

## Impact

- Contract: `exportPersonalData`, `exportOwnPersonalData`, `listPersonElements`, `exportPersonElementData`
- Backend: `app/personaldata`, `core/personaldata`, rate limit `personal-data-export`; no change of the schema
- Frontend: page "Persons", profile, menu
- Documentation: US-185, REQ-189, UC-23, screens, audit events, manual
