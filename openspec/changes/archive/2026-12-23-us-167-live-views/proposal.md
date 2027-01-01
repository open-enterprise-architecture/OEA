# Proposal

## Why

Change 7a of S22 (owner decisions 2026-12-23): diagrams are live since US-161 to US-166, while catalogs, dashboards, entity details and the web portal show changes of others only after a reload (UC-24 A2, REQ-198). This change implements the planned event stream and lets these views follow it.

## Traceability

| Artifact | Reference |
|---|---|
| Use Case | [UC-24: Collaborate on the architecture in real time](../../../../requirements/use-cases/UC-24-collaborate-in-real-time.md) |
| User Stories | [US-167: See changes of others in open views](../../../../requirements/user-stories/US-167-live-views.md) |
| Requirements | [REQ-198: Live display of changes](../../../../requirements/req/REQ-198-live-changes-everywhere.md), [REQ-202: Latency and scale](../../../../requirements/req/REQ-202-collaboration-latency-scale.md), [REQ-203: Authorization and audit](../../../../requirements/req/REQ-203-collaboration-security.md), [REQ-164: Session termination](../../../../requirements/req/REQ-164-session-termination-revocation.md), [REQ-165: Session timeouts](../../../../requirements/req/REQ-165-session-timeouts-token-storage.md), [REQ-186: Rate limits](../../../../requirements/req/REQ-186-rate-limits-resource-quotas.md), [REQ-130: Accessibility](../../../../requirements/req/REQ-130-wcag-accessibility.md) |
| ADRs | [ADR-047: Real-time collaboration](../../../../adrs/ADR-047-real-time-collaboration.md), [ADR-025: i18n strategy](../../../../adrs/ADR-025-i18n-strategy.md), [ADR-028: Layers](../../../../adrs/ADR-028-backend-layered-architecture.md), [ADR-032: Authorization](../../../../adrs/ADR-032-authorization-model.md), [ADR-035: Client security](../../../../adrs/ADR-035-electron-security-baseline.md) |
| Sprint / Milestone | S22 / Milestone 5 ([Sprint-Plan](../../../../docs/sprint-plan.md)) |

## What Changes

- **Contract:** `getEventStream` is implemented (the planned marker and the 501 response go); new event `changes` with identifiers only, and `metamodel_updated` and `i18n_invalidated` of ADR-025; the header `OEA-Background` for reads without user input, described once in the contract description (D1, D2, D5).
- **Backend:** committed changes, taken from the audit writer, are collected for 500 ms and sent as hints to every open stream that may know of the object; a sweep ends streams of ended sessions; background reads and the stream do not count as activity of the session (D2 to D5).
- **Documents and diagrams of an entity (owner decision 2026-12-23):** a document of an entity that is started, changed (progress), discarded, reassigned or taken live, and a diagram that starts or stops using an entity, lead to a hint for the entities concerned, so the tabs "Documentation" and "Diagrams" of the entity details and the documents of the portal entity page read again; a mere move or resize of a shape causes no hint (D3).
- **Frontend:** one stream per browser, shared by its tabs; catalog, dashboard, entity details and portal pages read again in the background when a hint concerns them, and highlight what changed; the poll of the notification bell and the periodic reload of the labels become background reads, so the idle timeout ends an unattended session (D5 to D8).
- **Manual:** catalogs, dashboards and the portal name the live update and the idle timeout of an open client; the installation guide describes the stream at the reverse proxy.

## Out of Scope

- Presence, the marker of the edited field and the notice of a concurrently saved field, REQ-198 AC3 (US-168, change 7b); the colour of the author in the highlight comes with presence.
- Offline saving of the delta dialogs (US-169, change 7c); live documents (change 8).
- Entity details in the state of a solution and the pages of solutions and plateaus: they follow with the delta dialogs in change 7b.
- Editing the text of a document live (change 8); only the list of documents and the diagram usages of an entity are live here.
- The integration events of §21.5 for modules, and streams for service accounts.

## Capabilities

### New Capabilities

- `platform/event-stream`: the stream of change hints and session signals, its authorization, limits and end
- `platform/live-views`: how open catalogs, dashboards, entity details and portal pages follow the changes of others

### Modified Capabilities

- `identity/sessions`: background reads and the event stream do not count as activity

## Impact

- `api/openapi.yaml`: `getEventStream` and its event schemas, the contract description (`OEA-Background`)
- `backend/`: `audit/` (application event), `app/live/` (collector, hub, sweep), `api/live/` (controller), `app/security/Sessions`, `config/security/` (session filter, CORS)
- `frontend/src/shared/live/` (stream client, view composable), `shared/api/client.ts` (background option), catalog, dashboard, entity and portal pages, notification bell, labels
- `manual/` (en, de), `docs/screens/SCREENS.md`
- No Flyway migration, no data model change
