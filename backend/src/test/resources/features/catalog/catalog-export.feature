# Spec: openspec catalog/catalog-export (US-181)
# Source material: requirements/user-stories/US-181-export-catalog-as-csv.md; REQ-227, REQ-175; UC-06, UC-08; ADR-033

@US-181 @UC-06 @catalog
Feature: Export a catalog as CSV

  A holder of entity:read exports the result of a catalog as a CSV file with
  the shown columns and all rows; a reader of the web portal exports shared
  catalogs. Every export is audited, and a rejected one writes no event.

  Background:
    Given an instance with the starter package and catalog users logged in through the IdP
    And the portal reader and a person without role are logged in through the IdP
    And an export catalog "Data Flow Overview" with the applications "Zeta", "Alpha", "CRM", "Legacy CRM"

  @REQ-227
  Scenario: Filtered and sorted
    When the enterprise architect exports the export catalog with "sort=name:desc&filter=name:neq:Zeta"
    Then the export file has the header "Name" and the rows "Legacy CRM", "CRM", "Alpha" in this order
    And the export file is UTF-8 with a byte order mark, CRLF line ends and the name of the catalog in its file name

  @REQ-227
  Scenario: Formula neutralized
    Given the export application "=1+1" exists
    When the enterprise architect exports the export catalog with "filter=name:eq:=1+1"
    Then the export file has the header "Name" and the rows "'=1+1" in this order

  @REQ-227
  Scenario: Empty result
    When the enterprise architect exports the export catalog with "filter=name:eq:Nobody"
    Then the export file has the header "Name" and no row

  @REQ-227
  Scenario: Invalid request
    When the enterprise architect exports the export catalog with "filter=unknown:eq:x"
    Then the export is answered with 400 naming "filter"
    And no "catalog.exported" event names the export catalog

  @REQ-227
  Scenario Outline: Language of the file
    When the enterprise architect exports the export catalog with "locale=<locale>"
    Then the export is answered with <status>

    Examples:
      | locale | status |
      | de     | 200    |
      | en     | 200    |
      | es     | 400    |

  @REQ-227
  Scenario: German header
    When the enterprise architect exports the export catalog with "locale=de&filter=name:eq:CRM"
    Then the export file has the header "Name" and the rows "CRM" in this order

  @REQ-227
  Scenario: Deleted rows need entity:restore
    Given the export application "Legacy CRM" is deleted
    When the enterprise architect exports the export catalog with "includeDeleted=true&sort=name:asc"
    Then the export file has the header "Name,Deleted" and a deleted row "Legacy CRM"
    When the viewer exports the export catalog with "includeDeleted=true"
    Then the export is answered with 403

  @REQ-175
  Scenario: Audited export
    When the enterprise architect exports the export catalog with ""
    Then one "catalog.exported" audit event names the export catalog with channel "catalog" and 4 rows

  @REQ-227
  Scenario: Portal reader
    When the portal reader exports the export catalog through the portal with "sort=name:asc"
    Then the export file has the header "Name" and the rows "Alpha", "CRM", "Legacy CRM", "Zeta" in this order
    And one "catalog.exported" audit event names the export catalog with channel "portal" and 4 rows

  @REQ-227
  Scenario: Portal rights only on the client export
    When the portal reader exports the export catalog with ""
    Then the export is answered with 403

  @REQ-227
  Scenario: Personal catalog
    Given the enterprise architect has created the catalog "Export Private" with scope "personal"
    When the portal reader exports the catalog "Export Private" through the portal
    Then the export is answered with 404
