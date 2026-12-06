## REMOVED Requirements

### Requirement: Rejecting a stale write

**Reason**: Owner decision 2026-12-06: a metamodel write without `If-Match` is rejected like every write of a shared resource; the scenario "Write without If-Match" no longer holds.

**Migration**: see "Rejecting a stale or unversioned write"; API clients send `If-Match` with the version read.

## ADDED Requirements

### Requirement: Rejecting a stale or unversioned write

A write on a metatype, property definition or category, or on its mappings, enum values or re-import setting, SHALL be rejected with 412 `stale-version` when its `If-Match` does not name the current version, and with 428 without `If-Match`; nothing SHALL change.

Trace: UC-04 A5, REQ-032 (trade-offs), ADR-052, owner decisions 2026-11-04 and 2026-12-06

#### Scenario: Two administrators change the same metatype

- **GIVEN** two administrators have read an organization metatype in version 2
- **WHEN** the first saves a new name with `If-Match: "2"` and then the second saves another name with `If-Match: "2"`
- **THEN** the first write succeeds with version 3, and the second is rejected with 412 `stale-version` and the metatype keeps the first name

#### Scenario: Deleting with a stale version

- **WHEN** an administrator deletes a property definition with an `If-Match` of an older version
- **THEN** the request is rejected with 412 and the definition still exists

#### Scenario: Write without If-Match

- **WHEN** an API client changes a property category without `If-Match`
- **THEN** the request is rejected with 428, and the category and its version are unchanged
