# Proposal

## Why

Change 4 of S22. When the connection of a participant drops, the canvas of SCR-021 becomes read-only, and after the reconnect it shows the saved state and names the changes that were lost (US-162 AC10). UC-24 E1 and REQ-199 AC4 ask for the opposite: the participant keeps editing locally, and the changes are merged on reconnect, nothing of either side lost. On 2026-12-18 the owner decided the following for it:

- The changes are kept encrypted in the browser storage (IndexedDB), as long as the login is valid and after a new login of the same person, at most 5,000 operations.
- When another person changed an element online meanwhile, the online change wins, and the offline change is reported.
- Changes not applied stay in a list where each can be applied or discarded.
- Conflicts count per element in diagrams, and per attribute in the other views, as git merges lines.
- Undo works offline too, and "Add existing" and "Delete from repository" are available offline.

The owner also asked to shorten the test runs without lowering the quality of the tests. The analysis of the runs shows about 10 minutes of the Cucumber job, and some minutes of the unit tests, spent waiting for the next 30-second TOTP step in the logins of the tests (US-164).

## Traceability

| Artifact | Reference |
|---|---|
| Use Case | [UC-24: Collaborate on the architecture in real time](../../../../requirements/use-cases/UC-24-collaborate-in-real-time.md) (E1) |
| User Story | [US-164: Keep editing a diagram while offline](../../../../requirements/user-stories/US-164-offline-diagram-editing.md) |
| Requirements | [REQ-199: Concurrent editing with automatic merge](../../../../requirements/req/REQ-199-co-editing-automatic-merge.md) (AC4), [REQ-203: Authorization and audit of collaboration sessions](../../../../requirements/req/REQ-203-collaboration-security.md), [REQ-130: Accessibility WCAG 2.1 Level AA](../../../../requirements/req/REQ-130-wcag-accessibility.md) |
| ADRs | [ADR-047: Architecture of real-time collaboration](../../../../adrs/ADR-047-real-time-collaboration.md) |
| Sprint / Milestone | S22 / Milestone 5 ([Sprint-Plan](../../../../docs/sprint-plan.md)) |

## What Changes

- **Editing without connection:** a participant who could edit keeps editing when the session is lost. The canvas keeps its unconfirmed state, and shows "Offline – N changes kept on this device". Undo, "Add existing" (offline over the entities the page knows) and "Delete from repository" (confirmed with a preview, at the latest at the merge) stay available. At most 5,000 operations are kept (D1, D6, D9, D10).
- **Device storage:** the state is kept in IndexedDB per person, diagram and tab. It is encrypted with AES-GCM under an offline key the server derives per person. The key is held only in memory, and logout deletes the store after a confirmation (D2, D3, D7).
- **Offline key:** the new operation `GET /me/offline-key` derives the key with HKDF from the key-encryption key and the person ID. It is for persons with `entity:write` only and is not cached (D3).
- **Replay:** on reconnect, the client sends the kept changes as the new session message `replay`, grouped per element with the base `serverSeq`. The server applies each group whole through the path of every operation. It does not apply a group whose element another person changed or removed since (in the diagram, or outside it after the base), and reports it per group in `replayed`. Then the canvas reads the view as its new confirmed state (D4).
- **Changes not applied:** a panel lists the groups not applied with the person, the own and the current value, and "Apply" or "Discard". An element removed meanwhile is added again, and an entity deleted from the repository is created anew (D5).
- **Session ended:** the canvas keeps the changes and offers "Log in again"; the page opened after the login merges them (D1).
- **Test run time:** the Keycloak test container imports the development realm with reusable TOTP codes, so the logins of the tests no longer wait for the next step (D8).
- **Manual:** the diagram page describes offline editing, the list and the logout.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `diagram/diagram-canvas`: a lost connection no longer makes the canvas read-only (modified "Canvas editor").
- `diagram/collaboration-editing`: editing without connection, merge on reconnect, undo without connection, changes not applied, device storage (new requirements).
- `diagram/collaboration-session`: the offline key (new requirement), and the offline state in the status region (modified "Display of presence").

## Impact

- **API:** `api/openapi.yaml` gains `getOfflineKey` (`GET /me/offline-key`), and the session messages `CollaborationReplayMessage` (client) and `CollaborationReplayedMessage` (server).
- **Backend:** the collaboration handler processes `replay` with a conflict check against the operation log and the entity versions and deletions after the base time. A new endpoint derives the offline key from the `KeyRing`. There is no database change. The conflict check reads `diagram_operations` through the existing index `(diagram_id, server_seq, …)`.
- **Frontend:** the session client sends replays and keeps editing while not live. The canvas gets the offline state, the store, the panel "Changes not applied", the offline undo history and the offline variants of "Add existing" and "Delete from repository". The logout asks first when changes are kept.
- **Tests:** the test helper `OidcLogin` no longer sleeps for the next TOTP step; the test realm allows a code again within its step.
- **Security:**
  - The offline key is derived on the server, never stored on the device, and bound to the person.
  - Records are authenticated with person and diagram.
  - A replay passes every check of an operation (permission, limits, rate).
  - Logout removes the store.
