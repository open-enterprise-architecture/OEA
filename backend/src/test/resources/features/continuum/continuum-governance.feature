# Spec: openspec continuum/sbb-governance (us-108-sbb-governance-protection)
# Source material: requirements/user-stories/US-108 (AC2, AC3), REQ-108 (AC2, AC3), UC-17 step "prohibited", E3
# The scenarios share one instance of their own (the imports change its metamodel). Every scenario builds entities of
# its own names. The last scenario of the feature closes the instance (see ContinuumSteps).

@US-108 @REQ-108 @UC-17 @continuum
Feature: SBB governance notices

  An entity that uses a prohibited product shows a notice, and an SBB without ABB reference shows a warning. Neither
  blocks a write.

  Background:
    Given an instance of its own with the continuum and the TOGAF package

  @US-108 @AC2 @REQ-108 @AC2
  Scenario: Entity using a prohibited product
    Given the application component "HR Portal" is an instance of the SBB "Oracle 11g" with the status "approved"
    When Kurt sets the governance status of "Oracle 11g" to "prohibited"
    And Michael opens the details of "HR Portal"
    Then the details show the notice naming "Oracle 11g"

  @US-108 @AC2
  Scenario: Notice in the portal
    Given the application component "Portal HR" is an instance of the SBB "Portal Oracle" with the status "prohibited"
    When a portal reader opens "Portal HR" in the web portal
    Then the details show the notice naming "Portal Oracle"

  @US-108 @AC2
  Scenario: Status changed back
    Given the application component "Back HR" is an instance of the SBB "Back Oracle" with the status "prohibited"
    When Kurt sets the governance status of "Back Oracle" to "deprecated"
    And Michael opens the details of "Back HR"
    Then the details show no notice

  @US-108 @AC2
  Scenario: Instance-of connection deleted
    Given the application component "Gone HR" is an instance of the SBB "Gone Oracle" with the status "prohibited"
    When Kurt deletes the connection "Gone HR instance of Gone Oracle"
    And Michael opens the details of "Gone HR"
    Then the details show no notice

  @US-108 @AC2
  Scenario Outline: Products beyond 20
    Given the application component "Many <count>" is an instance of <count> SBBs named "Product <count>" with the status "prohibited"
    When Michael opens the details of "Many <count>"
    Then the details name <named> products with the number <count>

    Examples:
      | count | named |
      | 20    | 20    |
      | 21    | 20    |

  @US-108 @AC2
  Scenario: Deleted product
    Given the application component "Deleted HR" is an instance of the SBB "Deleted Oracle" with the status "prohibited"
    When the ABB "Deleted Oracle" is deleted
    And Michael opens the details of "Deleted HR"
    Then the details show no notice

  @US-108 @AC2
  Scenario: No notice on diagram shapes
    Given the application component "Shape Product" is an instance of the SBB "Shape Oracle" with the status "prohibited"
    And the ABB "Shape Blueprint" on the level "organization"
    When Michael opens a diagram that shows the ABB "Shape Blueprint"
    Then its shape carries no notice

  @US-108 @AC2
  Scenario: Write not blocked
    Given the application component "Rename HR" is an instance of the SBB "Rename Oracle" with the status "prohibited"
    When Kurt renames "Rename HR" to "Renamed HR"
    Then the change is stored

  @US-108 @AC2 @REQ-108
  Scenario: Marker in the catalog
    Given the application component "Marked HR" is an instance of the SBB "Marked Oracle" with the status "prohibited"
    And the application component "Marked CRM" is an instance of the SBB "Marked PostgreSQL" with the status "approved"
    When Michael opens the catalog of application components
    Then the row of "Marked HR" shows the marker and the row of "Marked CRM" does not
    And the row of "Marked HR" in the shared catalog of the web portal shows the marker

  @US-108 @AC2 @REQ-160
  Scenario: Restricted governance status
    Given the application component "Restricted HR" is an instance of the SBB "Restricted Oracle" with the status "prohibited"
    And the governance status is readable by the role "enterprise-architect" only
    When Michael opens the catalog of application components
    Then a viewer without that role sees neither the notice in the details of "Restricted HR" nor the marker in the catalog
    And an enterprise architect sees both for "Restricted HR"

  @US-108 @AC2 @REQ-128
  Scenario: Override role
    Given the application component "Override HR" is an instance of the SBB "Override Oracle" with the status "prohibited"
    And the governance status is readable by the role "enterprise-architect" only
    And the viewer holds an override role
    Then no property override event is written for the governance status when the viewer opens "Override HR"

  @US-108 @AC3 @REQ-108 @AC3
  Scenario: SBB without ABB in the details
    Given the SBB "Legacy FTP Server" with the status "approved"
    When Michael opens the details of "Legacy FTP Server"
    Then the details show the warning for an SBB without ABB reference
    And the card of "Legacy FTP Server" shows the warning in the library

  @US-108 @AC3
  Scenario: ABB reference added later
    Given the SBB "Later FTP" with the status "approved"
    And the ABB "File Transfer" on the level "organization"
    When Kurt connects "Later FTP" to "File Transfer" by "Implements"
    And Michael opens the details of "Later FTP"
    Then the details show no warning
    And the card of "Later FTP" shows no warning in the library

  @US-108 @AC3
  Scenario: ABB reference deleted
    Given the ABB "Enterprise IAM" on the level "organization"
    And the SBB "Keycloak" implements only the ABB "Enterprise IAM"
    When the ABB "Enterprise IAM" is deleted
    And Michael opens the details of "Keycloak"
    Then the details show the warning for an SBB without ABB reference

  @US-108 @AC3
  Scenario: Not an SBB
    Given the ABB "Identity Provider" on the level "common-systems"
    When Michael opens the details of "Identity Provider"
    Then the details show no warning

  @US-108 @AC2
  Scenario: Continuum model part unset
    Given the application component "Unset HR" is an instance of the SBB "Unset Oracle" with the status "prohibited"
    And the prohibited value of the continuum model is unset
    When Michael opens the details of "Unset HR"
    Then the details show no notice

  @US-108 @AC3
  Scenario: Implements part unset
    Given the SBB "No Implements" with the status "approved"
    And the implements part of the continuum model is unset
    When Michael opens the details of "No Implements"
    Then the details show no warning
