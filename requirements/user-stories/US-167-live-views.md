# US-167: See Changes of Others in Open Views

**ID**: US-167
**Story Points**: 13
**Status**: done
**Sprint**: S22
**Implementation**: OpenSpec change `us-167-live-views` (change 7a of S22, owner decisions 2026-12-23)

## Story

As Franz – Junior Domain Architect, I want an open catalog, dashboard or entity to show what others saved without reloading the page, so that I never decide or discuss on outdated information.

## Reference

**Use Case**: [UC-24: Collaborate on the architecture in real time](../use-cases/UC-24-collaborate-in-real-time.md) (A2 step 2)
**Persona**: [SH-01: Franz – Junior Domain Architect](../../business-analysis/stakeholders/SH-01-franz-junior-domain-architect.md)
**Requirements**: [REQ-198: Live display of changes in every view](../req/REQ-198-live-changes-everywhere.md) (AC2, AC4), [REQ-202: Latency and scale](../req/REQ-202-collaboration-latency-scale.md) (AC3), [REQ-203: Authorization and audit of collaboration sessions](../req/REQ-203-collaboration-security.md), [REQ-165: Session timeouts and client token storage](../req/REQ-165-session-timeouts-token-storage.md) (idle timeout), [REQ-130: Accessibility WCAG 2.1 Level AA](../req/REQ-130-wcag-accessibility.md)
**ADR**: [ADR-047: Architecture of real-time collaboration](../../adrs/ADR-047-real-time-collaboration.md)

## Acceptance Criteria

**AC1** (Catalog):

- Given: Franz has the catalog "Application landscape" open with a filter, a sort and page 2
- When: Kurt creates, changes or deletes an application component
- Then: Franz's rows show the new state within 2 seconds without reloading, his filter, sort, page and scroll position stay, and changed and new rows are highlighted briefly

**AC2** (Dashboard):

- Given: Anna has a dashboard open that counts applications by status
- When: an application changes its status
- Then: the figures of the dashboard update without reloading

**AC3** (Entity details):

- Given: Franz has the details of "SAP ERP" open
- When: Kurt changes its description
- Then: Franz sees the new description, highlighted briefly, and stays on his tab
- Also: the tabs "Documentation" and "Diagrams" show a document started, changed, discarded, reassigned or taken live, and a diagram that starts or stops using the entity, without a reload; a mere move of a shape changes nothing

**AC4** (Changed catalog or dashboard):

- Given: Franz has a catalog or dashboard open
- When: its owner changes its columns or widgets, or deletes it
- Then: Franz sees the new columns or widgets, or the message that it no longer exists

**AC5** (Work in progress is kept):

- Given: Kurt has a dialog open or arranges the widgets of a dashboard
- When: another person changes something the view shows
- Then: his input and arrangement stay, and the view updates after he finished

**AC6** (Web portal):

- Given: Anna has a shared catalog, a shared dashboard or an entity open in the web portal
- When: a change concerns it
- Then: the view updates as in the client

**AC7** (Nothing hidden is sent):

- Given: the property "Cost" is hidden from Anna, and Kurt has a personal dashboard
- When: "Cost" of an entity or Kurt's dashboard changes
- Then: Anna's event stream contains neither a value nor a name nor any hint of Kurt's personal dashboard

**AC8** (Connection lost):

- Given: Franz loses the connection
- When: it returns
- Then: the open view is brought up to date once, and changes made meanwhile are shown

**AC9** (Session):

- Given: Franz leaves an open catalog untouched while others keep changing entities
- When: the idle timeout is reached
- Then: his session ends as without live updates, and the stream closes

**AC10** (Many changes):

- When: 50 changes that concern an open catalog are made within 2 seconds
- Then: the catalog reads at most twice

## Technical Notes

- Affected components: event stream, audit writer (origin of the hints), session filter, catalog page, dashboard page, entity details, portal pages, installation guide (reverse proxy)
- API endpoints: `getEventStream` (planned until now)
- Database changes: none
- Performance requirement: end to end at most 2 s (p95) with 200 open streams (REQ-202)
- Security: the stream carries identifiers only; content is read through the REST API with the permissions of the reader
- Session: reads a client starts without user input (live views, the poll of the notification bell, the periodic reload of the labels) and the open stream do not count as activity, so the idle timeout also ends the session of an open but unattended client (REQ-165)
- The stream also carries the cache invalidations `metamodel_updated` and `i18n_invalidated` of ADR-025

## Definition of Done

- [ ] Acceptance criteria met
- [ ] Code review by a second person
- [ ] Tests written (unit, integration, story)
- [ ] Documentation updated (manual)
