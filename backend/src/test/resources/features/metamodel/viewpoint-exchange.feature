# Spec: openspec metamodel/viewpoint-exchange (change us-079-viewpoint-exchange)
# Source material: requirements/req/REQ-059-viewpoint-import-export.md, requirements/user-stories/US-079-export-and-import-viewpoint.md

@US-079 @UC-12 @metamodel @viewpoint-exchange
Feature: Export and import of a single viewpoint

  A lead architect hands over exactly one viewpoint as a file and imports the file of another
  instance. The file names the types the viewpoint uses; the import creates an own, editable
  viewpoint, asks on a conflict and stores nothing if a type is missing.

  Background:
    Given a running repository instance with a metamodel administrator
    And the instance for the viewpoint exchange has the name "acme-corp"

  @AC1 @REQ-059
  Scenario: A viewpoint is exported as YAML
    Given the architect created the viewpoint "Exchange Overview" with the types "Exchange Zone" and "Exchange Node"
    When the architect exports the viewpoint "Exchange Overview" as "yaml"
    Then the exchange answer is 200 with a file named for "exchange-overview"
    And the file holds the viewpoint "Exchange Overview" with 2 element types and the type "Exchange Zone"
    And the audit trail holds the export of the viewpoint "Exchange Overview"

  @AC2
  Scenario: The same viewpoint as JSON holds the same content
    Given the architect created the viewpoint "Exchange Overview JSON" with the types "Exchange Zone" and "Exchange Node"
    When the architect exports the viewpoint "Exchange Overview JSON" as "json"
    Then the exchange answer is 200 with a file named for "exchange-overview-json"
    And the file holds the viewpoint "Exchange Overview JSON" with 2 element types and the type "Exchange Node"

  @AC3
  Scenario: The file of an exported viewpoint is imported into another instance
    Given the architect created the viewpoint "Exchange Roundtrip" with the types "Exchange Zone" and "Exchange Node"
    And the architect exported the viewpoint "Exchange Roundtrip" as "yaml" and it is no longer in the instance
    When the architect imports the file as a new viewpoint
    Then the exchange answer is 201
    And the instance holds the viewpoint "Exchange Roundtrip" with the ID of the file

  @AC4
  Scenario: A name conflict offers another name or overwriting
    Given the architect created the viewpoint "Exchange Conflict" with the types "Exchange Zone" and "Exchange Node"
    And the architect exported the viewpoint "Exchange Conflict" as "json"
    When the architect imports the file as a new viewpoint
    Then the exchange answer is 409 with the proposed name "Exchange Conflict (2)"
    When the architect imports the file as a new viewpoint named "Exchange Conflict (2)"
    Then the exchange answer is 201
    And the instance holds the viewpoints "Exchange Conflict" and "Exchange Conflict (2)"
    When the architect overwrites the viewpoint "Exchange Conflict" with the file
    Then the exchange answer is 200

  @AC5
  Scenario: A viewpoint of a package is imported as an own viewpoint
    Given the starter package "oea-starter-bpmn" has been imported for the viewpoint exchange
    And the architect exported the first viewpoint of a package as "json"
    When the architect imports the file as a new viewpoint named "Exchange Process View"
    Then the exchange answer is 201
    And the viewpoint "Exchange Process View" is user-defined and the architect can change it

  @UC-12 @E2
  Scenario: A missing type stops the import
    Given the architect created the viewpoint "Exchange Missing" with the types "Exchange Zone" and "Exchange Node"
    And the architect exported the viewpoint "Exchange Missing" as "json" and the type "Exchange Node" is removed from the file
    When the architect imports the file as a new viewpoint named "Exchange Missing Copy"
    Then the exchange answer is 422 naming the missing type "Exchange Node"
    And the instance holds no viewpoint "Exchange Missing Copy"

  @ADR-032
  Scenario: Without permission
    Given the architect created the viewpoint "Exchange Denied" with the types "Exchange Zone" and "Exchange Node"
    When the viewer exports the viewpoint "Exchange Denied" as "yaml"
    Then the exchange answer is 403
    When the viewer imports a file
    Then the exchange answer is 403
