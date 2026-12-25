# US-169: Save Changes of a Solution While Offline

**ID**: US-169
**Story Points**: 13
**Status**: done
**Sprint**: S22
**Implementation**: OpenSpec change `us-169-offline-solution-saving` (change 7c of S22, owner decisions 2026-12-23 and 2026-12-25)

## Story

As Michael – Solution Architect, I want to keep saving the changes of my solution when my connection drops and have them merged when it returns, so that a train ride costs me no work and overwrites nothing my colleagues saved meanwhile.

## Reference

**Use Case**: [UC-24: Collaborate on the architecture in real time](../use-cases/UC-24-collaborate-in-real-time.md) (A2, E1)
**Persona**: [SH-04: Michael – Solution Architect](../../business-analysis/stakeholders/SH-04-michael-solution-architect.md)
**Requirements**: [REQ-199: Concurrent editing with automatic merge](../req/REQ-199-co-editing-automatic-merge.md) (AC4), [REQ-203: Authorization and audit of collaboration sessions](../req/REQ-203-collaboration-security.md), [REQ-040: Solution deltas](../req/REQ-040-capture-entity-deltas.md), [REQ-130: Accessibility WCAG 2.1 Level AA](../req/REQ-130-wcag-accessibility.md)
**ADR**: [ADR-047: Architecture of real-time collaboration](../../adrs/ADR-047-real-time-collaboration.md)

## Acceptance Criteria

**AC1** (Saving offline):

- Given: Michael edits "SAP ERP" in the solution "CRM Replacement", in the dialog or in the properties panel
- When: he saves without a connection
- Then: the change is kept on his device, the list "Changes" shows it as "Not transferred", and the main window says "Offline – 1 change kept on this device"

**AC2** (Merged on reconnect):

- Given: Michael changed the name of "SAP ERP" offline, and Kurt saved another description of the same delta meanwhile
- When: Michael's connection returns
- Then: the delta holds both without Michael doing anything

**AC3** (Online wins per attribute):

- Given: Michael changed the name and the description offline, and Kurt saved another description meanwhile
- When: Michael's connection returns
- Then: Michael's name is saved, Kurt's description stays, and the list "Changes not applied" names the description with Michael's value, the current value and Kurt

**AC4** (Apply or discard):

- Given: the list "Changes not applied" holds Michael's description
- When: he chooses "Apply"
- Then: the delta holds his description; "Discard" removes the entry without a change

**AC5** (Every action):

- Given: Michael is offline
- When: he proposes a new entity, edits a proposed one, retires an entity or removes a change of the solution
- Then: each is kept and carried out on reconnect; a removal of a change that Kurt edited meanwhile goes to the list "Changes not applied"

**AC6** (Take back):

- Given: a change is kept and not transferred
- When: Michael chooses "Discard" for it
- Then: the list shows the state before it, and nothing of it is sent

**AC7** (Survives a reload and a new login):

- Given: Michael has changes kept on the device
- When: he closes the browser or his session ends, and he logs in again
- Then: they are merged as in AC2 and AC3, also when he does not open the solution

**AC8** (Encrypted, removed on logout):

- Given: Michael has changes kept on the device
- When: the storage of the browser is read without his login, or he logs out
- Then: it holds no name or value in readable form; before the logout he is told how many changes would be lost and can cancel, and afterwards nothing remains

**AC9** (Solution completed or access withdrawn):

- Given: Michael has changes kept on the device
- When: the solution went live meanwhile, or he lost the permission to change solutions
- Then: nothing is written; for the completed solution the changes stay readable in the list until he discards them, without the permission they are deleted from the device and he is told how many

## Technical Notes

- Owner decisions 2026-12-23: the delta dialogs save offline as diagrams do (encrypted on the device, merge on reconnect, list of changes not applied); conflicts count per attribute
- Owner decisions 2026-12-25: the properties panel saves offline in the state of a solution as the dialogs do; "Retire" and "Remove" work offline; direct changes of the repository need a connection
- Affected components: dialogs "New entity", "Modify entity" and "Edit proposed entity", properties panel, solution page (SCR-061), main window, logout, `getOfflineKey`
- API endpoints: `getOfflineKey` also for `solution:write` (the built-in role `solution-architect` holds `entity:write` too, but a role may grant `solution:write` alone)
- Database changes: none on the server; in the browser a database of its own beside that of diagrams

## Definition of Done

- [ ] Acceptance criteria met
- [ ] Code review by a second person
- [ ] Tests written (unit, integration, story)
- [ ] Documentation updated (manual)

## Dependencies

- Waiting for: US-164, US-168, US-174, US-177
- Blocks: none
