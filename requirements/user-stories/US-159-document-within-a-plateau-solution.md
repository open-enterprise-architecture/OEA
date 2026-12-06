# US-159: Document Within a Plateau Solution

**ID**: US-159
**Story Points**: 8
**Status**: in-progress
**Sprint**: S19
**Implementation**: OpenSpec change `us-071-plateau-documentation` – the documentation in solutions that target a plateau (copied from the document of a predecessor-plateau solution, with the author's choice between several), the entities a predecessor proposes, the orphaned documents with their reassignment, the predecessor notice, and the plateau go-live applying the documents in order with the merge window SCR-070 against the state at their turn (AC1–AC6)

## Story

As Michael – Solution Architect, I want to document an entity inside a solution of a plateau, building on the documentation of the solutions of the plateau before it, and have the plateau go-live apply the documents of all its solutions in order, so that the documentation of a planned state follows the architecture it plans.

## Reference

**Use Case**: [UC-09: Document an Entity in a Structured Way](../use-cases/UC-09-document-solution-architecture-arc42.md); [UC-11: Define Architecture Plateau and Put It into Production](../use-cases/UC-11-define-plateau-and-go-live.md) (plateau go-live)
**Persona**: [SH-04: Michael – Solution Architect](../../business-analysis/stakeholders/SH-04-michael-solution-architect.md)
**Requirements**: [REQ-206: Documentation in solutions](../req/REQ-206-documentation-in-solutions.md), [REQ-088](../req/REQ-088-go-live-atomic-transition.md)

## Acceptance Criteria

**AC1** (Copy from the predecessor and the choice):

- Given: "CRM Replacement" and "ERP Extension" of "Target 2027" both have a document of "CRM", and Michael holds `solution:write`
- When: Michael chooses "Edit in this solution" in "Analytics Platform" of "Target 2028" (basis predecessor)
- Then: a dialog lists both documents with solution, last change and changed chapters, he chooses one, and the solution document is a copy of it; with one candidate it is copied without a choice, with none the repository document is copied

**AC2** (Proposed entity of a predecessor):

- Given: "CRM Replacement" proposes the entity "Salesforce" with a document
- When: Michael documents "Salesforce" in "Analytics Platform", and "Target 2027" goes live
- Then: the document of "Analytics Platform" belongs to the created entity "Salesforce"

**AC3** (Notice):

- Given: "Analytics Platform" copied the document of "CRM Replacement"
- When: "CRM Replacement" saves "Risks" afterwards
- Then: the document of "Analytics Platform" shows "Changed in CRM Replacement since the copy", naming "Risks", and nothing is blocked

**AC4** (Plateau go-live and conflict):

- Given: "CRM Replacement" and "ERP Extension" of "Target 2027" both changed "Quality Goals" of "CRM"
- When: Kurt takes "Target 2027" live
- Then: the go-live stops with a documentation conflict for "ERP Extension" with the origin "CRM Replacement", listed per solution with "Resolve", and nothing changes

**AC5** (Resolution against the other solution):

- When: Michael resolves the conflict in SCR-070, which shows the merge of the copied text, the text of "CRM Replacement" and his own, headed "CRM Replacement" instead of "Repository"
- Then: the resolution names the state it merged against, a changed state gives 409 and keeps the conflict, and after the resolution the go-live applies the merged text

**AC6** (No longer in the baseline):

- Given: "CRM Replacement" removes the proposal "Salesforce" that "Analytics Platform" documented
- When: Michael opens the document of "Analytics Platform"
- Then: it is kept as "No longer in the baseline", read-only, not applied at the go-live, and he can discard it or assign it to another entity

## Technical Notes

- Owner decisions 2026-12-05: an entity a predecessor-plateau solution proposes is documentable; a conflict between two solutions of a plateau is resolved in the merge window, solution against solution; a plateau solution copies from the predecessor state; with several predecessor versions the author chooses one at the start; the changes of the source after the copy show a notice, and the merge happens at the go-live
- Owner decisions 2026-12-06: removing a predecessor's delta `new` keeps the documents of later solutions as orphaned documents, which do not block the removal; chapters copied from a source that never goes live are taken over at the go-live; an orphaned document can be reassigned

## Definition of Done

- [ ] Acceptance criteria met
- [ ] Code review by a second person
- [ ] Tests written (unit, integration where applicable)
