# Spec: openspec continuum/imported-building-blocks (us-108-sbb-governance-protection)
# Source material: requirements/user-stories/US-111 (AC1, AC2), REQ-111, ADR-002, ADR-049, UC-17 A5, BR-01
# Nothing in the product marks an entity as imported before the content import of S21: the steps mark entities by SQL, as
# the import will. The scenarios share one instance of their own; the last scenario closes it (see ContinuumSteps).

@US-111 @REQ-111 @UC-17 @continuum
Feature: Imported building blocks

  The package content of an imported building block is read-only; the organization's own values, its documentation and
  its own connections stay writable.

  Background:
    Given an instance of its own with the continuum and the TOGAF package

  @US-111 @AC1
  Scenario: Imported building block
    Given the ABB "Identity Provider" on the level "common-systems"
    And the ABB "Identity Provider" is imported from the package "TOGAF 10 TRM" in version "10.0.0"
    Then the details of "Identity Provider" name the package "TOGAF 10 TRM" in version "10.0.0"

  @US-111 @AC1
  Scenario: Own building block
    Given the ABB "Enterprise IAM" on the level "organization"
    Then the details of "Enterprise IAM" name no package

  @US-111 @AC1 @REQ-111 @AC1
  Scenario: Rename in a batch
    Given the ABB "Rename IdP" on the level "common-systems"
    And the ABB "Rename IdP" is imported from the package "TOGAF 10 TRM" in version "10.0.0"
    When Kurt renames the imported ABB "Rename IdP" to "IdP" in an atomic batch
    Then the request is rejected with 422 "IMPORTED_READ_ONLY" naming "entities[0]"
    And the ABB "Rename IdP" is still named "Rename IdP"

  @US-111 @AC1
  Scenario: Package property value in a batch
    Given the ABB "Maturity IdP" on the level "common-systems"
    And the ABB "Maturity IdP" is imported from the package "TOGAF 10 TRM" in version "10.0.0"
    When Kurt changes the maturity level of the imported ABB "Maturity IdP" in a batch
    Then the item fails with "IMPORTED_READ_ONLY"

  @US-111 @AC1
  Scenario: Deletion
    Given the ABB "Delete IdP" on the level "common-systems"
    And the ABB "Delete IdP" is imported from the package "TOGAF 10 TRM" in version "10.0.0"
    When Kurt deletes "Delete IdP"
    Then the request is rejected with 422 "IMPORTED_READ_ONLY" naming "entityId"
    And "Delete IdP" stays active

  @US-111 @AC1
  Scenario: Deletion of an own parent
    Given the ABBs "Security Domain" and "Child IdP" on the level "common-systems"
    And the imported ABB "Child IdP" is a child of the own ABB "Security Domain"
    And the ABB "Child IdP" is imported from the package "TOGAF 10 TRM" in version "10.0.0"
    When Kurt deletes "Security Domain"
    Then the request is rejected with 422 "IMPORTED_READ_ONLY" naming "entityId"
    And "Security Domain" stays active

  @US-111 @AC1
  Scenario: Imported connection deleted
    Given the ABBs "MFA IdP" and "Conn IdP" on the level "common-systems"
    And "MFA IdP" refines "Conn IdP"
    And the connection "MFA IdP refines Conn IdP" is imported from "TOGAF 10 TRM"
    When Kurt deletes the connection "MFA IdP refines Conn IdP"
    Then the request is rejected with 422 "IMPORTED_READ_ONLY" naming "entityId"
    And "MFA IdP refines Conn IdP" stays active

  @US-111 @AC1
  Scenario: Parent change
    Given the ABBs "Move IdP" and "Move Target" on the level "common-systems"
    And the ABB "Move IdP" is imported from the package "TOGAF 10 TRM" in version "10.0.0"
    When Kurt moves the imported ABB "Move IdP" below the ABB "Move Target"
    Then the request is rejected with 422 "IMPORTED_READ_ONLY" naming "entityId"

  @US-111 @AC1
  Scenario: Version restore
    Given the ABB "Restore IdP" on the level "organization"
    And the imported ABB "Restore IdP" whose first version had the description "First description"
    When Kurt restores version 1 of "Restore IdP"
    Then the request is rejected with 422 "nothing-to-restore"

  @US-111 @AC1
  Scenario: Partial restore of a locked field
    Given the ABB "Partial IdP" on the level "organization"
    And the imported ABB "Partial IdP" whose first version had the description "First description"
    When Kurt selects the description of "Partial IdP" in a partial restore
    Then the request is rejected with 422 "IMPORTED_READ_ONLY" naming "fields"

  @US-111 @AC1
  Scenario: Undeletion
    Given the ABB "Directory Service" on the level "common-systems"
    And the deleted ABB "Directory Service" is imported from "TOGAF 10 TRM"
    When Kurt restores the deleted entity "Directory Service"
    Then the request is rejected with 422 "IMPORTED_READ_ONLY" naming "entityId"
    And "Directory Service" stays deleted

  @US-111 @AC1
  Scenario: Solution deltas
    Given the ABB "Delta IdP" on the level "common-systems"
    And the ABB "Delta IdP" is imported from the package "TOGAF 10 TRM" in version "10.0.0"
    When Michael captures a delta modified of the description and then a delta retiring of the imported ABB "Delta IdP" in a solution
    Then the request is rejected with 422 "IMPORTED_READ_ONLY" naming "entityId"

  @US-111 @AC1 @AC2
  Scenario: Locked and organization value together
    Given the organization mapped its own property "Owner" to the ABB type
    And the ABB "Together IdP" on the level "organization"
    And the ABB "Together IdP" is imported from the package "TOGAF 10 TRM" in version "10.0.0"
    When Kurt changes "Owner" to "IAM Team" and renames the imported ABB "Together IdP" in one batch item
    Then the item fails with "IMPORTED_READ_ONLY"
    And the value "Owner" of "Together IdP" is "-"

  @US-111 @AC1
  Scenario: Unchanged upsert
    Given the ABB "Same IdP" on the level "organization"
    And the ABB "Same IdP" is imported from the package "TOGAF 10 TRM" in version "10.0.0"
    When a batch upserts the imported ABB "Same IdP" with its current name, description and values
    Then the item succeeds without a new version

  @US-111 @AC2 @REQ-111
  Scenario: Organization property filled
    Given the organization mapped its own property "Owner" to the ABB type
    And the ABB "Owner IdP" on the level "organization"
    And the ABB "Owner IdP" is imported from the package "TOGAF 10 TRM" in version "10.0.0"
    When Kurt sets "Owner" of the imported ABB "Owner IdP" to "IAM Team" in a batch
    Then the value "Owner" of "Owner IdP" is "IAM Team"

  @US-111 @AC2
  Scenario: Own refinement of an imported ABB
    Given the ABB "Refined IdP" on the level "common-systems"
    And the ABB "Refined IdP" is imported from the package "TOGAF 10 TRM" in version "10.0.0"
    When Kurt creates the ABB "Enterprise IAM Own" refining the imported ABB "Refined IdP"
    Then the answer is 201 and the connection "Enterprise IAM Own refines Refined IdP" is own

  @US-111 @AC2
  Scenario: Own entity with a connection to an imported one deleted
    Given the ABB "Target IdP" on the level "common-systems"
    And the ABB "Target IdP" is imported from the package "TOGAF 10 TRM" in version "10.0.0"
    And the SBB "Keycloak Own" implements only the ABB "Target IdP"
    When Kurt deletes the own SBB "Keycloak Own"
    Then the building block answer is 200

  @US-111 @AC2
  Scenario: Retirement of an own entity connected to an imported one
    Given the ABB "Retire IdP" on the level "common-systems"
    And the ABB "Retire IdP" is imported from the package "TOGAF 10 TRM" in version "10.0.0"
    And the SBB "Retire SBB" implements only the ABB "Retire IdP"
    When Michael captures a delta retiring of the own SBB "Retire SBB" in a solution
    Then the delta is stored

  @US-111 @AC2
  Scenario: Documentation of an imported entity
    Given the ABB "Documented IdP" on the level "common-systems"
    And the ABB "Documented IdP" is imported from the package "TOGAF 10 TRM" in version "10.0.0"
    When Kurt, holding the permission to write entities, starts the documentation of the imported ABB "Documented IdP" and saves a chapter
    Then the chapter is stored
