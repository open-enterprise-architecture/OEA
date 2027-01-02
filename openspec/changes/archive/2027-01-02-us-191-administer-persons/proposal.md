# US-191 Administer persons and their access

## Why

Creating a person, binding an identity, resetting a password or ending the access of someone who leaves is possible only through the API. Operators of small organizations need a page for it (REQ-245, owner decision 2027-01-02).

## What Changes

- The page "Persons" (SCR-075) gets "New person", and every name opens the page of the person.
- New page of a person (SCR-076): account and status, identities, password and second factors, link to a person element.
- New read operation for what the access of a person consists of, so that the page offers only what is possible and says beforehand what a change ends.
- New search of the person elements an account can be linked to, without `audit:read`.
- Plan: the settings of the server move into the interface (new US-195 and REQ-246, owner decision 2027-01-02).

## Capabilities

### New Capabilities

- `identity/person-administration`: the pages for persons and their access, and the operations that serve them

### Modified Capabilities

- `identity/personal-data-export`: the list on the page "Persons" leads to the page of a person

## Impact

- Contract: `getPersonAccess`, `listPersonLinkCandidates`
- Backend: `app/access`, `core/access`; no change of the schema
- Frontend: `features/access`, router, texts
- Documentation: US-191, US-194, US-195, REQ-245, REQ-246, UC-03, UC-23, screens, sprint plan, manual
