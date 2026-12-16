# Spec: openspec continuum/content-packages and continuum/imported-building-blocks (us-112-continuum-content-import)
# The scenarios share one instance of their own with the continuum model; the last scenario closes it.

@US-112 @US-113 @US-114 @REQ-112 @REQ-113 @REQ-114 @UC-17 @continuum
Feature: Continuum content packages

  A package of building blocks and TRM categories is previewed and imported; conflicts are skipped by default and
  an invalid package is rejected with its errors.

  Background:
    Given an instance of its own with the continuum model for content packages

  @US-112 @AC1
  Scenario: Preview of the shipped package
    When the metamodel administrator previews the shipped package "oea-trm"
    Then the request succeeds with the preview of "oea-trm" without conflicts
    And no entity of the package "oea-trm" exists

  @US-112 @AC1 @US-114
  Scenario: Import with one click and import again
    When the metamodel administrator imports the shipped package "oea-trm"
    Then the import log shows created entities and no skipped ones
    And the package "oea-trm" is listed as imported in its version
    And every imported ABB is proposed and classified
    And the package "oea-trm" is not offered by the starter packages
    And the TRM tree of the package "oea-trm" has 3 levels
    And the coverage analysis counts 0 approved ABBs and at least 30 ABBs
    When the metamodel administrator imports the shipped package "oea-trm"
    Then the import log shows nothing created and every element skipped
    And the second import of the package changed nothing

  @US-113 @AC1
  Scenario: Upload of a package with an update of the same package
    When the metamodel administrator uploads the package "mini" in version "1.0.0" with the ABB name "Mini Service"
    Then the import log shows 1 created ABB
    When the metamodel administrator uploads the package "mini" in version "1.1.0" with the ABB name "Mini Service Renamed"
    Then the import log shows 1 skipped element
    When the metamodel administrator uploads the package "mini" in version "1.1.0" with the ABB name "Mini Service Renamed" and updates the ABB
    Then the import log shows 1 updated ABB
    And the ABB "Mini Service Renamed" exists

  @US-113 @AC2
  Scenario: Update of an entity that is not updatable
    Given an own ABB with the ID of the element of the package "foreign"
    When the metamodel administrator uploads the package "foreign" in version "1.0.0" with the ABB name "Foreign Service" and updates the ABB
    Then the content package request is rejected with 422 "PACKAGE_UPDATE_NOT_ALLOWED"

  @US-112 @AC2
  Scenario: Cycle in the refinement graph
    When the metamodel administrator uploads a package with a refinement cycle
    Then the request is rejected with 422 "invalid-package" and the error "REFINEMENT_CYCLE" with a line

  @US-112 @AC2
  Scenario: Other file type
    When the metamodel administrator uploads a file named "package.txt"
    Then the content package request is rejected with 422 "UNSUPPORTED_FILE_TYPE"

  @US-112 @AC2
  Scenario: Import without permission
    When the architect imports the shipped package "oea-trm"
    Then the request is answered with status 403

  @US-112 @AC2
  Scenario: Unknown shipped package
    When the metamodel administrator imports the shipped package "no-such-package"
    Then the request is answered with status 404

  @US-114 @AC3 @REQ-114 @AC3
  Scenario: Rollback on a database error
    Given the package "rollback" in version "1.0.0"
    And the package has 50 ABBs numbered with the prefix "Rb"
    And the package names the ABB "Rb 21" "FAULT"
    And the database refuses the entity named "FAULT"
    When the metamodel administrator imports the built package
    Then the request fails with a server error
    And nothing of the package "rollback" is stored

  @US-114 @AC2
  Scenario: Conflict with an own entity
    Given the package "reason-own" in version "1.0.0"
    And the package has the ABB "A"
    And an own ABB has the ID of the element "A"
    When the metamodel administrator previews the built package
    Then the preview lists the conflict "A" as "own"

  @US-114 @AC2
  Scenario: Conflict with an entity of another package
    Given the package "reason-first" in version "1.0.0"
    And the package has the ABB "A"
    When the metamodel administrator imports the built package
    And the package "reason-second" in version "1.0.0"
    And the package uses the IDs of the package "reason-first"
    And the package has the ABB "A"
    And the metamodel administrator previews the built package
    Then the preview lists the conflict "A" as "other-package"

  @US-114 @AC2
  Scenario: Conflict with a deleted entity
    Given the package "reason-deleted" in version "1.0.0"
    And the package has the ABB "A"
    When the metamodel administrator imports the built package
    And the entity of the element "A" is deleted
    And the metamodel administrator previews the built package
    Then the preview lists the conflict "A" as "deleted"

  @US-114 @AC2
  Scenario: Conflict with an entity of another type
    Given the package "reason-type" in version "1.0.0"
    And the package has the ABB "A"
    When the metamodel administrator imports the built package
    And the package has the TRM category "A"
    And the metamodel administrator previews the built package
    Then the preview lists the conflict "A" as "other-type"

  @US-114 @AC2
  Scenario: Conflict with a connection with other ends
    Given the package "reason-ends" in version "1.0.0"
    And the package has the ABB "A"
    And the package has the ABB "B"
    And the package has the ABB "C"
    And the package has the connection "L" of the type "refines" from "A" to "B"
    When the metamodel administrator imports the built package
    And the package has the connection "L" of the type "refines" from "A" to "C"
    And the metamodel administrator previews the built package
    Then the preview lists the conflict "L" as "other-endpoints"

  @US-114 @AC2
  Scenario: Conflict with a blocked entity
    Given the package "reason-blocked" in version "1.0.0"
    And the package has the ABB "A"
    When the metamodel administrator imports the built package
    And the entity of the element "A" has an open issue of a solution
    And the metamodel administrator previews the built package
    Then the preview lists the conflict "A" as "blocked"

  @US-114 @AC2
  Scenario: Updatable conflict and three conflicts that default to Skip
    Given the package "defaults" in version "1.0.0"
    And the package has the ABB "K1"
    And the package has the ABB "K2"
    And the package has the ABB "K3"
    When the metamodel administrator imports the built package
    And the package "defaults" in version "1.1.0"
    And the package has the ABB "K1"
    And the package has the ABB "K2"
    And the package has the ABB "K3"
    And the package has the ABB "K4"
    And the metamodel administrator previews the built package
    Then the preview lists the conflict "K1" as "updatable"
    When the metamodel administrator imports the built package
    Then the import log shows 1 created, 0 updated, 0 unchanged and 3 skipped ABBs
    And the origin of the element "K1" names the version "1.0.0"

  @US-114 @AC2
  Scenario: Update ID that is no conflict
    Given the package "ignored" in version "1.0.0"
    And the package has the ABB "A"
    When the metamodel administrator imports the built package with 10 IDs in the update list
    Then the import log shows 1 created, 0 updated, 0 unchanged and 0 skipped ABBs

  @US-114 @AC2
  Scenario: Update list of exactly 25000 IDs
    Given the package "update-max" in version "1.0.0"
    And the package has the ABB "A"
    When the metamodel administrator imports the built package with 25000 IDs in the update list
    Then the import log shows 1 created, 0 updated, 0 unchanged and 0 skipped ABBs

  @US-114 @AC2
  Scenario: Update list of 25001 IDs
    Given the package "update-over" in version "1.0.0"
    And the package has the ABB "A"
    When the metamodel administrator imports the built package with 25001 IDs in the update list
    Then the request is answered with status 422 and the problem "invalid-package"
    And nothing of the package "update-over" is stored

  @US-114 @AC2
  Scenario: Connection to a skipped foreign entity
    Given the package "skip-end" in version "1.0.0"
    And the package has the ABB "X"
    And the package has the ABB "Y"
    And the package has the connection "R" of the type "refines" from "Y" to "X"
    And an own ABB has the ID of the element "X"
    When the metamodel administrator imports the built package
    Then the import log shows 1 created, 0 updated, 0 unchanged and 1 skipped ABBs
    And the import log lists 1 skipped with the reason "endpoint-skipped"

  @US-114 @AC2
  Scenario: Child of a skipped foreign category
    Given the package "skip-parent" in version "1.0.0"
    And the package has the TRM category "P"
    And the package has the TRM category "C" below "P"
    And an own ABB has the ID of the element "P"
    When the metamodel administrator imports the built package
    Then the import log lists 1 skipped with the reason "parent-skipped"

  @US-114 @AC2
  Scenario: Elements no longer in the package
    Given the package "no-longer" in version "1.0.0"
    And the package has 103 ABBs numbered with the prefix "Nl"
    When the metamodel administrator imports the built package
    And the package "no-longer" in version "1.1.0"
    And the package has the ABB "Nl 1"
    And the package has the ABB "Nl 2"
    And the metamodel administrator previews the built package
    Then the preview names 101 elements no longer in the package and lists 100 names
    When the metamodel administrator imports the built package
    Then the import log names 101 elements no longer in the package and lists 100 names
    And the 103 entities no longer in the package keep the version "1.0.0"

  @US-113 @AC2
  Scenario: Update keeps what the organization added and moves the origin
    Given the package "update-keeps" in version "1.0.0"
    And the package has the TRM category "Cat"
    And the package has the ABB "A"
    And the package has the ABB "B"
    When the metamodel administrator imports the built package
    And the evaluation criteria of the category "Cat" are changed to "Own criteria" by the organization
    And the organization refines the element "A" with an own ABB
    And the entity version of the element "A" is noted
    And the entity version of the element "B" is noted
    And the entity version of the element "Cat" is noted
    And the package "update-keeps" in version "1.1.0"
    And the package has the TRM category "Cat"
    And the package has the ABB "A" named "A renamed"
    And the package has the ABB "B"
    And the metamodel administrator imports the built package updating "A,B,Cat"
    Then the import log shows 0 created, 1 updated, 1 unchanged and 0 skipped ABBs
    And the entity of the element "A" is named "A renamed"
    And the entity version of the element "A" is "higher" than noted
    And the entity version of the element "B" is "the same" than noted
    And the origin of the element "A" names the version "1.1.0"
    And the origin of the element "B" names the version "1.1.0"
    And the evaluation criteria of the category "Cat" are "Own criteria"
    And the own refinement of the element "A" still exists

  @US-113 @AC2
  Scenario: Skip keeps the origin and a downgrade is allowed
    Given the package "downgrade" in version "2.0.0"
    And the package has the ABB "A" named "Newest"
    When the metamodel administrator imports the built package
    And the package "downgrade" in version "1.0.0"
    And the package has the ABB "A" named "Oldest"
    And the metamodel administrator imports the built package
    Then the origin of the element "A" names the version "2.0.0"
    And the entity of the element "A" is named "Newest"
    When the metamodel administrator imports the built package updating "A"
    Then the origin of the element "A" names the version "1.0.0"
    And the entity of the element "A" is named "Oldest"

  @US-111 @AC1
  Scenario: Imported content stays read-only and an unused external ID creates an own entity
    Given the package "readonly" in version "1.0.0"
    And the package has the ABB "A" named "Read only A"
    And the package has the ABB "Unused" named "Unused"
    When the metamodel administrator imports the built package
    And the architect renames the entity of the element "A" to "Renamed A" in a batch
    Then the content package request is rejected with 422 "IMPORTED_READ_ONLY"
    When the architect writes an entity with the unused external ID of the element "Fresh" named "Own fresh ABB"
    Then the entity "Own fresh ABB" is an own entity

  @US-114 @AC3
  Scenario: One batch ID and the rejected import audited
    Given the package "audited" in version "1.0.0"
    And the package has the ABB "A"
    And the package has the ABB "B"
    When the metamodel administrator imports the built package
    Then one batch ID is on the import event and on every entity event of the import
    When the architect with the permission to change the metamodel uploads a package with a refinement cycle
    Then the rejected import is audited as "continuum.package-rejected"
    And the preview of the package was not audited as rejected

  @US-112 @AC2
  Scenario Outline: Operation without the permission to change the metamodel
    When the architect calls "<operation>" without the permission to change the metamodel
    Then the request is answered with status 403

    Examples:
      | operation                      |
      | listContinuumPackages          |
      | previewShippedContinuumPackage |
      | importShippedContinuumPackage  |
      | previewContinuumPackage        |
      | importContinuumPackage         |

  @US-114 @AC3
  Scenario: Concurrent imports of the same package
    Given the package "concurrent" in version "1.0.0"
    And the package has 200 ABBs numbered with the prefix "Cc"
    When the metamodel administrator imports the built package twice at the same time
    Then both imports are answered with status 200 and together create 200 ABBs once
