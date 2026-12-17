# Design

## Context

ADR-047 chose WebSocket for the collaboration session and server-ordered operations; the spike (US-160) validated the ordering and relay in a test-scope prototype (`io.oea.collab.spike`). This change builds the production session for presence only. Change 3 adds the operations to the same session.

Authentication and authorization today:

- `OeaTokenFilter` reads the bearer header, `OeaSessionFilter` the `__Host-` session cookie, `CsrfOriginFilter` checks `Origin` and the CSRF header for state-changing methods only. A WebSocket handshake is a `GET`, so neither check applies to it; cross-site WebSocket hijacking must be prevented by the endpoint itself (REQ-187, REQ-203 AC6).
- `RateLimitFilter` counts every authenticated request, the handshake included (429).
- The function-level authorization (`AuthorizationInterceptor`, ADR-032 L2) is a Spring MVC `HandlerInterceptor`. It checks only handlers that are a `HandlerMethod` of a generated operation and lets every other handler pass. `OperationCoverageCheck` reads only the `RequestMappingHandlerMapping` and fails startup for a contract operation without a handler. A WebSocket handler registered by URL (`@EnableWebSocket`, as in the spike) would therefore bypass the permission check, and the generated default method of the operation (501) would take the request first, since the request mapping has precedence over the WebSocket handler mapping.
- `Sessions.authenticate(token)` refreshes the idle time (`LoginSession.touch`, at most once per 60 s), may refresh the IdP token of an OIDC session over the network and writes the revocation of an expired session. It is not fit for a check every second.
- `PermissionResolver.permissions(principal)` caches per session for 60 s; role changes call `evictAll()` inside their transaction, before the commit. A check every second can cache the old permissions again between the eviction and the commit and keep them for 60 s.
- A diagram is deleted softly (`diagrams.deleted_at`); `DiagramStore` checks existence with `deleted_at IS NULL`.
- The portal content security policy has `connect-src 'self'`, which in CSP Level 3 covers `ws:` and `wss:` to the own host.

## Goals / Non-Goals

Goals: the session endpoint with authentication, strict origin check, authorization on join and continuously; presence (participants, colours, pointers, selections) in the diagram page; withdrawal of access within 5 s; no persistence of presence.

Non-goals: operations and saving (change 3), offline (change 4), other views (changes 7 and 8), the client app (Electron).

## Decisions

### D1 – Endpoint and handshake pipeline

`GET /diagrams/{id}/collaboration` (`getDiagramCollaboration`, new tag `Collaboration`, `UuidIdParam`), `x-oea-authorization` `entity:read` (the read permission of diagrams, as `getDiagram`). The handshake is the controller of the generated operation: `api/collaboration/CollaborationController implements CollaborationApi` performs the upgrade with Spring's `HandshakeHandler` (`DefaultHandshakeHandler`) on the servlet request and response of the call and returns no body. There is no `@EnableWebSocket` handler mapping. So the handshake passes, as every operation:

1. the filter chain: request ID, rate limit (429), bearer and session authentication, 401 for an anonymous request, security headers;
2. the `AuthorizationInterceptor`: `entity:read`, the required actions of the session (password change, second factor enrollment), `authz.denied` in the audit trail for a missing permission (REQ-175);
3. `OperationCoverageCheck` and `NotImplementedInterceptor`: the operation is implemented by a controller, without `x-oea-status`; no change to either is needed. `SecuritySchemeCoverageCheck` is unaffected (no new scheme).

The controller then checks, in this order, before the upgrade:

- a service account (bearer) gets 403 `urn:oea:problem:forbidden`: presence is of persons and the local system admin account, and a machine client must not observe who works on what. The client app with a bearer of a person is out of scope;
- a handshake whose `Origin` is missing or is neither the own origin nor one of `oea.security.cors.allowed-origins` gets 403 `urn:oea:problem:csrf-rejected`, the existing problem type of a rejected origin (same normalization as `CsrfOriginFilter`, shared, but a missing `Origin` is rejected). Every accepted handshake is cookie-authenticated, so the check always applies;
- `oea.collaboration.enabled=false` (D6), an unknown and a deleted diagram get 404 `urn:oea:problem:not-found`;
- a request that is no valid WebSocket upgrade, or whose `Sec-WebSocket-Protocol` does not offer `oea.collaboration.v1`, gets 400 `urn:oea:problem:validation-failed`;
- otherwise 101 Switching Protocols with `Sec-WebSocket-Protocol: oea.collaboration.v1`.

The contract declares the responses 101, 400, 401, 403, 404 and 429; the message protocol, the close codes of D2 to D5 and the limits are in the operation's description and in the schemas `CollaborationClientMessage` and `CollaborationServerMessage`. Redocly's rule `operation-2xx-response` is suppressed for this operation in `.redocly.lint-ignore.yaml` with the reason, as for the OIDC redirects. `check_openapi_authorization.py` needs 401, 403 and 429 and no 501; `check_openapi_conventions.py` needs `UuidIdParam`, exactly one tag and the tag `Collaboration` declared with a description.

The browser's WebSocket API does not expose the status of a refused handshake (only a close with 1006); D7 handles that on the client.

### D2 – Messages

JSON text frames of at most 4096 bytes (UTF-8); a larger frame closes the connection with 1009 (the text message size limit of the session).

Client to server:

- `{"type":"pointer","x":…,"y":…}` – canvas position in pt within ±100000 with at most two decimals (the rule of the spike for positions), or `{"type":"pointer","x":null,"y":null}` when the pointer leaves the canvas;
- `{"type":"selection","shapeIds":[…]}` – 0 to 100 shape UUIDs.

Server to client:

- `welcome` – the own participant (`participantId`, `colour`) and the list of present participants;
- `joined` / `left` – a participant with `participantId`, `personId` (null for the local system admin account), `displayName`, `colour`;
- `pointer` – `participantId`, `x`, `y`;
- `selection` – `participantId`, `shapeIds`.

Liveness uses WebSocket ping and pong control frames (D5), which browsers answer without page script, so timers throttled in a background tab do not disconnect a participant. There is no application-level ping.

An invalid message (unknown type, out-of-range value, more than two decimals, more than 100 IDs, a non-UUID ID, malformed JSON) is ignored and counted; the 10th invalid message of a connection closes it with 1008 `invalid-messages`. No message carries entity or property content, so the property visibility (REQ-203 AC3) is not touched by presence.

### D3 – Participants and colours

A participant is one connection: the same person in two tabs appears twice with the same name and colour. Colours are 12 palette indices (design tokens of D8). The server assigns the colour at the join: the preferred index is a stable hash of the person ID modulo 12 (index 0 for the local system admin account); if another person present in the diagram holds it, the next free index in ascending order (wrapping); if all 12 are held, the preferred index. A person keeps the colour while any of their connections to the diagram stays open. A participant never receives its own pointer and selection back.

Limits (properties `oea.collaboration.max-participants-per-diagram` and `max-connections`):

- at most 50 participants per diagram (REQ-202: at least 20); the 51st connection is closed right after the upgrade with 1013 `diagram-full`, and nobody receives `joined`;
- at most 500 connections per instance (REQ-202: at least 200); beyond, 1013 `instance-full`;
- at most 30 pointer messages per connection per second (a window by the injected clock); the excess is dropped without closing and without counting as invalid.

### D4 – Registry

`app/diagram/collaboration/PresenceRegistry`: in memory per diagram, `ConcurrentHashMap` of diagram ID to participants, broadcast through each session's `ConcurrentWebSocketSessionDecorator` (send time limit 2 s, buffer 64 KiB). A slow consumer that exceeds them is closed with 1008 `slow-consumer`, so it cannot hold others back. Nothing is written to the database or the audit trail (REQ-197 AC4). One backend node is assumed (ADR-047 follow-up "Horizontal scaling"). On shutdown every connection is closed with 1001 `shutdown`.

### D5 – Sweep, withdrawal of access and leaving

`CollaborationSweep.sweep()` runs every second (`@Scheduled`, `oea.collaboration.sweep-interval`, default `PT1S`); tests call it directly with the `MutableClock`. Per run:

1. **Liveness:** a connection whose last received frame (message or pong) is 3 s old or older by the injected clock is closed with 1001 `timeout`; every other connection gets a ping frame.
2. **Session:** the login sessions of all connections are checked in one query with the rules of `Sessions.authenticate` (not revoked, idle and absolute lifetime not exceeded, IdP token not expired, person active or invited, account can log in) through a new read-only method that neither touches the session, nor refreshes the IdP token, nor writes a revocation. A failed check closes with 4401 `session-ended`.
3. **Permission:** `PermissionResolver.permissions(principal)` must still contain `entity:read`, else 4403 `access-withdrawn`. `evictAll()` additionally evicts after the commit of the surrounding transaction, so a sweep between the eviction and the commit cannot keep the old permissions for 60 s.
4. **Diagram:** the diagrams with participants are checked in one query; a deleted diagram closes its connections with 4404 `diagram-deleted`.
5. **Activity:** a connection that sent a pointer or selection message since the previous run counts as activity of its login session: the sweep touches the session through `Sessions` (the existing 60 s throttle of `touch` applies). Pongs and the sweep itself are no activity, so an idle participant still reaches the idle timeout of REQ-165 and is then closed with 4401.

Every close sends `left` to the others at once. Messages are not checked one by one: between two runs a participant whose access ended can relay pointers for at most one interval, which carries no content. Change 3 checks each operation.

Timings: access withdrawn or a session ended at time R closes the connection at the next run, by R + 1 s (REQ-203 AC4: within 5 s). A connection lost at time L delivered its last pong no later than L, is closed at the first run at or after L + 3 s, by L + 4 s, and `left` reaches the others right after (REQ-197 AC3: within 5 s). A closed tab or a closed connection sends `left` at once.

Close codes (server to client):

| Code | Reason | Cause | Client (D7) |
|---|---|---|---|
| 1001 | `timeout`, `shutdown` | no frame for 3 s; server shutdown | reconnect |
| 1008 | `invalid-messages`, `slow-consumer` | 10th invalid message; send limits exceeded | reconnect |
| 1009 | – | frame above 4096 bytes | reconnect |
| 1013 | `diagram-full`, `instance-full` | limits of D3 | retry every 30 s |
| 4401 | `session-ended` | session revoked, expired or ended | stop |
| 4403 | `access-withdrawn` | `entity:read` lost | stop |
| 4404 | `diagram-deleted` | diagram deleted | stop |

### D6 – Configuration

`oea.collaboration.enabled` (default `true`). When false, the controller answers 404 at its place in the order of D1, and the diagram page works without presence. The installation guide adds the WebSocket headers (`Upgrade`, `Connection`) and a read timeout of at least 60 s for the reverse proxy. The content security policy needs no change (`connect-src 'self'`). The development server proxies `/api` with WebSocket support (`ws: true` in `vite.config.ts`).

### D7 – Frontend session

`features/diagram/collab/session.ts`: opens `ws:` or `wss:` (after the page's protocol) to `/api/v1/diagrams/{id}/collaboration` on the page's host with the subprotocol. It sends pointers rounded to two decimals, at most 20 per second, only when changed, and `null` when the pointer leaves the canvas; selections when they change. Reconnect after a close with backoff 1, 2, 4, 8, 16, 30 s (cap 30 s; reset after a `welcome`); on 1013 a retry every 30 s with the message; stop on 4401, 4403 and 4404 with the message. A handshake that fails three times in a row without ever reaching `welcome` makes the client read `GET /diagrams/{id}`: 401, 403 or 404 stop with the matching message (the regular 401 handling of the API client applies); a successful read means the session is not available, and the client shows "Live collaboration is not available." and keeps retrying at the cap. The state is the participant list, pointers and selections, reactive for the page and the canvas; it is cleared when the page leaves.

### D8 – Display and accessibility (SCR-021, SCR-067)

- **Colours:** design tokens `--oea-collab-1` to `--oea-collab-12` in `frontend/src/design-tokens/colors.css` for light and dark mode. Each colour reaches 3:1 against the canvas background of its mode (WCAG 1.4.11, pointers and outlines), and the label text on it (white in light mode, the dark text colour in dark mode) reaches 4.5:1 (WCAG 1.4.3). Colour is never the only carrier: every pointer carries the name, and the participant list names everyone (WCAG 1.4.1).
- **Participants** in the diagram header (SCR-067): a list (`role="list"`, accessible name "Participants (N)") with an avatar per participant: initials on the participant's colour, the tooltip and the accessible name give the display name, the own participant first with "(you)". Up to 5 avatars, then a button "+N" (accessible name "N more participants") that opens a popover listing all names; it is reachable with the keyboard.
- **Pointers** on the canvas (SCR-021): an arrow in the participant's colour with a name label, positioned in canvas coordinates (pan and zoom applied); hidden for `null`. The layer is `aria-hidden="true"`, not focusable and lets pointer events pass (`pointer-events: none`), so it never blocks the canvas; the participant list carries the information. Pointer movement is not animated under `prefers-reduced-motion`.
- **Selections:** an outline of 2 px in the participant's colour around each selected shape with a small name tag at its top-left corner; several participants on one shape stack their outlines outward by 2 px each. Same layer, `aria-hidden`, no pointer events. Shape IDs not on the canvas are ignored.
- **Status:** a text in the header, in a polite live region (`role="status"`): "Live" while connected, "Reconnecting…" while retrying, and the reason after a stop or a full diagram: "Your session has ended.", "Access to this diagram was withdrawn.", "This diagram was deleted.", "This diagram is full (50 participants).", "Live collaboration is not available.". Joins and leaves are not announced, to keep the live region quiet.

## Assumptions

- Only persons and the local system admin account take part; a service account is refused with 403, and the client app opens no session yet (owner decision 2026-12-17).
- The display name of a participant is visible to every participant of the diagram; it is the name the header shows to the person itself (`/me`). No `person:read` is required, since the name is shown only to co-participants of a diagram they may read.
- Pointer and selection messages count as activity of the login session for the idle timeout of REQ-165 (D5 step 5); pongs do not (owner decision 2026-12-17).

## Risks / Trade-offs

- **Single node:** the registry is in memory. A second node would split the participants; horizontal scaling is a follow-up of ADR-047.
- **Proxy timeouts:** proxies that close idle upgrades are covered by the ping every second.
- **Sweep load:** one session query, one diagram query and cached permission look-ups per second, independent of the number of messages; at 500 connections well within the budget of the rate limits.
- **Request wrappers:** the upgrade runs behind the servlet filters (e.g. `RequestSizeLimitFilter`); the handshake tests with a real WebSocket client against the started server cover that the upgrade passes them.

## Migration Plan

None (no database change). `oea.collaboration.enabled` defaults to true; operators behind a proxy without WebSocket support see "Live collaboration is not available." and keep working as before.

## Open Questions

None.

## Implementation Notes

Deviations and additions found during the implementation:

- **System admin account:** the local `system-admin` role has no `entity:read` by default (ADR-006), so the account is refused with 403 like on `GET /diagrams/{id}`. It takes part once a role with `entity:read` is granted; the tests grant it explicitly.
- **Selections on join:** after the welcome, the handler sends the current selections of the other participants to the new participant, so outlines appear without waiting for the next selection change.
- **Stories:** the seven-participant, "Reconnecting…" and "withdrawn" states are rendered from `DiagramPage` with a fake session in the SCR-067 story file, where the header lives; the three-participant story with pointers and selections is in the SCR-021 story file. `DiagramPage` takes an optional `startSession` prop for stories and specs.
- **Test stub:** `frontend/src/test/setup.ts` replaces `globalThis.WebSocket` with a stub for all specs.
- **Sweep without connections:** the sweep returns before any database access when no connection is open, so idle instances (and cached test contexts) hold no database connection every second.
- **Test instance pool:** the Cucumber steps of US-161 start their own application instance, which stays open until the end of the run; it uses a pool of at most 4 connections that releases idle ones, because a full pool exhausted the connection slots of the test PostgreSQL and broke the instance of the US-158 scenarios.
- **Slow consumer:** a client that does not read sees 1006 instead of the 1008 `slow-consumer` status; the integration test accepts both, and `PresenceRegistryTests` verifies the exact status.
