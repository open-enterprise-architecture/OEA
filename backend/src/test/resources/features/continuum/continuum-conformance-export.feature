# Spec: openspec continuum/conformance-export (us-120-technology-diversity)
# Source material: requirements/user-stories/US-119 (AC2), US-120, REQ-119, REQ-120, UC-20
# The scenarios share the instance of the continuum features. The row limit of 10000 and 10001, the pages of the PDF, the languages, the fonts and
# the audit failure are tested at API level in ContinuumAnalysisExportTests and ExportFontsTests.

@US-119 @US-120 @REQ-119 @REQ-120 @UC-20 @continuum
Feature: Conformance export

  Kurt exports the sections of the analysis as CSV or the whole analysis as a PDF report.

  Background:
    Given an instance of its own with the continuum and the TOGAF package

  @US-119 @AC2
  Scenario: Drift as CSV
    Given the SBB "Ex Oracle" with the status "prohibited"
    And the application component "Ex HR Portal"
    And "Ex HR Portal" is an instance of "Ex Oracle"
    When Kurt exports the "drift" as CSV
    Then the export answers 200
    And the CSV has the columns "Entity, Entity type, Prohibited, Deprecated, TRM deviation, Classified without product, Products, TRM categories"
    And the CSV row of "Ex HR Portal" is "Ex HR Portal, Application Component, yes, no, no, no, Ex Oracle (Prohibited), "
    And the download is named "conformance-drift-<date>.csv"

  @US-119 @AC2
  Scenario: Formula escaped
    Given the SBB "Ex Formula SBB" with the status "prohibited"
    And the application component "=HYPERLINK(x)"
    And "=HYPERLINK(x)" is an instance of "Ex Formula SBB"
    When Kurt exports the "drift" as CSV
    Then the CSV lists the cell "'=HYPERLINK(x)" unchanged

  @US-119 @AC2
  Scenario Outline: Invalid request
    When Kurt requests the export "<query>" accepting "text/csv"
    Then the export answers 400 with a problem body

    Examples:
      | query                    |
      | format=csv               |
      | format=csv&section=other |
      | format=pdf&section=drift |
      | format=xlsx              |
      | format=csv&section=drift&locale=es |

  @US-119 @AC2
  Scenario: PDF report
    Given the export events are counted
    When Kurt exports the PDF report
    Then the PDF starts with the PDF signature
    And the download is named "conformance-report-<date>.pdf"
    And the audit trail holds "continuum.analysis-exported" with the format "pdf" and the scope "repository"

  @US-119 @AC2
  Scenario: Rejected export not audited
    Given the export events are counted
    When Kurt requests the export "format=csv"
    Then the export answers 400
    And no export event is written for the rejected request

  @US-119 @AC2
  Scenario: Without entity:read
    When a portal reader requests the export "format=csv&section=drift"
    Then the export answers 403
