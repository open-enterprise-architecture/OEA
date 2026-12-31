# US-030: Reset a User's Password as Administrator

**ID**: US-030
**Story Points**: 3
**Status**: done
**Sprint**: S5
**Implementation**: OpenSpec change `us-027-password-administration`, commit 30f2e67 (#136) – `POST /admin/persons/{personId}/password/reset` (`resetPersonPassword`)

## Story

As an administrator, I want to reset a person's local password and hand over a new one-time password to them, so that they can log in again after a forgotten password or a security incident, without me having permanent knowledge of their password.

## Reference

**Use Case**: [UC-03: Set Up Authentication Method](../use-cases/UC-03-set-up-authentication-method.md)
**Persona**: [SH-06: Max – Operator in an SME](../../business-analysis/stakeholders/SH-06-max-operator-sme.md)
**Requirement**: [REQ-031: Password Reset by Administrator](../req/REQ-031-password-reset-by-admin.md)

## Acceptance Criteria

**AC1**:

- Given: Max has `person:manage` and selects a person with a local password
- When: he chooses "Reset password"
- Then: the old password becomes invalid and all sessions of the person end; a generated password appears once, which Max can pass on

**AC2**:

- Given: the password has been reset
- When: the person logs in with the new password
- Then: they are immediately prompted to choose their own password; they have no app access until this is done

**AC3**:

- Given: the password has been reset
- When: the person tries to log in with the old password
- Then: the login fails

**AC4**:

- Given: Max performs a password reset
- Then: an audit log entry appears with Max's ID, the person ID and the timestamp; no password plaintext in the log

**AC5** (Second factor stays):

- Given: the person has an active second factor
- When: it logs in with the new password
- Then: the second factor is needed first, then the password change

**AC6** (Administrators):

- Given: the target holds an administrative permission through a local assignment
- When: a person other than the system admin account resets the password
- Then: the response is 403 and nothing changes

## Technical Notes

- Affected components: admin user management UI, auth module (required action mechanism), audit log
- API endpoints: `POST /admin/persons/{id}/reset-password` (admin-only, RBAC-protected)
- Database changes: no schema change; existing `local_credentials` and required actions mechanism are used
- Transactionality: revoke old credential + create new + set required action must be atomic (AC5 in REQ-031)

## Definition of Done

- [ ] Acceptance criteria met
- [ ] Code review by a second person
- [ ] Tests written (reset flow, login with old password, required action check, audit log, rollback on error)
- [ ] Documentation updated
- [ ] Linter and type checks green
- [ ] Entered in trace matrix

## Dependencies

- Waiting on: US-023 (set initial password – same UI elements and security patterns); US-027 (password policies must be active for validating the new password)
- Recommended beforehand: US-026 (password generator for the new one-time password)
- Blocks: future US for "change password on required action" (login flow after reset)

## Notes

Realigned by OpenSpec change `us-027-password-administration`: the operation is `POST /admin/persons/{personId}/password/reset`. AC1 – OEA always generates the temporary password (US-026); an entered one is not accepted. The reset is an API operation, documented in the manual; an admin UI follows later. A person who holds an admin-class permission through a local role assignment is reset only by the system admin account (REQ-173 AC3).

The forced password change after the reset is not configurable – it is always active. Max only sets a one-time password, not a permanent one. The pattern corresponds to Active Directory "User must change password at next logon" and the Keycloak "update password" required action. The required action `password_change` uses the same mechanism as the 2FA required action in UC-03.
