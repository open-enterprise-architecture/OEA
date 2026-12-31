# platform/optimistic-locking Specification

## Purpose

Defines the versions of shared mutable resources outside the metamodel, the required `If-Match` on their writes with the responses 412 and 428, the accepted form of `If-Match`, the exempt own resources under `/me/`, the conflict notice on the screens, and the contract rule that enforces it.

## Requirements

### Requirement: Versions of shared resources

Every shared mutable resource SHALL carry a version that starts at 1 and grows by one with every change, also a change made as a side effect of another operation. Its reads and successful writes SHALL return the version in the body, and as `ETag` when the response represents only that resource.

Trace: #257, API-2, ADR-052, owner decision 2026-12-06

#### Scenario: Version after a change

- **WHEN** Kurt renames the plateau "Target 2027" in version 1
- **THEN** the response carries version 2 and the `ETag` `"2"`, and a read of the plateau returns the same

#### Scenario: New resource

- **WHEN** Michael captures a delta in a solution
- **THEN** the delta has version 1

### Requirement: If-Match required on writes

Every change or deletion of a shared mutable resource, and every `POST` that changes one, SHALL require `If-Match` with the version read. A different version SHALL give 412 `stale-version` with the current version, a missing header 428, and nothing SHALL change or be audited. Authorization SHALL be checked before the version.

Trace: #257, API-2, ADR-052, owner decision 2026-12-06

#### Scenario: Two architects edit the same delta

- **GIVEN** Michael and Anna have read the delta of "ERP-Core" in version 2
- **WHEN** Michael saves it with `If-Match: "2"` and then Anna saves it with `If-Match: "2"`
- **THEN** Michael's save succeeds with version 3, Anna's is rejected with 412 `stale-version`, and the delta keeps Michael's values

#### Scenario: Missing If-Match

- **WHEN** a script changes the password policy without `If-Match`
- **THEN** the request is rejected with 428, and the policy is unchanged

#### Scenario: Deleting with a stale version

- **WHEN** an administrator deletes an IdP group mapping with an `If-Match` of an older version
- **THEN** the request is rejected with 412, and the mapping still exists

#### Scenario: Go-live with a stale version

- **GIVEN** Kurt has read the plateau "Target 2027" in version 3, and Anna changed its planned date meanwhile
- **WHEN** Kurt confirms the go-live with `If-Match: "3"`
- **THEN** the request is rejected with 412, and no solution goes live

#### Scenario: Without permission

- **WHEN** a person without `catalog:manage` changes the columns of a shared catalog with a stale `If-Match`
- **THEN** the request is rejected with 403, not 412

### Requirement: Accepted If-Match values

`If-Match` SHALL be accepted only as one strong `ETag` `"<n>"` with an integer from 1 to 2147483647 without leading zero. Any other value, `*` included, SHALL give 412; an empty header SHALL give 428.

Trace: #257, ADR-052

#### Scenario: Lowest version

- **WHEN** an administrator changes a newly created service account with `If-Match: "1"`
- **THEN** the change succeeds, and with `If-Match: "0"` it is rejected with 412

#### Scenario: Largest version

- **WHEN** a write carries `If-Match: "2147483647"` and then `If-Match: "2147483648"`
- **THEN** the first is compared with the current version, and the second is rejected with 412

#### Scenario: Wildcard and weak values

- **WHEN** a write carries `If-Match: *`, `W/"3"` or `"3", "4"`
- **THEN** each is rejected with 412, and nothing changes

### Requirement: Covered resources

The requirement of `If-Match` SHALL apply to plateaus, solution deltas, the configuration of catalogs, personal ones included, the folders and entries of the navigation tree, the metamodel with its labels and re-import policy, persons, service accounts and the administration settings. Only the own resources under `/me/` SHALL be exempt.

Trace: ADR-052, #257, owner decisions 2026-12-06

#### Scenario: Personal catalog

- **WHEN** Michael changes the view of his personal catalog in two tabs, each read in version 4
- **THEN** the second save is rejected with 412

#### Scenario: Adding a view to a changed catalog

- **GIVEN** Kurt has read the shared catalog "Applications" in version 6, and Anna changed its columns meanwhile
- **WHEN** Kurt adds a saved view with `If-Match: "6"`
- **THEN** the request is rejected with 412, and the catalog keeps Anna's columns without the view

#### Scenario: Own preferences

- **WHEN** Michael changes his language preference without `If-Match`
- **THEN** the change succeeds

#### Scenario: Navigation tree

- **WHEN** two administrators rename the folder "IT Landscape", both from version 1
- **THEN** the second rename is rejected with 412, and the folder keeps the first name

### Requirement: Conflict on the screen

When a save is rejected with 412, the screen SHALL say that someone else changed the resource and offer to reload it, keeping what was entered until then. The dialog "Modify entity" of a solution SHALL instead merge and save again, with the notice after 3 rejected attempts in a row; a structure change of a document in its session SHALL read the document again and be repeated once.

Trace: #257, UC-04 A5, US-168 AC4, AC5, US-178 AC6, design D2 of us-178-document-co-editing

#### Scenario: Plateau changed meanwhile

- **GIVEN** Kurt has the dialog of "Target 2027" open, and Anna saved the plateau meanwhile
- **WHEN** Kurt saves
- **THEN** the dialog says "Changed by someone else meanwhile" with "Reload", and his input stays until he reloads

#### Scenario: Delta changed meanwhile

- **GIVEN** Kurt has the dialog "Modify entity" of "SAP ERP" open, and Anna saved another attribute of its delta meanwhile
- **WHEN** Kurt saves
- **THEN** the delta holds both changes, and Kurt sees no notice

#### Scenario: Chapter moved while another was added

- **GIVEN** Michael and Anna have the same document open
- **WHEN** Michael moves "Risks" under "Context" just after Anna added a chapter
- **THEN** "Risks" lies under "Context", and Michael sees no notice

### Requirement: Contract rule

The contract check SHALL fail when an implemented `PUT`, `PATCH` or `DELETE` outside `/me/` lacks the required `If-Match`, when an operation with the required `If-Match` lacks 412 or 428, and when an operation uses an optional `If-Match`.

Trace: #257, ADR-052

#### Scenario: Operation without If-Match

- **WHEN** an implemented `PUT` outside `/me/` has no required `If-Match`
- **THEN** `check_openapi_conventions.py` fails naming the operation

#### Scenario: Own resource

- **WHEN** an implemented `PUT` under `/me/` has no `If-Match`
- **THEN** `check_openapi_conventions.py` passes
