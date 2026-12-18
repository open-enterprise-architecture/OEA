# Spec: openspec diagram/diagram-co-editing (us-162-diagram-co-editing)
# Source material: requirements/user-stories/US-162-diagram-co-editing.md; UC-24; REQ-199, REQ-203

@US-162 @UC-24 @diagram
Feature: Co-editing of a diagram

  Participants with entity:write change a diagram together; every change is applied and saved
  at once, merged per attribute in the order of the server. Kurt and Franz are enterprise
  architects, Michael is a viewer who reads along.

  Background:
    Given an instance for the collaboration of Kurt, Michael, Franz and Nora
    And a diagram with the shapes "CRM" and "ERP" exists
    And Kurt, Franz and Michael have the diagram open for editing

  @AC1
  Scenario: Live change
    When Franz moves the shape "CRM" to 200 and 100
    Then Kurt sees the move of "CRM" to 200 and 100 without reloading
    And the position of "CRM" is stored as 200 and 100

  @AC2
  Scenario: Different attributes
    When Franz renames the entity "ERP" to "SAP ERP" and Kurt moves its shape to 300 and 50
    Then the entity "SAP ERP" has the position 300 and 50

  @AC3
  Scenario: Same attribute
    When Franz renames the entity "ERP" to "ERP Franz" and then Kurt renames it to "ERP Kurt"
    Then the entity is named "ERP Kurt" and the name "ERP Franz" is in the operation log

  @AC4
  Scenario: Delete while editing
    When Franz removes the shape "CRM" and Kurt then moves it to 10 and 10
    Then the move of Kurt is rejected as deleted
    And the shape "CRM" no longer exists

  @AC5
  Scenario: Undo of an own change that another person changed since
    When Kurt moves the shape "CRM" to 40 and 40 and Franz moves it to 80 and 80
    And Kurt undoes his move
    Then the undo is rejected as superseded
    And the shape "CRM" is at 80 and 80

  @AC5
  Scenario: Undo of an own change
    When Kurt moves the shape "CRM" to 40 and 40 and undoes it
    Then the shape "CRM" is back at its first position

  @AC7
  Scenario: Reader
    When Franz moves the shape "CRM" to 200 and 100
    Then Michael sees the move of "CRM" to 200 and 100 without reloading
    But when Michael tries to move the shape "CRM" his operation is rejected as forbidden

  @AC6
  Scenario: Versions per author
    When Kurt moves the shape "CRM" three times within one minute, pauses for 3 minutes and then renames the entity "ERP" to "SAP ERP"
    And Franz moves the shape "ERP" to 5 and 5
    Then the history of the diagram shows two versions by Kurt, one with 3 operations and one with 1
    And the history of the diagram shows a version by Franz
    And the audit trail holds 4 operations of Kurt on the diagram

  @AC8
  Scenario: Write access withdrawn
    When the last role with write permission of Franz is revoked
    Then Franz is told within 10 seconds that the canvas is read-only
    And an operation Franz sends afterwards is rejected as forbidden and the shape "CRM" stays at its position

  @AC9
  Scenario: Hidden property
    When Kurt sets the secret value "classified" of the entity "CRM"
    Then Franz receives the value "classified"
    But Michael receives the secret value of "CRM" as restricted and the text "classified" never reaches him

  @AC10
  Scenario: Connection lost
    When the connection of Franz drops after he moved the shape "CRM" to 70 and 70
    And Franz sends a move to 90 and 90 that never reaches the server
    And the connection of Franz returns
    Then the welcome of Franz names the last operation stored for the diagram
    And the shape "CRM" is at 70 and 70

  @AC11
  Scenario: Undo of a creation
    When Kurt creates the entity "Billing" on the canvas and undoes the creation
    Then the entity "Billing" is deleted and has no shape

  @AC11
  Scenario: Undo of a creation that another person changed
    When Kurt creates the entity "Billing" on the canvas and Franz renames it to "Invoicing"
    And Kurt undoes the creation
    Then the undo is rejected as superseded
    And the entity "Invoicing" still exists with its shape

  @AC12
  Scenario: Incomplete entity
    Given the entity "Payroll" misses its two mandatory values
    When Franz sends the owner of "Payroll" alone
    Then the request is rejected and "Payroll" has no owner
    When Franz sends the owner and the steward of "Payroll" in one batch
    Then both values of "Payroll" are stored and Kurt sees them

  @AC13
  Scenario: Large value
    When Kurt uploads a note of 50000 characters for the entity "CRM" and sets it by its token
    Then the note of "CRM" has 50000 characters
    And Franz sees the change of the note of "CRM" without the text
