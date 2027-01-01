# US-178: Write a Document Together

**ID**: US-178
**Story Points**: 21
**Status**: done
**Sprint**: S22
**Implementation**: OpenSpec change `us-178-document-co-editing` (change 8a of S22, owner decisions 2026-12-25)

## Story

As Michael – Solution Architect, I want to write a chapter of a documentation at the same time as my colleagues and see where they are writing, so that we finish an architecture document in one session instead of passing it around.

## Reference

**Use Case**: [UC-24: Collaborate on the architecture in real time](../use-cases/UC-24-collaborate-in-real-time.md) (A2), [UC-09: Document an Entity in a Structured Way](../use-cases/UC-09-document-solution-architecture-arc42.md)
**Persona**: [SH-04: Michael – Solution Architect](../../business-analysis/stakeholders/SH-04-michael-solution-architect.md)
**Requirements**: [REQ-199: Concurrent editing with automatic merge](../req/REQ-199-co-editing-automatic-merge.md), [REQ-197: Presence and pointers](../req/REQ-197-presence-and-pointers.md), [REQ-202: Latency and scale](../req/REQ-202-collaboration-latency-scale.md), [REQ-203: Authorization and audit of collaboration sessions](../req/REQ-203-collaboration-security.md), [REQ-130: Accessibility WCAG 2.1 Level AA](../req/REQ-130-wcag-accessibility.md)
**ADR**: [ADR-047: Architecture of real-time collaboration](../../adrs/ADR-047-real-time-collaboration.md)

## Acceptance Criteria

**AC1** (Same chapter):

- Given: Michael and Anna have the chapter "Quality Goals" of "CRM" open
- When: both type in the same paragraph at the same time
- Then: both see the same text, which holds every character of both

**AC2** (Saved continuously):

- Given: Michael writes in a chapter
- When: he pauses, changes the chapter or closes the tab
- Then: his text is saved without a "Save" button, and the page says "Saved"

**AC3** (Versions per person):

- Given: Michael writes for 5 minutes with short pauses, and Anna writes in the same chapter meanwhile
- When: the versions of the chapter are opened
- Then: there is one version by Michael and one by Anna, not one per save

**AC4** (Who is where):

- Given: Michael and Anna have the same document open
- When: Anna writes, selects text or moves her mouse pointer in the chapter Michael sees
- Then: Michael sees her text cursor, her selection and her pointer with her name in her colour, and the chapter tree marks the chapter she is in

**AC5** (Undo):

- Given: Michael and Anna wrote in the same chapter
- When: Michael undoes
- Then: only his own last change is undone

**AC6** (Structure and title):

- Given: Michael and Anna have the same document open
- When: Anna adds, moves, renames or deletes a chapter
- Then: Michael's chapter tree follows without a reload; if she deletes the chapter he is writing in, he is told so by name and can copy his text

**AC7** (Changed elsewhere):

- Given: Michael is writing in a chapter
- When: Anna restores an earlier version of it
- Then: Michael sees the restored text, and what he typed at that moment is kept in it

**AC8** (Short interruption):

- Given: Michael loses the connection while he writes
- When: he keeps writing and the connection returns while the page is open
- Then: his text and that of the others are merged as in AC1

**AC9** (Access):

- Given: Franz may read the document but not change it, and Michael may change it
- When: both have it open, and Michael then loses the permission
- Then: Franz follows the text live without editing; Michael can no longer write within 5 seconds, and nothing he sends after that is stored

**AC10** (Solutions):

- Given: a solution document in "CRM Renewal"
- When: two persons with `solution:write` write in it, and the solution goes live
- Then: AC1 to AC9 hold as in the repository, the text goes live as last saved, and the document is read-only for both; a person whose last words were not saved yet is told so and can copy them

**AC11** (Collaboration switched off):

- Given: the operator has switched the collaboration off
- When: Michael changes a chapter
- Then: he saves it with "Save" as before, and a stale save offers "Reload"

## Technical Notes

- Owner decisions 2026-12-25: text is saved continuously and "Save" disappears; versions arise per person as in diagrams (2 minutes idle, 15 minutes at most, or on leaving; the setting of SCR-038 applies to both); text cursor and selection **and** mouse pointers are shown; writing offline is kept on the device (US-179, change 8b); with the collaboration switched off, "Save" stays as a fallback; readers see the pointers and the chapters of the others, not their text cursors and selections
- Affected components: SCR-069 in the repository and in a solution; not the merge window SCR-070 and not the web portal, which show the saved text; readers see the pointers of the others over the read view, not their text cursors
- API endpoints: two WebSocket operations, for the repository document and for the solution document
- Database changes: open and closed chapter versions, the shared state of a chapter

## Definition of Done

- [ ] Acceptance criteria met
- [ ] Code review by a second person
- [ ] Tests written (unit, integration, story)
- [ ] Documentation updated (manual)

## Dependencies

- Waiting for: US-162, US-168, US-173
- Blocks: US-179 (writing a document offline, change 8b)
