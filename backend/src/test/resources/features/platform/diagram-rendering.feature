# Spec: openspec platform/diagram-rendering-settings and repository/documentation-rendering (us-078-plantuml-drawio)
# Source material: requirements/user-stories/US-072 AC2 AC3, REQ-068, REQ-178 AC1 AC4, owner decisions Q9 and 2026-12-05
# The scenarios share one instance of their own and reset the settings. The rules, the limits and the boundaries are
# covered by the integration tests DiagramRenderingTests and OutboundHttpTests.

@REQ-068 @REQ-178 @US-072 @UC-09 @diagram-rendering
Feature: Diagram rendering settings and PlantUML rendering

  An administrator configures the PlantUML server and the Draw.io editor of the instance. Nothing is preconfigured:
  without a server no PlantUML source leaves the instance, and the server is reached only under the outbound request
  controls.

  Background:
    Given an instance of its own for the diagram rendering with a stub PlantUML server

  Scenario: Nothing is configured by default (Q9)
    When the administrator reads the diagram rendering settings
    Then neither a PlantUML server nor a Draw.io editor is configured and no host is allowed
    And the architect is offered no rendering, and a PlantUML source is answered with 409 and sent nowhere

  Scenario: Configure both
    When the administrator sets the Draw.io editor "https://drawio.example.org" and the stub PlantUML server with its host allowed
    Then the settings are stored with the next version and the audit records "settings.diagram-rendering-changed"
    And the architect is offered PlantUML rendering and the Draw.io editor "https://drawio.example.org"

  Scenario: Stale version
    When the administrator saves the settings with a stale version
    Then the call is rejected with 412 and nothing is stored

  Scenario: Plain HTTP only for an allowed host (REQ-178 AC4)
    When the administrator sets the PlantUML server "http://plantuml:8080" without allowing "plantuml"
    Then the call is rejected with 422 naming "plantumlServerUrl"
    When the administrator sets the PlantUML server "http://plantuml:8080" and allows "plantuml"
    Then the settings are stored with the next version

  Scenario: Rendering through the server (US-072 AC2)
    Given the stub PlantUML server is configured and its host allowed
    When the architect renders the PlantUML source "@startuml\nAlice -> Bob: hi\n@enduml"
    Then the SVG of the server is returned and the server received the source as plain text at "/svg"

  Scenario: Include directive (US-072 AC3)
    Given the stub PlantUML server is configured and its host allowed
    When the architect renders the PlantUML source "@startuml\n!include https://example.org/x.puml\n@enduml"
    Then the call is rejected with 422 naming "source" and the server received nothing

  Scenario: Metadata address (REQ-178 AC1)
    Given the PlantUML server "https://169.254.169.254/" is configured
    When the architect renders the PlantUML source "@startuml\nA -> B\n@enduml"
    Then the rendering fails with 502 and the reason "address-not-allowed" and the server received nothing

  Scenario: Test connection
    When the administrator tests the stub PlantUML server with its host allowed
    Then the test reports success without the server's response
    When the administrator tests the PlantUML server "https://127.0.0.1:1" without allowing hosts
    Then the test reports the reason "address-not-allowed"

  Scenario: Without permission
    When the viewer reads the diagram rendering settings
    Then the call is rejected with 403
