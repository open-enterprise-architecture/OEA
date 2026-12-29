# Spec: openspec metamodel/metamodel-file-import (change us-033-metamodel-file-import)
# Source material: requirements/req/REQ-033-metamodel-import.md, requirements/user-stories/US-033-import-metamodel.md

@US-033 @UC-04 @metamodel @metamodel-file-import
Feature: Import of a metamodel file

  A metamodel administrator imports a file of the metamodel export, sees what it would do
  before anything is written, chooses the entries to take over and imports them in one
  transaction under one batch ID (REQ-033). The own content of the file is editable like
  content entered on the screen.

  Background:
    Given a new instance for the file import with a metamodel administrator and a viewer logged in through the IdP
    And the starter package "oea-starter-togaf-classic" has been imported for the file import

  @REQ-033 @AC1
  Scenario: Five new types of a file are imported with one batch ID
    Given a file of the export with the new types "File A1", "File A2", "File A3", "File A4" and "File A5"
    When the metamodel administrator previews the file
    Then the preview lists the 5 types as "new" and preselected
    When the metamodel administrator imports the preselected entries
    Then the import answers 200 with the batch ID
    And the instance holds the 5 types with the scope "organization"
    And the audit trail holds 5 type imports with the batch ID of the import

  @REQ-033 @AC2
  Scenario: The name of a type of a package is not importable
    Given a file of the export with a new type named "Application Component"
    When the metamodel administrator previews the file
    Then the preview shows the type "Application Component" as "blocked" with the reason "other-package"
    And importing the type "Application Component" is rejected with 422 and nothing is stored

  @REQ-033 @AC3
  Scenario: A syntactically faulty file has no preview
    Given a file "broken.yaml" with the content "format: [oea-metamodel-export"
    When the metamodel administrator previews the file
    Then the preview is rejected with 422 naming a line and a column
    And the audit trail holds no import of the file

  @REQ-033 @AC4
  Scenario: Only the chosen entries are imported
    Given a file of the export with the new types "Chosen 1", "Chosen 2" and "Chosen 3" and the changed type "Existing Type"
    When the metamodel administrator previews the file
    And the metamodel administrator imports the entries "Chosen 1", "Chosen 2" and "Chosen 3"
    Then the import answers 200 with the batch ID
    And the instance holds the type "Chosen 1"
    And the type "Existing Type" still has the abbreviation "OLD"

  @REQ-033 @AC5
  Scenario: Own types of the file are editable
    Given a file of the export with the new type "Editable Type"
    When the metamodel administrator imports the preselected entries
    And the metamodel administrator renames the type "Editable Type" to "Renamed Type"
    Then the rename answers 200

  Scenario: Importing into a locked metamodel
    Given the metamodel accepts imports only
    And a file of the export with the new type "Locked Type"
    When the metamodel administrator imports the preselected entries
    Then the import answers 200 with the batch ID
    And the instance holds the type "Locked Type"

  @ADR-032
  Scenario: Without permission
    Given a file of the export with the new type "Denied Type"
    When the viewer previews the file
    Then the preview is rejected with 403
    And the instance holds no type "Denied Type"
