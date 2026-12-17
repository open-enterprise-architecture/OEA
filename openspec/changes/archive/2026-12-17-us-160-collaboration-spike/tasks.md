# Tasks

## 1. Operation model and rebase (frontend)

- [x] 1.1 `frontend/src/features/diagram/collab/operations.ts` and `apply.ts`: the five kinds of D1 and the application of D2 as a pure function, with the drop reasons `deleted`, `duplicate`, `unknown` and `invalid`; the limits come from `CANVAS_LIMITS` (`api/diagramView.ts`).

  Verification, `apply.spec.ts`, parameterized with `it.each`:
  - each kind sets its attribute; a later operation on the same attribute wins; different attributes of one shape are both kept; a rename of the entity of a deleted shape is applied;
  - move, resize and delete of a deleted shape are dropped with `deleted`; an add with a known ID, deleted or not, with `duplicate`; an operation on an unknown shape or entity with `unknown`;
  - x and y of −100000 and 100000 accepted, −100000.01 and 100000.01 dropped with `invalid`; width and height of 1 and 10000 accepted, 0.99 and 10000.01 dropped; 12.34 accepted, 12.345 dropped; a name of 1 and of 255 characters accepted, one of 256 characters and a blank one dropped; a dropped operation changes nothing.

- [x] 1.2 `collab/rebase.ts`: confirmed state, pending operations, displayed state and the three steps of D3, the handling of `dropped`, and the removal and report of pending operations on deleted shapes.

  Verification, `rebase.spec.ts`:
  - an own operation is displayed at once and removed from pending when confirmed;
  - an own operation the server drops is removed from pending, the display falls back to the confirmed value, and the drop is reported; a `dropped` for an operation no longer pending changes nothing;
  - a remote operation on another attribute keeps the pending value displayed;
  - a remote operation on the same attribute is shown only after the own operation is confirmed before it, and the own value wins when ordered after it;
  - a remote delete drops the pending moves of the shape and reports them;
  - concurrent rename and move end with both values (US-160 AC2).

- [x] 1.3 Randomized convergence test (`convergence.spec.ts`, D7): a seeded generator, a simulated sequencer and 20 clients with random delivery delays, 150 shapes, 500 operations per run of all five kinds (invalid values and stale targets included), 200 fixed seeds.

  Verification: every run ends with identical displayed states equal to the sequencer state, and every operation not overwritten or dropped is visible; a failure prints the seed (US-160 AC1, REQ-202 AC5).

## 2. Canvas adapter (frontend)

- [x] 2.1 `collab/vueFlowAdapter.ts` (D4): displayed state to Vue Flow nodes with `ptToPx`; the dragged node keeps the last position Vue Flow reported for it; the release creates one `shape.move` with `pxToPt` and `limitPosition`; a remote delete of the dragged shape ends the drag without a move.

  Verification, `vueFlowAdapter.spec.ts` (jsdom): nodes in px for the displayed state; during a drag a remote move of the dragged shape leaves its node at the reported position and a remote move of another shape moves that node; the release creates exactly one `shape.move`, a release beyond 100000 pt creates the move to 100000.

- [x] 2.2 `collab/CollabCanvas.stories.ts` (D4, D7): Vue Flow with the adapter and a simulated server; not a screen of `docs/screens/SCREENS.md`.

  Verification, play function run by `npm run test:stories` in Chromium: a real pointer drag of a node, during which 20 remote moves of the dragged shape and of other shapes arrive; the dragged node stays under the pointer (its box contains the pointer after every remote move) and the others move; after the release and the confirmation the node shows the server value at all simulated participants; a remote delete during a second drag removes the node, ends the drag and sends no move (US-160 AC3).

## 3. Relay prototype and measurement (backend, test scope)

- [x] 3.1 Add `spring-boot-starter-websocket` to `backend/pom.xml` in the **test scope** (D5). No production class and no production configuration uses it.

  Verification: `./mvnw license:add-third-party` and `python3 scripts/generate_third_party_licenses.py --check` pass with `THIRD-PARTY-LICENSES.md` unchanged; `BOOT-INF/lib` of the packaged jar (`./mvnw -DskipTests package`) contains no `spring-websocket` and no `spring-messaging`.

- [x] 3.2 `backend/src/test/java/io/oea/collab/spike/`: the handler registered by a `@TestConfiguration` in a context of its own, the sequencer applying D2 to 150 in-memory shapes, and the pointer relay of D5.

  Verification: a sequencer test with 20 concurrent senders gives gap-free `serverSeq` values from 1 and the same final state as the sequential application of the assigned order; a move of a deleted shape is answered with `dropped` and `deleted` to the sender only and gets no `serverSeq`; a move to 100000 is applied and one to 100000.01 is dropped with `invalid`; the existing application context tests stay green (the handler is not registered there).

- [x] 3.3 Latency test `CollaborationRelayLatencyIT` (D6, failsafe): 20 clients, 150 shapes, 10 s of pointers at 20 per second and moves at 1 per second per client; report p50, p95 and p99 per kind.

  Verification: pointer p95 below 500 ms and change p95 below 2 s (critical thresholds of REQ-202); the report is printed in the test output.

## 4. Result and documentation

- [x] 4.1 ADR-047: add the section "Validation result" with the p50/p95/p99 values of a local run and of the CI run, the 200 convergence runs, the drag test and the verdict whether ADR-047 holds; state that the reference-hardware measurement stays with the nightly run (REQ-202).
- [x] 4.2 REQ-199 and REQ-202: Notes on the spike and its result; US-160 status `done`; UC-24 "Realizing Components" lists US-160.
- [x] 4.3 Regenerate `requirements/traceability.md` (`python3 scripts/generate_traceability.py`) and run `python3 scripts/validate_links.py`.

## 5. Checks

- [x] 5.1 `./mvnw verify` (with the ITs), `npm run type-check`, `npx vitest run --project unit`, `npm run test:stories`, `openspec validate us-160-collaboration-spike --strict`, `openspec validate --specs --strict`, markdownlint with `--config .markdownlint.json`, `generate_third_party_licenses.py --check`.

  Result: `npm run test:stories` does not run in the development environment (Chromium lacks system libraries); the story was compiled with `storybook build` and its run is left to CI, see ADR-047 "Validation result".
