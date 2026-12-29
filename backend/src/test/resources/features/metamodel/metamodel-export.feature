# Spec: openspec metamodel/metamodel-export (change us-078-metamodel-export)
# Source material: requirements/req/REQ-058-export-metamodel.md, requirements/user-stories/US-078-export-metamodel-configuration.md

@US-078 @UC-04 @metamodel
Feature: Export of the metamodel configuration

  A metamodel administrator downloads the metamodel of the instance as YAML or
  JSON, with the origin of every element, so that it can be backed up, kept in
  Git and moved to another instance (REQ-058). Only the content of the
  organization with the packages it needs can be chosen as well.

  Background:
    Given a new instance for the export with a metamodel administrator and a viewer logged in through the IdP
    And the starter package "oea-starter-togaf-classic" has been imported for the export

  @REQ-058 @AC1
  Scenario: Export of the whole metamodel as YAML
    When the metamodel administrator exports the metamodel with "format=yaml"
    Then the export is downloaded as "application/yaml" under a name like "oea-metamodel-acme-corp-<date>.yaml"
    And the file starts with a comment naming the instance "acme-corp"
    And the file holds the metatype "Application Component" with the scope "imported" and the package "oea-starter-togaf-classic"
    And the file holds the metatype "Structuring aid" with the scope "built-in"
    And the audit trail contains an export of the format "yaml" and the content "all"

  @REQ-058 @AC2
  Scenario: Export as JSON holds the same data
    When the metamodel administrator exports the metamodel with "format=json"
    Then the export is downloaded as "application/json" under a name like "oea-metamodel-acme-corp-<date>.json"
    And the JSON file and the YAML file hold the same data

  @REQ-058 @AC5
  Scenario: Export of the own content only
    Given the organization created the entity type "SaaS Application" based on "Application Component"
    When the metamodel administrator exports the metamodel with "content=organization"
    Then the file holds the metatype "SaaS Application" with the scope "organization"
    And the file holds no metatype "Application Component"
    And the file lists the package "oea-starter-togaf-classic"

  Scenario: Unknown format
    When the metamodel administrator exports the metamodel with "format=xml"
    Then the export is rejected with 400 as a problem

  Scenario: Unknown content
    When the metamodel administrator exports the metamodel with "content=own"
    Then the export is rejected with 400 as a problem

  @ADR-032
  Scenario: Reading without permission
    When the viewer exports the metamodel with ""
    Then the export is rejected with 403 and no file is sent
