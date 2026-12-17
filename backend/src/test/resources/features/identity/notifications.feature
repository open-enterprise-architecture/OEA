# Spec: openspec identity/notifications
# Source material: requirements/user-stories/US-150-four-eyes-approval.md, REQ-194

@US-150 @UC-23 @REQ-194
Feature: In-app notifications

  Administrators learn of privileged changes and requesters of the decision through
  notifications in the application. Everyone sees only their own notifications.

  Background:
    Given a bootstrapped OEA instance in its setup phase with the system admin "admin"
    And the system admin is logged in
    And the session is confirmed with a second factor
    And an active person "Max" holding "security-admin" has a session confirmed with a second factor
    And an active person "Paul" holding "security-admin" has a session confirmed with a second factor
    And an active person "Erika" without any role has a session
    And no notifications exist

  @AC7
  Scenario: Setting off
    Given four-eyes approval is off
    When "Max" assigns "security-admin" to "Erika" with approval on
    Then the approval answer is 201
    And the audit trail contains the event "role.assigned"
    And "Paul" has 1 notification of the kind "privileged-change"
    And "Max" has 0 notifications of the kind "privileged-change"

  @AC7
  Scenario: Only own notifications
    Given "Paul" has 3 notifications
    And "Max" has 2 notifications
    When "Paul" lists the own notifications
    Then the approval answer is 200
    And only notifications of "Paul" are listed with 3 unread

  @AC7
  Scenario Outline: Mark limits
    Given "Paul" has <existing> notifications
    When "Paul" marks <count> notifications as read
    Then the approval answer is <status>
    And <unread> of the notifications of "Paul" are unread

    Examples:
      | existing | count | status | unread |
      | 100      | 100   | 204    | 0      |
      | 101      | 101   | 400    | 101    |

  @AC7
  Scenario: Empty list of IDs
    Given "Paul" has 2 notifications
    When "Paul" marks an empty list of notifications as read
    Then the approval answer is 400
    And 2 of the notifications of "Paul" are unread

  @AC7
  Scenario: Retention
    Given a notification of "Paul" is 90 days old
    And a notification of "Max" is 89 days old
    When the daily notification cleanup runs
    Then "Paul" has 0 notifications left
    And "Max" has 1 notifications left
