# US-168: See Who Else Is Here and Edit a Delta Together

**ID**: US-168
**Story Points**: 13
**Status**: done
**Sprint**: S22
**Implementation**: OpenSpec change `us-168-presence-and-concurrent-editing` (change 7b of S22, owner decisions 2026-12-23)

## Story

As Kurt – Lead Enterprise Architect, I want to see who else has the same catalog, dashboard, entity or delta open and which field they edit, so that we coordinate and nobody overwrites the work of another person without knowing it.

## Reference

**Use Case**: [UC-24: Collaborate on the architecture in real time](../use-cases/UC-24-collaborate-in-real-time.md) (A2)
**Persona**: [SH-03: Kurt – Lead Enterprise Architect](../../business-analysis/stakeholders/SH-03-kurt-lead-enterprise-architect.md)
**Requirements**: [REQ-197: Presence and pointers](../req/REQ-197-presence-and-pointers.md) (AC2, AC3, AC4), [REQ-198: Live display of changes in every view](../req/REQ-198-live-changes-everywhere.md) (AC3), [REQ-202: Latency and scale](../req/REQ-202-collaboration-latency-scale.md), [REQ-203: Authorization and audit of collaboration sessions](../req/REQ-203-collaboration-security.md) (AC1, AC3, AC4, AC6), [REQ-040: Solution deltas](../req/REQ-040-capture-entity-deltas.md), [REQ-130: Accessibility WCAG 2.1 Level AA](../req/REQ-130-wcag-accessibility.md)
**ADR**: [ADR-047: Architecture of real-time collaboration](../../adrs/ADR-047-real-time-collaboration.md)

## Acceptance Criteria

**AC1** (Who is here):

- Given: Kurt has a catalog, a dashboard or the details of an entity open
- When: Franz opens the same object
- Then: both see each other with name and a colour that stays the same while they are there

**AC2** (Web portal):

- Given: Anna has an entity, a shared catalog or a shared dashboard open in the web portal
- When: Kurt opens the same object in the client
- Then: both see each other with their names

**AC3** (Edited field):

- Given: Kurt and Franz edit the delta of the same entity in the same solution
- When: Franz places the cursor in the field "Description"
- Then: Kurt sees the field marked with Franz's name and colour, and never what Franz types before he saves

**AC4** (Different attributes):

- Given: both have the dialog open and Kurt changed the name without saving
- When: Franz saves another description
- Then: Kurt's dialog shows Franz's description, Kurt's name stays, and Kurt saves without a conflict message; the delta holds both changes

**AC5** (Same attribute):

- Given: both have the dialog open and Kurt changed the description without saving
- When: Franz saves another description
- Then: Kurt's input stays, a notice at the field names Franz and his value, Kurt can take the value over or keep his own, and saving stores Kurt's value
- Also: the notice names the person who changed this attribute, also when a third person saved another attribute afterwards; the last save wins

**AC6** (First capture at the same time):

- Given: both opened "Modify entity" for the same entity before a delta existed
- When: Franz saves first and Kurt saves afterwards
- Then: Kurt's changes are merged into Franz's delta by the rules of AC4 and AC5 instead of being refused

**AC7** (Leaving):

- Given: several persons have the same object open
- When: one closes it, loses the connection or loses the permission
- Then: the others no longer see that person after at most 5 seconds

**AC8** (Nothing hidden, nothing stored):

- Given: Franz may not read the property "Cost" of an entity Kurt edits
- When: Kurt places the cursor in "Cost" or saves it
- Then: Franz sees neither the marker of the field nor its value; the database and the audit trail contain no presence and no focus

**AC9** (Solutions are live):

- Given: Franz has a solution or the details of an entity in the state of a solution open
- When: Kurt captures, edits or removes a delta of that solution
- Then: Franz's view shows the change within 2 seconds without reloading

**AC10** (Who saved what):

- Given: Franz changed the description in the delta and Kurt saves another description afterwards
- When: the audit trail is inspected
- Then: it holds both saves with person, time, attribute, old and new value, and each save only the attributes it changed; restricted values are encrypted

**AC11** (Limits):

- Given: 50 connections to an object exist
- When: another person opens it
- Then: the view opens without a list of the participants, and the others are not affected

## Technical Notes

- Affected components: presence connection (WebSocket), event stream, catalog, dashboard, entity details, portal pages, solution page, dialog "Modify entity"
- Database changes: the person who last changed an attribute of a delta (owner decision 2026-12-23)
- Security: joining needs the read permission of the object; the presence connection carries no content
- Catalogs have no field that is edited in place, so they show who is present, without a row marker

## Definition of Done

- [x] Acceptance criteria met
- [x] Code review by a second person
- [x] Tests written (unit, integration, story)
- [x] Documentation updated (manual)
