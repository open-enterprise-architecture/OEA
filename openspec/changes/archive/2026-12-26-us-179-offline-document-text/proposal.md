# Proposal

## Why

Change 8b of S22, owner decisions of 2026-12-25. Since US-178 a person keeps writing in a chapter without a connection, but the text lives in the open page only: a reload, a closed tab or a new login loses it. Diagrams (US-164) and solutions (US-169) keep such changes encrypted on the device.

## Traceability

| Artifact | Reference |
|---|---|
| Use Case | [UC-24: Collaborate on the architecture in real time](../../../../requirements/use-cases/UC-24-collaborate-in-real-time.md) (A2, E1) |
| User Story | [US-179: Keep document text written offline](../../../../requirements/user-stories/US-179-write-document-offline.md) |
| Requirements | [REQ-199](../../../../requirements/req/REQ-199-co-editing-automatic-merge.md) (AC4), [REQ-203](../../../../requirements/req/REQ-203-collaboration-security.md), [REQ-130](../../../../requirements/req/REQ-130-wcag-accessibility.md) |
| ADRs | [ADR-047](../../../../adrs/ADR-047-real-time-collaboration.md), [ADR-032](../../../../adrs/ADR-032-authorization-model.md) |
| Sprint / Milestone | S22 / v1.x ([Sprint-Plan](../../../../docs/sprint-plan.md)) |

## What Changes

- **Keeping:** text, title and alias of a chapter that are not saved are kept encrypted on the device until they are saved (D1, D2).
- **Resuming:** opening the chapter continues the kept session, so the merge of US-178 applies unchanged (D3).
- **Transfer:** a runner in the application transfers kept chapters that no page has open, over a background connection that extends no login session (D4, D7).
- **Not applied:** a page with the texts and names that could not be applied; a name changed by somebody else and a text that is too long or cannot be merged are resolved line by line as on SCR-070, others offer "Copy text" and "Discard" (D5).
- **Display:** status of the chapter and of the main window; no question on closing a tab whose text is kept (D6).
- **Logout:** the question of US-169 counts the chapters too (D2).

One optional query parameter `background` of the two document socket handshakes (D7); no change of the messages and no migration.

## Capabilities

### Modified Capabilities

- `repository/documentation-co-editing` (new requirements for kept text; requirement "Interrupted session")

## Out of Scope

- Opening a document or another chapter without a connection, and starting the application without one.
- Adding, moving and deleting chapters without a connection.
- Text of the mode "Save" (collaboration switched off): it asks before the tab closes, as today.
