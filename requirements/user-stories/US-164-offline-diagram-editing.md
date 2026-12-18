# US-164: Keep Editing a Diagram While Offline

**ID**: US-164
**Story Points**: 21
**Status**: done
**Sprint**: S22
**Implementation**: OpenSpec change `us-164-offline-diagram-editing` (change 4 of S22; owner decisions 2026-12-18 on storage, conflicts, copies and duration)

## Story

As Franz – Junior Domain Architect, I want to keep editing a diagram when my connection drops and have my changes merged when it returns, so that a train ride or a flaky workshop network costs me no work and does not overwrite what my colleagues changed meanwhile.

## Reference

**Use Case**: [UC-24: Collaborate on the architecture in real time](../use-cases/UC-24-collaborate-in-real-time.md) (exception flow E1)
**Persona**: [SH-01: Franz – Junior Domain Architect](../../business-analysis/stakeholders/SH-01-franz-junior-domain-architect.md)
**Requirements**: [REQ-199: Concurrent editing with automatic merge](../req/REQ-199-co-editing-automatic-merge.md) (AC4), [REQ-203: Authorization and audit of collaboration sessions](../req/REQ-203-collaboration-security.md), [REQ-130: Accessibility WCAG 2.1 Level AA](../req/REQ-130-wcag-accessibility.md)
**ADR**: [ADR-047: Architecture of real-time collaboration](../../adrs/ADR-047-real-time-collaboration.md)

## Acceptance Criteria

**AC1** (Editing offline):

- Given: Franz edits "CRM migration – target state"
- When: his connection drops
- Then: he keeps moving, adding and renaming shapes, the canvas shows "Offline – N changes kept on this device", and the others see his pointer disappear

**AC2** (Merged on reconnect):

- Given: Franz moved "ERP" and added "Billing" while offline for 2 minutes, and Kurt meanwhile renamed "CRM System"
- When: Franz's connection returns
- Then: Franz's move and "Billing" are saved, Kurt's rename stays, and both see the same diagram

**AC3** (Online wins per element):

- Given: Franz renamed "ERP" to "ERP Core" while offline, and Kurt meanwhile moved "ERP"
- When: Franz's connection returns
- Then: Kurt's change of "ERP" stays, Franz's rename is not applied, and Franz finds it in the list "Changes not applied" with Kurt's name, his own value and the current value

**AC4** (Apply or discard from the list):

- Given: the list "Changes not applied" holds Franz's rename of "ERP" and his move of "Legacy CRM", which Kurt deleted from the repository meanwhile
- When: Franz chooses "Apply" for both
- Then: "ERP" is renamed to "ERP Core", "Legacy CRM" is created anew as a new entity with Franz's values at his position, and the list is empty; "Discard" removes an entry without a change

**AC5** (Survives a reload):

- Given: Franz made changes offline
- When: he closes the browser, opens it again, logs in and opens the diagram
- Then: his changes are merged as in AC2 and AC3

**AC6** (Encrypted on the device):

- Given: Franz made changes offline
- When: the storage of the browser is read without Franz's login
- Then: it holds no name, value or position of the diagram in readable form

**AC7** (Logout):

- Given: Franz has changes kept on this device
- When: he logs out
- Then: he is told how many changes would be lost and can cancel; after the logout nothing of them remains on the device

**AC8** (Limit):

- Given: Franz has 5,000 changes kept offline
- When: he makes one more
- Then: the change is not made, and the canvas says that the limit of changes without connection is reached

**AC9** (Reader):

- Given: Anna may only read the diagram
- When: her connection drops
- Then: her canvas stays read-only and nothing is kept on her device

**AC10** (Undo offline, owner decision 2026-12-18):

- Given: Franz moved "ERP" while live, then lost his connection and added "Billing" offline
- When: he presses Ctrl+Z twice, and his connection returns after Kurt moved "ERP" meanwhile
- Then: "Billing" is gone without anything sent, "ERP" is back at Franz's earlier position on his canvas, and on reconnect that undo is listed in "Changes not applied" with Kurt's name; a deletion from the repository confirmed before the loss stays not undoable, one made offline is undone locally

**AC11** (Add existing and delete from the repository offline, owner decision 2026-12-18):

- Given: Franz is offline without network
- When: he adds "SAP BW", which he found in an earlier search of the page, and deletes "Legacy CRM" from the repository
- Then: "Add existing" lists only the entities known on the page and says so; the deletion shows the last preview read, or says that the effects are checked at the merge; on reconnect the shape is added and the deletion is applied with the checks of a deletion, or, without a preview, applied only after Franz confirms the current preview; an entity changed or deleted by another person meanwhile goes to the list "Changes not applied"
- And: from the moment Franz chooses "Delete from repository" offline until the deletion is applied, rejected or cancelled, "Legacy CRM" has a pending deletion on his page: its shapes and the edges of its connections are gone from the canvas, "Add existing" lists it greyed out with "Deletion pending" and cannot select it, it cannot be chosen as a connection target or parent, and entity lists of the application on his device show it greyed out with "Deletion pending"; a deletion that is cancelled or rejected makes it usable again

## Technical Notes

- Affected components: session client, canvas, undo history, "Add existing" and "Delete from repository" dialogs of SCR-021, a replay message of the collaboration session, an endpoint for the key of the device storage, logout, manual
- Conflict granularity (owner decision 2026-12-18): in diagrams per element – an entity with its shapes, a connection with its edges, a hierarchy line; in the other views (entity forms, catalogs, documents; changes 7 and 8 of S22) per attribute, as git merges lines
- Storage (owner decision 2026-12-18): IndexedDB of the browser, encrypted with AES-GCM under a key the server derives per person and hands out only to the logged-in person with `entity:write`
- Duration (owner decision 2026-12-18): as long as the login is valid, and after a new login of the same person; at most 5,000 changes
- API endpoints: messages of `getDiagramCollaboration`, a new operation for the offline key
- Database changes: none
- Online wins (owner decision 2026-12-18): a group is not applied when another person changed or removed one of its elements in the diagram since the base, or changed or deleted its entity or connection outside the diagram after it
- Security: the key is never stored on the device; logout deletes the store; a replay is checked like every operation (permission, limits, rate); the current values reported for a conflict are filtered per participant

## Definition of Done

- [ ] Acceptance criteria met
- [ ] Code review by a second person
- [ ] Tests written (unit, integration, story)
- [ ] Documentation updated (manual)
