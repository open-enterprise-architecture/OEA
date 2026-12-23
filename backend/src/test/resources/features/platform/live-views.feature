# Spec: openspec platform/event-stream, platform/live-views, identity/sessions
# Source material: requirements/user-stories/US-167-live-views.md; REQ-198, REQ-202, REQ-203, REQ-165; UC-24; ADR-047

@US-167 @UC-24 @platform
Feature: Live views

  Open catalogs, dashboards and entity details learn of committed changes of
  others through the event stream, which carries identifiers only. The
  application reads the content again through the REST API, so permissions
  and property visibility apply.

  Background:
    Given an instance with the starter package and catalog users logged in through the IdP
    And the viewer has an open event stream

  @REQ-198 @AC1
  Scenario: A changed entity is announced within two seconds
    When the architect creates the application component "SAP ERP"
    Then the stream of the viewer announces the entity and its entity type within 2 seconds
    And the announcement contains neither the name "SAP ERP" nor any value

  @REQ-198 @AC1
  Scenario: A shared catalog is announced
    When the architect creates a shared catalog
    Then the stream of the viewer announces the catalog

  @REQ-198 @AC2
  Scenario: A shared dashboard is announced
    When the architect creates a shared dashboard
    Then the stream of the viewer announces the dashboard

  @REQ-203 @AC7
  Scenario: A personal dashboard of another person is not announced
    When the architect creates a personal dashboard
    Then the stream of the viewer announces nothing

  @REQ-203 @AC7
  Scenario: A rejected change is not announced
    When the viewer tries to create the application component "Not allowed"
    Then the stream of the viewer announces nothing

  @REQ-165 @REQ-164 @AC9
  Scenario: The session of an open stream ends as without live updates
    Given a second session of the viewer has an open event stream
    When that session is revoked
    Then the second stream receives "session_ended" and closes within 5 seconds
