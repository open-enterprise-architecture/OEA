# Spec: openspec identity/four-eyes-approval, identity/role-assignments (pending assignment)
# Source material: requirements/user-stories/US-150-four-eyes-approval.md, REQ-194

@US-150 @UC-23 @REQ-194
Feature: Four-eyes approval of privileged changes

  With four-eyes approval on, a privileged change waits until a second administrator
  approves it. The requester, the assignee and the local system admin account cannot
  approve; a rejection needs a reason; an overdue request expires; switching the
  setting off cancels the requests.

  Background:
    Given a bootstrapped OEA instance in its setup phase with the system admin "admin"
    And the system admin is logged in
    And the session is confirmed with a second factor
    And an active person "Max" holding "security-admin" has a session confirmed with a second factor
    And an active person "Paul" holding "security-admin" has a session confirmed with a second factor
    And an active person "Erika" without any role has a session
    And an active person "Sabine" holding "system-admin" has a session confirmed with a second factor
    And an active person "Hans" without any role has a session
    And no notifications exist
    And four-eyes approval is on

  @AC2
  Scenario: Assignment pending
    When "Max" requests "system-admin" for "Erika"
    Then the request is accepted for approval with a pending request
    And the assignment of "system-admin" to "Erika" has the status "pending"
    And "Erika" may not call an operation requiring "settings:manage"
    And the audit trail contains the event "approval.requested"
    And "Paul" has 1 notification of the kind "approval-requested"
    And "Max" has 0 notifications of the kind "approval-requested"

  @AC2
  Scenario: Non-privileged role unaffected
    When "Max" assigns "viewer" to "Erika" with approval on
    Then the approval answer is 201

  @AC2
  Scenario: Second request for the same assignment
    Given "Max" has requested "system-admin" for "Erika"
    When "Paul" assigns "system-admin" to "Erika" with approval on
    Then the approval answer is 409

  @AC3
  Scenario: Approved by a second administrator
    Given "Max" has requested "system-admin" for "Erika"
    And "Erika" has a session with a second factor now
    When "Paul" approves the request of "system-admin" for "Erika"
    Then the approval answer is 200
    And the assignment of "system-admin" to "Erika" has the status "granted"
    And "Erika" may call an operation requiring "settings:manage"
    And the audit trail contains the event "approval.approved"
    And the audit trail contains the event "role.assigned"
    And "Max" has 1 notification of the kind "approval-approved"

  @AC3
  Scenario: Self-approval rejected
    Given "Max" has requested "system-admin" for "Erika"
    When "Max" approves the request of "system-admin" for "Erika"
    Then the approval answer is 403 with the reason "self-approval"
    And the request of "system-admin" for "Erika" is "pending"
    And the audit event "authz.denied" denied with the reason "self-approval" exists

  @AC3
  Scenario: System admin account cannot approve
    Given "Max" has requested "system-admin" for "Erika"
    When the system admin approves the request of "system-admin" for "Erika"
    Then the approval answer is 403 with the reason "approver-not-person"
    And the request of "system-admin" for "Erika" is "pending"

  @AC3
  Scenario: No longer valid
    Given "Max" has requested "system-admin" for "Erika"
    And the system admin sets "Erika" to "offboarded"
    When "Paul" approves the request of "system-admin" for "Erika"
    Then the approval answer is 409
    And the request of "system-admin" for "Erika" is "pending"

  @AC4
  Scenario: Rejected with a reason
    Given "Max" has requested "system-admin" for "Erika"
    When "Paul" rejects the request of "system-admin" for "Erika" with the reason "Not needed"
    Then the approval answer is 200
    And the request of "system-admin" for "Erika" is "rejected"
    And the assignment of "system-admin" to "Erika" has the status "rejected"
    And the audit trail contains the event "approval.rejected" with the reason "Not needed" for the request of "system-admin" for "Erika"
    And "Paul" approves the request of "system-admin" for "Erika"
    And the approval answer is 409

  @AC4
  Scenario Outline: Reason boundaries
    Given "Max" has requested "system-admin" for "Erika"
    When "Paul" rejects the request of "system-admin" for "Erika" with a reason of <length> characters
    Then the approval answer is <status>
    And the request of "system-admin" for "Erika" is "<state>"

    Examples:
      | length | status | state    |
      | 1      | 200    | rejected |
      | 500    | 200    | rejected |
      | 0      | 400    | pending  |
      | 501    | 400    | pending  |

  @AC4
  Scenario: Withdrawn by the requester
    Given "Max" has requested "system-admin" for "Erika"
    When "Max" rejects the request of "system-admin" for "Erika" with the reason "Mistake"
    Then the approval answer is 200
    And the request of "system-admin" for "Erika" is "rejected"
    And the audit trail contains the event "approval.rejected" naming the withdrawal for the request of "system-admin" for "Erika"

  @AC5
  Scenario: Expired at the timeout
    Given "Max" has requested "system-admin" for "Erika"
    And the request of "system-admin" for "Erika" is due
    When the approval expiry job runs
    Then the request of "system-admin" for "Erika" is "expired"
    And the audit trail contains the event "approval.expired"
    And "Max" has 1 notification of the kind "approval-expired"
    And "Paul" approves the request of "system-admin" for "Erika"
    And the approval answer is 409

  @AC6
  Scenario: Pending requests cancelled when switched off
    Given "Max" has requested "system-admin" for "Erika"
    And "Max" has requested "system-admin" for "Hans"
    When "Sabine" switches four-eyes approval off
    Then the approval answer is 200
    And the request of "system-admin" for "Erika" is "cancelled"
    And the request of "system-admin" for "Hans" is "cancelled"
    And the setting change event has the cancelled count 2
    And "Paul" approves the request of "system-admin" for "Erika"
    And the approval answer is 409

  @AC5
  Scenario: Pending requests listed
    Given "Max" has requested "system-admin" for "Erika"
    And "Max" has requested "system-admin" for "Hans"
    And "Paul" rejects the request of "system-admin" for "Hans" with the reason "No"
    When "Paul" lists the approval requests
    Then only the pending request of "system-admin" for "Erika" is listed
