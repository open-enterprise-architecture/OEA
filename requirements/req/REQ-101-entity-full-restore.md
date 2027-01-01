---
id: REQ-101
title: Full restore of an entity to an earlier state
type: functional
priority: should
status: realized
version: 0.3.1
created: 2026-06-28
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-15
  business_objects:
    - entity
    - entity-version
  stakeholders:
    - SH-03
  adrs: []
supersedes: []
superseded_by: []
---

# REQ-101: Full restore of an entity to an earlier state

## Statement

The system MUST enable restoring an ArchitectureEntity to any earlier state. Before execution, a confirmation dialog MUST be displayed that contains the diff (current vs. target version) and the optional change reason. Immutable fields (`id`, `entityTypeId`, `sourceEntityId`, `targetEntityId`, `createdAt`, `createdBy`) MUST NOT be changed in the process. Properties the acting principal is not permitted to write MUST NOT be restored and MUST be reported as "not restored (insufficient permission)"; the diff in the confirmation dialog MUST NOT reveal values of properties the principal is not permitted to read (REQ-160, REQ-162).

## Rationale

Faulty changes happen. Without a restore option, changes have to be reverted manually, which is error-prone and leaves no audit trail.

Security review SEC-04 (2026-10-13): a restore that rewrites every property lets a principal change values of restricted properties they may neither read nor write, e.g. resetting a security classification from `restricted` to `public`.

## Acceptance Criteria

**AC1** (Restore to earlier state):

- When: an entity is restored to version v3
- Then: `name`, `description` and `properties` are set to v3 values; `id` is unchanged

**AC2** (Confirmation dialog with diff):

- When: the restore is initiated
- Then: the confirmation dialog shows which fields differ between the current state and the target version

**AC3** (Cancel without change):

- When: the dialog is canceled
- Then: the entity remains unchanged

**AC4** (Write permission respected):

- Given: a principal without write permission on property P of the entity, and target version v3 with a different value of P
- When: the principal restores the entity to v3
- Then: P keeps its current value, all other permitted fields are restored, and the response and the dialog list P as "not restored (insufficient permission)"

**AC5** (Read permission respected in the diff):

- Given: a principal without read permission on property P
- When: the confirmation dialog is shown
- Then: no current or historical value of P is displayed or contained in the response (`redacted`)

**AC6** (Values that cannot come back):

- When: a property is no longer mapped, did not exist at the target version, or its old value is no longer accepted by the metamodel
- Then: the property keeps its current value and is listed as not restored with the reason

**AC7** (Empty mandatory value):

- When: a property that is mandatory today was empty in the target version
- Then: the dialog warns; the restore succeeds, and the entity is marked as incomplete

**AC8** (Target version and reason):

- When: an entity at version 5 is restored to version 4 or 1 with a reason of 1000 characters, and then to version 5 or 0 or with 1001 characters
- Then: the first are accepted, the others rejected with 400, and nothing changes

**AC9** (Nothing to restore):

- When: every restorable field already has the value of the target version
- Then: "Restore" is disabled, and the API answers 422 `nothing-to-restore`

**AC10** (Changed meanwhile):

- When: another person changed the entity after the preview
- Then: the restore is rejected with 412, and the dialog shows the new preview

**AC11** (Permissions and open issues):

- When: a person lacks `entity:write` or `entity:restore`, or the entity has an open issue of a solution
- Then: the restore is not offered or answered with 403, and with 409 `entity-blocked`

## Dependencies

- **Prerequisites**: REQ-102 (snapshot backup before restore), REQ-103 (atomic transaction), REQ-160 (visibility on all read channels), REQ-162 (write protection on all write paths)
- **Downstream effects**: REQ-102 (audit snapshot after restore)

## Implementation Notes

- Immutable fields: `id`, `entityTypeId`, `sourceEntityId`, `targetEntityId`, `createdAt`, `createdBy` — ignore from snapshot
- Diff calculation as in REQ-099 (field by field, named by label)
- Persist the change reason in `EntityVersion.changeReason`

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-28 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-10-13 | requirements-engineer | Security review SEC-04: restore respects property write and read permissions (AC4, AC5) |
| 0.3.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `repository` added |
| 0.3.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
