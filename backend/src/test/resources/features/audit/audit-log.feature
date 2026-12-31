# Spec: openspec audit/audit-log-view
# Source material: requirements/user-stories/US-182-read-audit-log.md (AC1 to AC5), REQ-228, REQ-160, REQ-175, REQ-189

@US-182 @UC-23
Feature: Reading the audit log

  A holder of audit:read reads the audit events, latest first, filters them, opens an event with its
  changed properties and sees values of restricted properties only if the role may read them. The
  first read of a session is recorded.

  Background:
    Given a bootstrapped OEA instance in its setup phase with the system admin "admin"
    And the system admin is logged in
    And the session is confirmed with a second factor
    And an active person "Anna" without any role has a session
    And an active person "Max" holding "auditor" has a session confirmed with a second factor

  # Requirement: List of the audit events

  @AC1 @REQ-228
  Scenario: Latest first
    Given the audit trail contains the event "entity.updated" by "Anna" at "2026-03-01T10:00:00Z" for the target "entity" "SAP ERP"
    And the audit trail contains the event "role.assigned" by "Anna" at "2026-03-01T11:00:00Z" for the target "role" "reviewer"
    When "Max" opens the audit log with the filter "actorType=person&actorRef={Anna}"
    Then the audit log lists "role.assigned" above "entity.updated"
    And the audit log lists the event "role.assigned" with the actor "Anna", the target "reviewer" and the outcome "success"

  @AC1 @REQ-189
  Scenario: Name resolved when reading
    Given the audit trail contains the event "entity.updated" by "Anna" at "2026-03-01T10:00:00Z" for the target "entity" "SAP ERP"
    And the person "Anna" is renamed to "Anna Meier"
    When "Max" opens the audit log with the filter "actorType=person&actorRef={Anna}"
    Then the audit log lists the event "entity.updated" with the actor "Anna Meier", the target "SAP ERP" and the outcome "success"

  @AC1 @REQ-228
  Scenario: No IP address in the list
    Given the audit trail contains the login of "Anna" from the IP address "203.0.113.9"
    When "Max" opens the audit log with the filter "actorType=person&actorRef={Anna}"
    Then no item of the audit log contains "203.0.113.9" or the details

  @AC1 @REQ-228
  Scenario: Next page while events are written
    Given the audit trail contains the event "entity.updated" by "Anna" at "2026-03-01T10:00:00Z" for the target "entity" "SAP ERP"
    And the audit trail contains the event "entity.updated" by "Anna" at "2026-03-01T11:00:00Z" for the target "entity" "CRM"
    And the audit trail contains the event "entity.updated" by "Anna" at "2026-03-01T12:00:00Z" for the target "entity" "ERP"
    When "Max" opens the audit log with the filter "actorType=person&actorRef={Anna}&pageSize=2"
    And the audit trail contains the event "entity.updated" by "Anna" at "2026-03-02T10:00:00Z" for the target "entity" "Portal"
    And "Max" loads the next page
    Then the audit log lists the targets "SAP ERP" on this page
    And the newer event "Portal" is not listed on this page

  @AC1
  Scenario: Cursor of other filters
    Given the audit trail contains the event "entity.updated" by "Anna" at "2026-03-01T10:00:00Z" for the target "entity" "SAP ERP"
    And the audit trail contains the event "entity.updated" by "Anna" at "2026-03-01T11:00:00Z" for the target "entity" "CRM"
    When "Max" opens the audit log with the filter "actorType=person&actorRef={Anna}&pageSize=1"
    And "Max" sends the cursor of this page together with the filter "outcome=denied"
    Then the audit log answers 400 and names "cursor"

  @AC1
  Scenario Outline: Page size boundaries
    When "Max" opens the audit log with the filter "pageSize=<size>"
    Then the audit log answers <status>

    Examples:
      | size | status |
      | 1    | 200    |
      | 100  | 200    |
      | 0    | 400    |
      | 101  | 400    |

  # Requirement: Filters of the audit log

  @AC2 @REQ-228
  Scenario: Person and period
    Given an active person "Kurt" without any role has a session
    And the audit trail contains the event "entity.updated" by "Anna" at "2026-03-01T10:00:00Z" for the target "entity" "SAP ERP"
    And the audit trail contains the event "role.assigned" by "Anna" at "2026-03-02T10:00:00Z" for the target "role" "reviewer"
    And the audit trail contains the event "entity.created" by "Kurt" at "2026-03-02T11:00:00Z" for the target "entity" "CRM"
    When "Max" opens the audit log with the filter "actorType=person&actorRef={Anna}&from=2026-03-02T00:00:00.000Z&to=2026-03-02T23:59:59.999Z"
    Then only the events "role.assigned" are listed

  @AC2
  Scenario: Denied accesses
    Given the audit trail contains the event "authz.denied" by "Anna" at "2026-03-01T10:00:00Z" with the outcome "denied" and the severity "warning"
    And the audit trail contains the event "authz.other" by "Anna" at "2026-03-01T11:00:00Z" with the outcome "denied" and the severity "info"
    And the audit trail contains the event "entity.updated" by "Anna" at "2026-03-01T12:00:00Z" with the outcome "success" and the severity "warning"
    When "Max" opens the audit log with the filter "actorType=person&actorRef={Anna}&outcome=denied&severity=warning"
    Then only the events "authz.denied" are listed

  @AC2
  Scenario: Invalid period
    When "Max" opens the audit log with the filter "from=2026-03-02T00:00:00Z&to=2026-03-01T00:00:00Z"
    Then the audit log answers 400 and names "from"

  @AC2
  Scenario: Search of an actor
    Given an active person "Beat Anna" without any role has a session
    And the audit trail contains the event "entity.updated" by "Anna" at "2026-03-01T10:00:00Z" for the target "entity" "SAP ERP"
    When "Max" searches the audit actors for "nna"
    Then the offered actors are "Anna" and no e-mail address is returned

  # Requirement: Details of an event

  @AC3 @REQ-228
  Scenario: Changed entity with the role auditor only
    Given the public property "Vendor" exists
    And "Anna" changed the property "Vendor" of "SAP ERP" from "SAP" to "SAP SE"
    When "Max" opens the last event
    Then the change "Vendor" shows the old value "SAP" and the new value "SAP SE"
    And "Max" holds only the permission "audit:read"

  @AC3
  Scenario: IP address
    Given the audit trail contains the login of "Anna" from the IP address "203.0.113.9"
    When "Max" opens the last event
    Then the details of the event show the IP address "203.0.113.9"

  @AC3
  Scenario: Unknown event
    When "Max" opens the event 999999
    Then the audit log answers 404

  # Requirement: Restricted values in the audit log

  @AC3 @REQ-160
  Scenario: Restricted property
    Given a custom role "cost-reader" with only the permission "audit:read"
    And the property "Investment cost" is restricted to the role "cost-reader"
    And "Anna" changed the property "Investment cost" of "SAP ERP" from "100" to "120"
    When "Max" opens the last event
    Then the change "Investment cost" is shown as restricted without values

  @AC3 @REQ-160
  Scenario: Restricted later
    Given the public property "Vendor" exists
    And "Anna" changed the property "Vendor" of "SAP ERP" from "SAP" to "SAP SE"
    And a custom role "vendor-reader" with only the permission "audit:read"
    And the property "Vendor" is restricted afterwards to the role "vendor-reader"
    When "Max" opens the last event
    Then the change "Vendor" is shown as restricted without values

  @AC3 @REQ-160
  Scenario: Reader of the property
    Given a custom role "cost-reader" with only the permission "audit:read"
    And the property "Investment cost" is restricted to the role "cost-reader"
    And "Anna" changed the property "Investment cost" of "SAP ERP" from "100" to "120"
    And an active person "Petra" holding "cost-reader" has a session confirmed with a second factor
    When "Petra" opens the last event
    Then the change "Investment cost" shows the old value "100" and the new value "120"
    And the audit trail contains 0 events "property-override-access" by "Petra"

  @AC3 @REQ-160
  Scenario: Override role
    Given a custom role "audit-migration" with only the permission "audit:read"
    And the role "audit-migration" overrides the visibility of properties
    And a custom role "cost-owner" with only the permission "entity:read"
    And the property "Investment cost" is restricted to the role "cost-owner"
    And "Anna" changed the property "Investment cost" of "SAP ERP" from "100" to "120"
    And an active person "Petra" holding "audit-migration" has a session confirmed with a second factor
    When "Petra" opens the last event
    Then the change "Investment cost" shows the old value "100" and the new value "120"
    And the override audit names the property "Investment cost" and the channel "audit-log"

  # Requirement: Reading the audit log is recorded

  @AC4 @REQ-175
  Scenario: Once per session
    Given the audit trail contains the event "entity.updated" by "Anna" at "2026-03-01T10:00:00Z" for the target "entity" "SAP ERP"
    When "Max" opens the audit log
    And "Max" opens the audit log with the filter "outcome=success"
    And "Max" opens the last event
    Then the audit trail contains 1 events "audit.read" by "Max"

  @AC4 @REQ-175
  Scenario: New session
    When "Max" opens the audit log
    And "Max" logs in again
    And "Max" opens the audit log
    Then the audit trail contains 2 events "audit.read" by "Max"

  @AC4 @REQ-175
  Scenario: Rejected request
    When "Anna" opens the audit log
    And "Max" opens the audit log with the filter "from=2026-03-02T00:00:00Z&to=2026-03-01T00:00:00Z"
    Then the audit log answers 400
    And the audit trail contains 0 events "audit.read" by "Max"
    And the audit trail contains 0 events "audit.read" by "Anna"

  # Requirement: Access to the audit log

  @AC4 @REQ-228
  Scenario: Without permission
    When "Anna" opens the audit log
    Then the audit log answers 403
    And the audit trail contains 1 events "authz.denied" by "Anna"
    And the audit trail contains 0 events "audit.read" by "Anna"

  @AC5 @REQ-228
  Scenario Outline: Read-only
    Given the audit trail contains the event "entity.updated" by "Anna" at "2026-03-01T10:00:00Z" for the target "entity" "SAP ERP"
    When "Max" calls <method> on the last event
    Then the audit log answers 405
    And the event "entity.updated" still exists

    Examples:
      | method |
      | DELETE |
      | PUT    |
      | PATCH  |
