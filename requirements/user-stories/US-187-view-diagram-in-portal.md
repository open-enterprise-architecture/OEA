# US-187: View Diagrams in the Web Portal

**ID**: US-187
**Story Points**: 8
**Status**: done
**Sprint**: S29

## Story

As Anna – business analyst, I want to open the diagrams of the repository in the web portal, so that I see how the elements are related without working in the application.

## Reference

**Use Case**: [UC-10: Model Business Processes According to BPMN 2.0](../use-cases/UC-10-model-business-processes.md)
**Persona**: [SH-08: Anna – Business Analyst](../../business-analysis/stakeholders/SH-08-anna-business-analyst.md)
**Requirements**: [REQ-242: Release of content for the web portal](../req/REQ-242-release-for-web-portal.md), [REQ-063: n-Connection canvas rendering (3-dot indicator + connection panel)](../req/REQ-063-n-connection-canvas-rendering.md), [REQ-077: Assign roles, organizational units and persons to process elements](../req/REQ-077-role-orgunit-person-process-assignment.md), [REQ-081: BPMN DataObject integration and process data lineage](../req/REQ-081-bpmn-dataobject-process-lineage.md)

## Acceptance Criteria

**AC1** (List):

- Given: the repository is released
- When: Anna opens the portal
- Then: she finds the diagrams of the repository by name on the start page and in the explorer

**AC2** (View):

- When: she opens a diagram
- Then: it is drawn read-only, with pan and zoom and without any action that changes data

**AC3** (Select and open):

- When: she clicks a shape, and then double-clicks it
- Then: the properties panel shows the entity, and then the entity view opens in a new tab

**AC4** (N-connections):

- Given: a shape has connections that are not drawn
- Then: the indicator of US-066 and its panel of US-067 are available read-only

**AC5** (Responsible person):

- Given: a task has a responsible person
- Then: the avatar and its tooltip are shown as in the application (US-076)

**AC6** (Not released):

- When: the repository is not released
- Then: no diagram is listed, and its address answers "not found"

## Technical Notes

- Screen SCR-052; API endpoint `getPortalDiagramView` exists, the list is new
- Assumptions: a click selects and a double click opens the entity in a new tab, as everywhere in the portal; comments are not shown

## Owner Decisions

- 2027-01-01: no release per diagram; a diagram is shown when its repository is released ([REQ-242](../req/REQ-242-release-for-web-portal.md))

## Implementation

- Implemented by: OpenSpec change `us-187-portal-diagrams`
- Verification status: verified
- AC4: the indicator belongs to a connection of the diagram that has further connections, as in US-066
