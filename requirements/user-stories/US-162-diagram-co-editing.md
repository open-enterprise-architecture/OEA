# US-162: Edit a Diagram Together

**ID**: US-162
**Story Points**: 21
**Status**: done
**Sprint**: S22
**Implementation**: OpenSpec change `us-162-diagram-co-editing` (change 3 of S22, owner decisions 2026-12-17: one change for the layout and the repository changes made in the canvas); implemented: the operations of the session, the merge per attribute, undo, versions per author, the diagram history, the upload of large values, the groups of the entity history and the canvas of SCR-021 that sends its changes as operations

## Story

As Kurt – Lead Enterprise Architect, I want to edit a diagram at the same time as my colleagues, with every change saved and shown to the others as it happens, so that a workshop ends with the agreed architecture in the repository without anyone waiting for a lock, pressing "Save" or losing a change.

## Reference

**Use Case**: [UC-24: Collaborate on the architecture in real time](../use-cases/UC-24-collaborate-in-real-time.md) (steps 3 to 6 and 11, A1, A3, E2, E3)
**Persona**: [SH-03: Kurt – Lead Enterprise Architect](../../business-analysis/stakeholders/SH-03-kurt-lead-enterprise-architect.md)
**Requirements**: [REQ-199: Concurrent editing with automatic merge](../req/REQ-199-co-editing-automatic-merge.md) (diagrams; AC1 to AC3, AC5 to AC7), [REQ-203: Authorization and audit of collaboration sessions](../req/REQ-203-collaboration-security.md), [REQ-202: Latency and scale](../req/REQ-202-collaboration-latency-scale.md) (changes), [REQ-130: Accessibility WCAG 2.1 Level AA](../req/REQ-130-wcag-accessibility.md), [REQ-236](../req/REQ-236-edit-diagram-canvas.md)
**ADR**: [ADR-047: Architecture of real-time collaboration](../../adrs/ADR-047-real-time-collaboration.md)

## Acceptance Criteria

**AC1** (Live change):

- Given: Kurt, Michael and Franz have the diagram "CRM migration – target state" open
- When: Michael moves the CRM system and draws a connection to the ERP system
- Then: Kurt and Franz see the move and the new connection without reloading, and both are saved without anyone pressing "Save"

**AC2** (Different attributes):

- Given: Franz and Kurt have the same diagram open
- When: Franz renames the ERP system while Kurt moves it
- Then: the ERP system has Franz's name and Kurt's position for both

**AC3** (Same attribute):

- Given: Franz and Kurt change the name of the same shape at the same moment
- When: both changes reach the server
- Then: both see the same final name, the one the server received last, and the other name is in the change history

**AC4** (Delete while editing):

- Given: Michael moves a shape that Kurt removes at the same time
- When: both changes reach the server
- Then: the shape is removed for both, and Michael sees a notice that Kurt removed it

**AC5** (Undo of own changes):

- Given: Kurt and Michael edited the same diagram
- When: Kurt presses Ctrl+Z or chooses "Undo" in the toolbar
- Then: Kurt's last change is undone and Michael's changes remain; a change that Michael has changed again since is not undone, and Kurt sees a notice naming Michael; a deletion from the repository is not undone

**AC6** (Versions per author):

- Given: Kurt moves three shapes within one minute, pauses for 3 minutes and then renames a shape, while Michael edits the same diagram
- When: the change history of the diagram is opened
- Then: it shows two versions by Kurt – the first with the three moves, the second with the rename – and the versions of Michael separately; the audit trail holds all of Kurt's four operations; the change history of an entity shows the entity versions of one such version as one entry, expandable to the single versions, which can still be restored

**AC7** (Reader):

- Given: Anna holds `entity:read` but not `entity:write`
- When: the others edit the diagram
- Then: she sees every change live and can change nothing

**AC8** (Write access withdrawn):

- Given: Michael edits the diagram
- When: his last role with `entity:write` is revoked
- Then: within 5 seconds his canvas becomes read-only, and an operation he sends afterwards is refused and changes nothing

**AC9** (Hidden property):

- Given: Kurt changes a property of a shown entity that Anna may not read
- When: the change is shown to the others
- Then: Anna never receives the value, neither on the canvas nor in the details panel

**AC10** (Connection lost):

- Given: Franz's connection drops while he moves a shape
- When: the connection returns
- Then: the canvas shows the saved state of the diagram, and Franz sees a notice naming the changes that were not saved

**AC11** (Undo of a creation):

- Given: Kurt dropped a new entity "Billing" from the palette and connected it to the ERP system
- When: Kurt presses Ctrl+Z twice
- Then: the connection and "Billing" are deleted again with their shape and edge; had Michael meanwhile changed "Billing", connected something to it or placed it in a diagram, the undo is refused with a notice naming Michael and nothing changes

**AC12** (Incomplete entity):

- Given: an entity on the diagram misses two mandatory values
- When: Franz fills the first of them in the details panel
- Then: nothing is saved yet and the panel says so; when he fills the second, all his inputs are saved together and the others see them

**AC13** (Large value):

- Given: Kurt pastes a description of 50,000 characters into the details panel
- When: he leaves the field
- Then: the description is saved and the others see it

## Technical Notes

- Affected components: backend (operations, operation log, versions per author, diagram history, value upload), diagram page and canvas (SCR-021), system settings (SCR-038), a new diagram history (SCR-072), the entity change history (SCR-026, SCR-051), manual
- Affected EntityTypes/Relations: diagram, entity and connection, changed through the diagram
- API endpoints: operations travel in the collaboration session of `getDiagramCollaboration`; `GET /diagrams/{id}/history` and `GET /diagrams/{id}/history/{versionId}` (new); `getDiagramView` carries the position in the operation log; `saveDiagramView` stays for API clients
- Database changes: `diagram_operations` (operation log), `diagram_versions` (versions per author), the version windows in `system_settings`; the entity history stays append-only with one entity version per change, grouped per author in the diagram history (design D7)
- Undo: Ctrl+Z, Cmd+Z and a toolbar button; the undo of an own creation is a soft delete with the deletion rules and audit, refused when another participant changed or referenced the created entity or connection (design D9)
- Large values: uploaded with `POST /diagrams/{id}/collaboration/values` and sent as a single-use token (design D13)
- Security: operations need a person with `entity:write`; `entity:delete`, `visibility-scope:assign`, property write access and the protection of imported content are checked per operation; at most 500 operations per batch, 20 messages and 500 operations per second per connection, frames up to 262,144 bytes (design D1 to D3)

## Definition of Done

- [ ] Acceptance criteria met
- [ ] Code review by a second person
- [ ] Tests written (unit, integration, story, randomized convergence)
- [ ] Documentation updated (manual; US-160 covered by the manual page and set to `done`)
