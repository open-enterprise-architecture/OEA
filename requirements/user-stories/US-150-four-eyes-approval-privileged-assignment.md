# US-150: Four-Eyes Approval for Privileged Role Assignments

**ID**: US-150
**Story Points**: 5
**Status**: done
**Sprint**: S21 ([#392](https://github.com/open-enterprise-architecture/OEA/issues/392))
**Implementation**: OpenSpec change `us-150-four-eyes-approval` (owner decisions 2026-12-17) – the setting "Four-eyes approval" on SCR-038, requests for role assignments, IdP group mappings and the administrative permissions of new roles, the page SCR-071 and the notification bell of the header, expiry, cancellation and the audit events `approval.*`

## Story

As Max – Operator of a regulated instance with several administrators, I want to optionally require that a second administrator approves every assignment of a privileged role, so that privileged access is granted under dual control and I can evidence this in FINMA/DORA audits.

## Reference

**Use Case**: [UC-23: Manage Roles and Role Assignments](../use-cases/UC-23-manage-roles-and-role-assignments.md) (A7)
**Persona**: [SH-06: Max – Operator](../../business-analysis/stakeholders/SH-06-max-operator-sme.md)
**Requirements**: [REQ-194](../req/REQ-194-privileged-assignment-four-eyes-approval.md), [REQ-175](../req/REQ-175-security-event-logging.md)

## Acceptance Criteria

**AC1** (Default off with notification):

- Given: the default configuration (`privilegedAssignmentApproval` disabled)
- When: Max assigns `security-admin` to Erika
- Then: the assignment is active immediately, audited with high severity, and all other administrators are notified

**AC2** (Pending request):

- Given: `privilegedAssignmentApproval` is enabled
- When: Max assigns `system-admin` to Erika
- Then: the assignment is `pending`, Erika's permissions are unchanged, eligible approvers are notified, and an audit event `approval.requested` exists

**AC3** (Approval):

- Given: the pending request of AC2
- When: Paul (holding `role:assign`, logged in with a second factor, neither requester nor assignee) approves it
- Then: the assignment is active with `approvedBy=Paul` and effective within 60 s; an audit event `approval.approved` exists

**AC4** (Self-approval rejected):

- Given: the pending request of AC2
- When: Max or Erika tries to approve it
- Then: the response is 403 with reason `self-approval` and the request stays `pending`

**AC5** (Rejection and expiry):

- Given: a pending request
- When: an approver rejects it with a reason, or the approval timeout elapses
- Then: the request is `rejected` or `expired`, never grants permissions, cannot be approved afterwards (409), and the corresponding audit event exists

**AC6** (Enabling requires two administrators):

- Given: only one active person holds `role:assign`
- When: a principal with `settings:manage` tries to enable the setting
- Then: the change is rejected with 422

**AC7** (Page "Approval requests"):

- Given: requests exist
- When: Paul opens SCR-071
- Then: he filters them by status and kind and approves, or rejects with a reason of 1 to 500 characters; for own requests "Approve" is disabled and "Withdraw" is offered

**AC8** (Switching off):

- Given: 3 requests are pending
- When: the approval is switched off in the instance settings
- Then: a confirmation says that 3 requests will be cancelled; they then grant nothing

**AC9** (Notification):

- When: a request is decided by somebody else, expires or is cancelled
- Then: the requester is notified at the bell in the header

## Technical Notes

- Affected components: authorization module, settings, notification, admin UI (pending requests list)
- Affected EntityTypes/Relations: `role_assignments` (state, requester, approver), instance settings
- API endpoints: `listApprovalRequests`, `approveApprovalRequest`, `rejectApprovalRequest`, `getPrivilegedChangeApproval`, `updatePrivilegedChangeApproval`, `listOwnNotifications`, `markOwnNotificationsRead`
- Database changes: `approval_requests`, `notifications`, `system_settings.approval_timeout_days`, modeled in `docs/data-model.puml`

## Definition of Done

- [ ] Acceptance criteria met
- [ ] Code review by a second person
- [ ] Tests written (integration; controlled clock for expiry)
- [ ] Documentation updated (operator guide: when to enable)
- [ ] Linter and type checks green
- [ ] Entered in trace matrix

## Dependencies

- Waiting for: US-144, US-145
- Blocks: –

## Notes

Not part of the walking skeleton. Resolved by the owner decisions of 2026-12-17 (REQ-194 Notes): IdP group mappings and the administrative permissions of new roles are covered, the timeout is configurable (1 to 30 days, default 7), notifications are in-app only. The effect of an approval is audited with the events `role.assigned` and `idp-mapping.*` with `approvalRequestId` (audit event catalog).
