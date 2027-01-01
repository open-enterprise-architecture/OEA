# Proposal

## Why

Change 2 of S22 (owner decision 2026-12-17): after the spike confirmed ADR-047 (US-160), participants of a diagram get a live collaboration session that shows who else is there, with name, colour, pointer and selection (US-161, UC-24 steps 2 and 11). The session is the channel that change 3 uses for co-editing, so its authentication, origin check and withdrawal of access are built here (REQ-203).

## Traceability

| Artifact | Reference |
|---|---|
| Use Case | [UC-24: Collaborate on the architecture in real time](../../../../requirements/use-cases/UC-24-collaborate-in-real-time.md) |
| User Stories | [US-161: See who else works on a diagram](../../../../requirements/user-stories/US-161-diagram-presence.md) |
| Requirements | [REQ-197: Presence and pointers](../../../../requirements/req/REQ-197-presence-and-pointers.md), [REQ-203: Authorization and audit of collaboration sessions](../../../../requirements/req/REQ-203-collaboration-security.md), [REQ-202: Latency and scale](../../../../requirements/req/REQ-202-collaboration-latency-scale.md), [REQ-187: HTTP security baseline](../../../../requirements/req/REQ-187-http-security-baseline.md), [REQ-164: Session termination and server-side revocation](../../../../requirements/req/REQ-164-session-termination-revocation.md), [REQ-165: Session timeouts and client token storage](../../../../requirements/req/REQ-165-session-timeouts-token-storage.md), [REQ-130: Accessibility WCAG 2.1 Level AA](../../../../requirements/req/REQ-130-wcag-accessibility.md) |
| ADRs | [ADR-047: Architecture of real-time collaboration](../../../../adrs/ADR-047-real-time-collaboration.md), [ADR-027: Monorepo](../../../../adrs/ADR-027-project-setup-monorepo.md) |
| Sprint / Milestone | S22 / Milestone 5 ([Sprint-Plan](../../../../docs/sprint-plan.md)) |

## What Changes

- **Contract:** `GET /diagrams/{id}/collaboration` (`getDiagramCollaboration`, new tag `Collaboration`), the WebSocket upgrade of the collaboration session of a diagram, with `entity:read`; the message protocol and close codes are described in the operation and in the schemas `CollaborationClientMessage` and `CollaborationServerMessage` (D1, D2).
- **Backend:** the WebSocket starter moves from the test scope to the main scope; the controller of the operation performs the upgrade, so the handshake passes the filter chain and the contract-driven authorization like every operation; it checks the `Origin` strictly, joins the participant to an in-memory registry per diagram and relays presence (D1, D3, D4, D6). A sweep every second checks liveness, session, read permission and diagram, so a withdrawn read permission, an ended session or a deleted diagram closes the connection within 5 s (D5). The permission cache is evicted again after the commit of a role change.
- **Frontend:** the diagram page opens the session, shows the participants with name and colour, and the canvas shows the pointers and selections of others (D7, D8). It reconnects with backoff.
- **Manual:** the diagram page describes the participants; the installation guide describes the WebSocket upgrade at the reverse proxy.

## Out of Scope

- Co-editing, operations, the operation log and continuous saving (change 3); the spike prototype stays in the test scope until then.
- Offline editing and resynchronisation (change 4).
- Presence in documents, entity forms, catalogs and dashboards (changes 7 and 8).
- The client app (Electron) and bearer tokens: service accounts are refused at the handshake (D1); the bearer of persons in the client app comes with the client app.

## Capabilities

### New Capabilities

- `diagram/collaboration-session`: the WebSocket session of a diagram, its authentication, origin check, limits and withdrawal of access, and the presence of participants with name, colour, pointer and selection

### Modified Capabilities

None.

## Impact

- `api/openapi.yaml`: one operation, one tag, two schemas; `.redocly.lint-ignore.yaml` (`operation-2xx-response` for the 101-only operation)
- `backend/pom.xml`: `spring-boot-starter-websocket` in the main scope; `THIRD-PARTY-LICENSES.md` regenerated
- `backend/src/main/java/io/oea/api/collaboration/` (controller), `app/diagram/collaboration/` (registry, sweep), `app/security/` (read-only session check, eviction after commit), `config/` (properties)
- `frontend/src/features/diagram/` (session client, presence list, pointer and selection layer), `frontend/src/design-tokens/colors.css`, `frontend/vite.config.ts` (WebSocket proxy)
- `docs/screens/SCREENS.md` (SCR-021, SCR-067), screen stories
- `manual/usage/diagrams.md`, `manual/setup/installation.md` (en, de)
- No Flyway migration, no data model change: presence is not persisted
