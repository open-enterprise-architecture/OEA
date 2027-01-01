# US-179: Keep Document Text Written Offline

**ID**: US-179
**Story Points**: 13
**Status**: done
**Sprint**: S22
**Implementation**: OpenSpec change `us-179-offline-document-text` (change 8b of S22, owner decisions 2026-12-25)

## Story

As Michael – Solution Architect, I want what I write in a document without a connection to stay on my device, also when I reload the page or have to log in again, so that I can work on the train without losing text.

## Reference

**Use Case**: [UC-24: Collaborate on the architecture in real time](../use-cases/UC-24-collaborate-in-real-time.md) (A2, E1), [UC-09: Document an Entity in a Structured Way](../use-cases/UC-09-document-solution-architecture-arc42.md)
**Persona**: [SH-04: Michael – Solution Architect](../../business-analysis/stakeholders/SH-04-michael-solution-architect.md)
**Requirements**: [REQ-199: Concurrent editing with automatic merge](../req/REQ-199-co-editing-automatic-merge.md) (AC4), [REQ-203: Authorization and audit of collaboration sessions](../req/REQ-203-collaboration-security.md), [REQ-130: Accessibility WCAG 2.1 Level AA](../req/REQ-130-wcag-accessibility.md)
**ADR**: [ADR-047: Architecture of real-time collaboration](../../adrs/ADR-047-real-time-collaboration.md)

## Acceptance Criteria

**AC1** (Kept on the device):

- Given: Michael writes in a chapter and his connection breaks
- When: he writes on and closes or reloads the tab
- Then: he is told that his text is kept on this device, and the tab closes without a question

**AC2** (Merged on return):

- Given: text of Michael is kept, and Anna changed the same chapter meanwhile
- When: he opens the application with a connection again
- Then: his text and that of Anna are merged, no word twice, also if he does not open the document

**AC3** (Continue writing):

- Given: text of a chapter is kept
- When: Michael opens the chapter
- Then: he sees the merged text with his words and writes on

**AC4** (New login):

- Given: Michael's session ended while text was kept
- When: he logs in again
- Then: his text is merged; another person who logs in on the device neither sees nor transfers it

**AC5** (Not applied):

- Given: text is kept, and the chapter was deleted or the document is read-only meanwhile
- When: the connection returns
- Then: nothing is written, and Michael finds the text in a list with the reason, where he can copy or discard it; a text that is too long after the merge or cannot be merged is listed too

**AC6** (Title and alias):

- Given: Michael renamed a chapter without a connection
- When: the connection returns
- Then: the name is applied; if somebody renamed the chapter meanwhile, that name stays and Michael's is in the list

**AC7** (Permission withdrawn):

- Given: text is kept, and Michael may no longer change the document
- When: the connection returns
- Then: nothing is written, the text is deleted from the device, and he is told how many chapters are concerned

**AC8** (Logout):

- Given: text of 2 chapters is kept
- When: Michael logs out
- Then: he is asked first; "Log out" deletes the text from the device

**AC9** (Not possible to keep):

- Given: the device cannot keep the text (no key, no space)
- When: Michael writes without a connection
- Then: the page says that the text is not kept, and closing the tab asks first

**AC10** (Resolve line by line):

- Given: a text is listed as too long or not mergeable, or a name was changed by somebody else
- When: Michael resolves it
- Then: he takes his lines, the current ones or both per conflict or edits the text, as in the merge window of the go-live; the page warns about more than 100,000 characters and saves only a text without open conflicts

## Technical Notes

- Owner decision 2026-12-26: a name changed meanwhile and a text that is too long or cannot be merged are listed too and resolved line by line as on GitHub; the length is checked only when resolving
- Owner decisions 2026-12-25: writing goes on offline, the text is kept encrypted on the device and merged on reconnect; texts of a chapter that was deleted or is read-only come into a list
- Affected components: SCR-069 (status, notice), SCR-010 (status), SCR-073 (new: texts not applied, resolve), SCR-070 (shares its merge component)
- API endpoints: none new; the document socket handshakes (`getEntityDocumentCollaboration`, `getSolutionDocumentCollaboration`) get an optional query parameter `background`, so that the transfer without an open page does not extend the idle timeout of the login session (as US-169)
- Kept text is deleted from the device only when it is saved, not when the server only confirmed it: confirmed text whose author left reaches the chapter only when somebody opens it again
- Database changes: none

## Definition of Done

- [ ] Acceptance criteria met
- [ ] Code review by a second person
- [ ] Tests written (unit, integration, story)
- [ ] Documentation updated (manual)

## Dependencies

- Waiting for: US-164, US-169, US-178
- Blocks: –
