# Tasks

## 1. Contract

- [x] 1.1 `api/openapi.yaml`: `GET /diagrams/{id}/collaboration` (`getDiagramCollaboration`, new tag `Collaboration` declared with a description, `UuidIdParam`, `entity:read`) with the responses 101, 400, 401, 403 (`forbidden`, `csrf-rejected`), 404 and 429; in the description the subprotocol, the order of the checks, the close codes of design D5 and the message protocol of D2; schemas `CollaborationClientMessage` and `CollaborationServerMessage` with the limits of D2. `.redocly.lint-ignore.yaml`: `operation-2xx-response` for the operation, with the reason in the header comment.

  Verification: Redocly lint without new problems, `check_openapi_conventions.py` with its test, `check_openapi_authorization.py` with `test_check_openapi_authorization.py`; the generated interface `CollaborationApi` compiles.

## 2. Backend

- [x] 2.1 `spring-boot-starter-websocket` to the main scope; regenerate the licenses. `api/collaboration/CollaborationController implements CollaborationApi` performs the upgrade with `DefaultHandshakeHandler` after the checks of D1 in their order (service account, origin with the normalization shared with `CsrfOriginFilter`, `oea.collaboration.enabled`, diagram exists, upgrade and subprotocol); no `@EnableWebSocket` handler mapping. `OperationCoverageCheck`, `NotImplementedInterceptor` and `SecuritySchemeCoverageCheck` stay unchanged and accept the operation.

  Verification, `CollaborationHandshakeTests` (real WebSocket client against the started server, through all filters), parameterized:
  - 101 with the subprotocol echoed, for a person with `entity:read` and the own origin, with an origin of `oea.security.cors.allowed-origins`, and for the local system admin account;
  - 401 without a session and with a revoked session; 403 `forbidden` without `entity:read` with an `authz.denied` audit event; 403 `password-change-required` for a session that must change its password; 403 `forbidden` for a service account with `entity:read` (bearer); 403 `csrf-rejected` for a foreign origin and for a missing origin;
  - 404 for an unknown and for a deleted diagram; 400 without the subprotocol and for a plain `GET` without upgrade headers;
  - 429 when the request limit of the principal is reached (the last allowed request upgrades, the next is refused);
  - with `oea.collaboration.enabled=false` an authorized handshake answers 404;
  - the application starts with the operation (coverage checks pass); `generate_third_party_licenses.py --check` passes.

- [x] 2.2 `app/diagram/collaboration/`: `PresenceRegistry`, participants and colours (D3, D4), message parsing and validation (D2), relay through `ConcurrentWebSocketSessionDecorator`, limits as properties.

  Verification, `CollaborationPresenceTests`:
  - welcome lists the present participants; join and leave reach the others; the sender never gets its own pointer or selection;
  - colours: the same person gets the same colour in two connections; the local system admin account gets index 0; a second person whose preferred index is held gets the next free index; with all 12 indices held, the 13th person gets the preferred index;
  - pointer at x and y −100000 and 100000 relayed, −100000.01 and 100000.01 ignored, 12.34 relayed and 12.345 ignored, `null` relayed; a selection of 0 and of 100 IDs relayed, 101 ignored, a non-UUID ignored; an unknown type and malformed JSON ignored;
  - the 9th invalid message keeps the connection, the 10th closes it with 1008 `invalid-messages`;
  - a frame of 4096 bytes is accepted, one of 4097 bytes closes with 1009;
  - the 50th participant of a diagram joins, the 51st is closed with 1013 `diagram-full` and nobody receives its `joined` (default limit); with `max-connections` set to 3 in the test, the 3rd connection of the instance joins and the 4th is closed with 1013 `instance-full`;
  - with the `MutableClock`: 30 pointers within one second are relayed, the 31st is dropped and the connection stays open; the next second relays again;
  - a consumer that does not read is closed with 1008 `slow-consumer` while the others keep receiving;
  - no row in any table and no audit event after a session with pointers and selections (REQ-197 AC4).

- [x] 2.3 `CollaborationSweep` (D5): liveness with ping frames, the read-only session check as a new method of `Sessions` (one query for all connections), `entity:read`, diagram existence (one query), activity touch; `PermissionResolver.evictAll()` evicts again after the commit of the surrounding transaction.

  Verification, `CollaborationAccessTests`, calling `sweep()` directly with the `MutableClock`:
  - a connection whose last frame is 2999 ms old stays and gets a ping; at 3000 ms it is closed with 1001 `timeout`, and the others receive `left`;
  - a revoked session closes with 4401 at the next run; a person deactivated meanwhile closes with 4401; the revocation of the last role with `entity:read` closes with 4403; a role revoked while another role with `entity:read` remains keeps the connection; a deleted diagram closes all its connections with 4404; the others receive `left` each time;
  - idle timeout: with only pongs, the session is still valid at idle timeout minus 1 ms and the connection closes with 4401 at the idle timeout; with a pointer message every minute the session stays valid beyond it; the check neither refreshes an OIDC session's IdP token nor writes to `login_sessions` when nothing changed;
  - `evictAll()` inside a transaction: a permission look-up between the eviction and the commit does not survive the commit;
  - one end-to-end case with the real scheduler: a revoked role closes the connection within 5 s of real time.

- [x] 2.4 Cucumber `collaboration-presence.feature` for US-161 AC1, AC2, AC5 and AC6, with steps that open WebSocket clients.

## 3. Frontend

- [x] 3.1 `features/diagram/collab/session.ts` (D7), `vite.config.ts` proxy with `ws: true`.

  Verification, `session.spec.ts` with a fake WebSocket and fake timers:
  - the URL uses `wss:` on an `https:` page and `ws:` on an `http:` page, with the subprotocol;
  - the backoff sequence 1, 2, 4, 8, 16, 30, 30 s and its reset after a `welcome`; no reconnect after 4401, 4403 and 4404; on 1013 a retry after 30 s;
  - after three failed handshakes without `welcome` the diagram is read: 403 and 404 stop with their message, 200 shows "Live collaboration is not available." and keeps retrying; after two failed handshakes nothing is read;
  - 20 pointer moves within one second send 20 messages, the 21st waits for the next second; an unchanged pointer is not sent; coordinates are rounded to two decimals; leaving the canvas sends `null`;
  - the state follows welcome, joined, left, pointer and selection, and is cleared when the page leaves.

- [x] 3.2 Participants and status in the header of the diagram page (D8); tokens `--oea-collab-1` to `--oea-collab-12` for light and dark in `design-tokens/colors.css`.

  Verification, `DiagramParticipants.spec.ts`:
  - with 5 participants 5 avatars and no "+N"; with 6, 5 avatars and "+1"; "+N" opens the list of all names with the keyboard;
  - the own participant first with "(you)"; the list's accessible name "Participants (N)" and each avatar's accessible name with the display name;
  - each status text of D8 in the `role="status"` region;
  - token contrast (unit test reading `colors.css`): each colour at least 3:1 against the canvas background and its label text at least 4.5:1, in light and dark mode.

- [x] 3.3 Pointer and selection layer on the canvas (D8).

  Verification, `CollabPresenceLayer.spec.ts`: position at zoom 1 and 2 and after a pan; a `null` pointer hides; the layer is `aria-hidden="true"` with `pointer-events: none`; two participants on one shape give two stacked outlines; an unknown shape ID is ignored; no transition under `prefers-reduced-motion`.

- [x] 3.4 Screens: stories on SCR-021 with three participants, pointers and selections, and on SCR-067 with seven participants ("+2"), "Reconnecting…" and "Access to this diagram was withdrawn."; SCR-021 and SCR-067 descriptions in `docs/screens/SCREENS.md`.

  Verification: `check_screens.py`; the story accessibility check without violations.

## 4. Documentation

- [x] 4.1 `manual/usage/diagrams.md` (en, de): participants, pointers, selections, status texts; covers US-161.
- [x] 4.2 `manual/setup/installation.md` (en, de): the WebSocket upgrade at the reverse proxy (`Upgrade`, `Connection`, read timeout of at least 60 s) and `oea.collaboration.enabled`.
- [x] 4.3 REQ-197, REQ-203: Notes and Implementation; US-161 status `done`; UC-24 Realizing Components; regenerate `requirements/traceability.md`.

## 5. Checks

- [x] 5.1 `./mvnw verify`, `npm run type-check`, `npx vitest run --project unit`, `openspec validate us-161-collaboration-presence --strict`, `openspec validate --specs --strict`, markdownlint, `validate_links.py`, `check_screens.py`, `check_manual.py`, `generate_third_party_licenses.py --check`, the contract checks.
