# US-188: Release a Solution or a Plateau for the Web Portal

**ID**: US-188
**Story Points**: 13
**Status**: accepted
**Sprint**: S31b

## Story

As Michael – solution architect, I want to release my solution or a plateau for the web portal, so that stakeholders see the planned state before it goes live.

## Reference

**Use Case**: [UC-05: Describe the Architecture Vision of a Change Initiative](../use-cases/UC-05-describe-architecture-vision.md)
**Persona**: [SH-04: Michael – Solution Architect](../../business-analysis/stakeholders/SH-04-michael-solution-architect.md)
**Requirements**: [REQ-242: Release of content for the web portal](../req/REQ-242-release-for-web-portal.md)

## Acceptance Criteria

**AC1** (Release a solution):

- Given: Michael holds `solution:write`
- When: he releases the solution
- Then: the portal shows its catalogs, entities and diagrams in the planned state; other solutions stay hidden

**AC2** (Release a plateau):

- Given: a person holds `entity:write`
- When: they release a plateau
- Then: the portal shows its content

**AC3** (Notes):

- When: the notes of the solution or the plateau are released too
- Then: its diagrams are shown with the sticky notes, otherwise without

**AC4** (Start values and permission):

- Given: a new solution or plateau
- Then: neither its content nor its notes are released; without the permission a release is rejected with 403

**AC5** (Audit):

- When: a release changes
- Then: it is audited with old and new values

## Technical Notes

- Starts after S31, in which diagrams begin to belong to a solution; the business details (how the portal tells the planned state from the repository) go to the owner at the start of the sprint

## Owner Decisions

- 2027-01-01: release per solution and plateau, notes on the same level, both off by default; whoever may edit the solution or the plateau may release it
