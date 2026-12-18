import { computed, ref, shallowRef, watch } from 'vue'
import { operationsBetween } from '../collab/diffOperations'
import { nameOf, noteOperationsBetween, type NoteModel } from '../notes/noteModel'
import type { AppliedOperation, CollaborationSession, ReplayGroupResult, ReplayResult, SessionState, SubmitResult, WireOperation } from '../collab/session'
import type { DiagramView, DiagramViewWrite } from '../api/diagramView'
import type { CanvasShape } from '../state/canvasModel'
import type { CanvasEdge } from '../state/edgeModel'
import { setPendingDeletions } from '../../../shared/state/pendingDeletion'
import { createOfflineKeeper, type LoadedRecord, type OfflineKeeper, type WriteOutcome } from './offlineKeeper'
import {
  CONTENT_VERSION,
  MAX_KEPT_OPERATIONS,
  entryOf,
  parse,
  pendingIds,
  serialize,
  withoutKept,
  type ConfirmedState,
  type KeptDeletion,
  type NotAppliedEntry,
  type OfflineContent,
  type ShownState,
} from './offlineContent'
import { groupOperations, packGroups, paceDelay, type ElementLookup } from './replayGroups'

// Editing a diagram without a connection (US-164, design D1, D2, D4 and D5 of us-164-offline-diagram-editing): while the session is lost,
// the canvas keeps its shown state and the base state, counts the changes, writes them encrypted to the device, and on the next welcome
// sends them to the server as a replay, reads the view and lists what was not applied. The canvas tells this module how to read and write
// its state (`OfflineContext`); the rest lives here.

/** The part of the session this module needs. */
export type OfflineSession = Partial<Pick<CollaborationSession, 'replay' | 'viewRead' | 'submit'>> & { state: Pick<SessionState, 'status' | 'canEdit' | 'offlineEditing' | 'operationSeq'> }

export interface OfflineContext {
  diagramId: string
  fetchFn?: typeof fetch
  personId: () => number | undefined
  session: () => OfflineSession | undefined
  /** the shown state, and a replacement of it */
  shown: () => ShownState
  setShown: (state: ShownState) => void
  confirmed: () => ConfirmedState
  setConfirmed: (state: ConfirmedState) => void
  /** the candidate of the shown state without the inputs of incomplete entities */
  candidate: () => DiagramViewWrite
  /** the confirmed state as a request, without what the kept deletions took */
  confirmedRequest: (kept: KeptDeletion[]) => DiagramViewWrite
  /** the requests of a record of another tab */
  requestsOf: (content: OfflineContent) => { base: DiagramViewWrite; candidate: DiagramViewWrite }
  /** reads the view, takes it as the confirmed and shown state and keeps the pending inputs of `held` */
  readView: () => Promise<DiagramView | undefined>
  takeView: (view: DiagramView, held: ShownState) => void
  /** takes the shapes, edges and lines of the kept deletions off the shown state again (after a merge) */
  hideKept: (kept: KeptDeletion[]) => void
  /** puts the elements of the entity back from the confirmed state (a deletion that ended without being applied) */
  showAgain: (entry: KeptDeletion) => void
  deliver: (operation: AppliedOperation) => void
  withUploads: (ops: WireOperation[]) => Promise<WireOperation[]>
  reload: () => void
  /** shows a message under the toolbar; `undefined` clears it */
  tell: (key: string | undefined, params?: Record<string, unknown>) => void
  /** the history of the undo: the offline entries are recorded here */
  recordUndo: (state: ShownState) => void
  dropUndo: () => void
  /** replaces the keeper of the device store (specs) */
  createKeeper?: typeof createOfflineKeeper
  now?: () => number
  sleep?: (ms: number) => Promise<void>
}

/** The pause after the last change before the record is written (ms). */
export const WRITE_DELAY_MS = 500

/** The name of the element a group changes, for its entry. */
function elementOfGroup(group: WireOperation[], shapes: CanvasShape[], edges: CanvasEdge[], notes: NoteModel[] = []): { element: string; entityId?: number; shapes: CanvasShape[]; notes?: NoteModel[] } {
  const ops = group as unknown as Record<string, unknown>[]
  const noteOp = ops.find((op) => String(op.kind).startsWith('note.'))
  if (noteOp) {
    // a note is named by the first 40 characters of its text (US-165)
    const note = notes.find((entry) => entry.id === String(noteOp.target))
    const text = note?.text ?? (typeof noteOp.text === 'string' ? noteOp.text : '')
    return { element: nameOf(text) || '…', shapes: [], notes: notes.filter((entry) => entry.id === String(noteOp.target)) }
  }
  let entityId: number | undefined
  let shape: CanvasShape | undefined
  let edge: CanvasEdge | undefined
  for (const op of ops) {
    const target = String(op.target)
    if (op.kind === 'shape.set' || op.kind === 'shape.remove') shape ??= shapes.find((entry) => entry.id === target)
    else if (op.kind === 'shape.add') shape ??= shapes.find((entry) => entry.id === target) ?? shapes.find((entry) => (typeof op.entityId === 'number' && entry.entityId === op.entityId))
    else if (op.kind === 'edge.set' || op.kind === 'edge.remove' || op.kind === 'edge.add') edge ??= edges.find((entry) => entry.id === target)
    else if (/^[0-9]+$/.test(target)) {
      entityId ??= Number(target)
      shape ??= shapes.find((entry) => entry.entityId === Number(target))
      edge ??= edges.find((entry) => entry.connectionId === Number(target))
    } else if (op.kind === 'entity.create' || op.kind === 'connection.create') {
      shape ??= shapes.find((entry) => entry.newEntity?.key === String(op.newEntityKey ?? target))
    }
  }
  entityId ??= shape?.entityId ?? edge?.connectionId
  const own = entityId !== undefined ? shapes.filter((entry) => entry.entityId === entityId) : shape ? [shape] : []
  return { element: shape?.name || edge?.name || String(ops.find((op) => op.name)?.name ?? '') || '…', ...(entityId !== undefined ? { entityId } : {}), shapes: own }
}

function keyOf(shape: CanvasShape): string {
  return String(shape.entityId ?? shape.newEntity?.key)
}

export function useOfflineEditing(ctx: OfflineContext) {
  const now = ctx.now ?? (() => Date.now())
  const sleep = ctx.sleep ?? ((ms: number) => new Promise<void>((resolve) => setTimeout(resolve, ms)))

  /** deletions the difference of the two states cannot express (D1) */
  const kept = ref<KeptDeletion[]>([])
  /** the changes not applied (D5) */
  const list = ref<NotAppliedEntry[]>([])
  /** the changes counted: operations between the base and the shown state plus the kept deletions */
  const operations = ref(0)
  const baseSeq = ref(0)
  /** the replay is running: the canvas is read-only */
  const merging = ref(false)
  const mergingCount = ref(0)
  /** the record of the page is being read: nothing may be sent meanwhile */
  const restoring = ref(false)
  /** the canvas lost its session while it could edit, or restored a record: the changes wait for the replay */
  const holding = ref(false)
  const summary = ref<{ saved: number; notApplied: number }>()
  const writeState = ref<WriteOutcome | 'idle'>('idle')
  const limitReached = ref(false)
  /** changes made offline that could not be saved because the access ended, with the reason */
  const lost = ref<{ count: number; reason: 'withdrawn' | 'deleted' | 'no-write' }>()
  /** the deletions to confirm after a merge: the dialog opens for the first one */
  const confirming = ref<KeptDeletion>()
  const keeperRef = shallowRef<OfflineKeeper>()
  let others: LoadedRecord[] = []
  let timer: ReturnType<typeof setTimeout> | undefined
  let lastShown: ShownState | undefined
  let lastKey = ''
  let buffer: AppliedOperation[] = []
  let resynced = false
  let blocked = false
  const sent: { at: number; operations: number }[] = []

  const state = () => ctx.session()?.state
  /** the session is lost and the person keeps editing */
  const active = computed(() => !!state()?.offlineEditing && state()!.status !== 'live')
  const sessionEnded = computed(() => state()?.status === 'session-ended')
  const count = computed(() => operations.value)
  const pending = computed(() => pendingIds(kept.value))
  watch(pending, (ids) => setPendingDeletions(ids), { immediate: true })

  /** whether a gesture may be sent live: not while the changes wait for their replay */
  const blocksLive = computed(() => restoring.value || holding.value || merging.value)

  const lookup = (): ElementLookup => {
    const shapes = [...ctx.shown().shapes, ...ctx.confirmed().shapes]
    const edges = [...ctx.shown().edges, ...ctx.confirmed().edges]
    return {
      entityOfShape: (id) => {
        const shape = shapes.find((entry) => entry.id === id)
        return shape ? keyOf(shape) : undefined
      },
      connectionOfEdge: (id) => {
        const edge = edges.find((entry) => entry.id === id)
        return edge ? String(edge.connectionId ?? edge.newConnection?.key) : undefined
      },
    }
  }

  function keptOperations(entries: KeptDeletion[]): WireOperation[] {
    return entries
      .filter((entry) => !entry.toConfirm)
      .map((entry) => ({ kind: 'entity.delete', target: String(entry.entityId), ...(entry.version !== undefined ? { expectedVersion: entry.version } : {}), ...(entry.undoOf !== undefined ? { undoOf: entry.undoOf } : {}) }) as unknown as WireOperation)
  }

  const shownShape = (id: string) => ctx.shown().shapes.some((shape) => shape.id === id)
  /** The key of the shown state: the candidate request and the notes. */
  const stateKey = () => JSON.stringify(ctx.candidate()) + JSON.stringify(ctx.shown().notes ?? [])

  /** The operations between the base and the shown state (without the kept deletions). */
  function diff(): WireOperation[] {
    return [...operationsBetween(ctx.confirmedRequest(kept.value), ctx.candidate()), ...noteOperationsBetween(ctx.confirmed().notes ?? [], ctx.shown().notes ?? [], shownShape)]
  }

  function recount(): number {
    operations.value = diff().length + kept.value.length
    return operations.value
  }

  // ---- the record on the device ----

  function content(): OfflineContent {
    return { v: CONTENT_VERSION, baseSeq: baseSeq.value, base: ctx.confirmed(), shown: { ...ctx.shown(), kept: kept.value }, list: list.value }
  }

  function nothingLeft(): boolean {
    const shown = ctx.shown()
    return operations.value === 0 && list.value.length === 0 && !Object.values(shown.incomplete).some((entry) => entry.fields.length > 0) && kept.value.length === 0
  }

  async function writeNow(): Promise<void> {
    clearTimeout(timer)
    timer = undefined
    const keeper = keeperRef.value
    if (!keeper) return
    if (nothingLeft()) {
      await keeper.clear()
      writeState.value = 'idle'
      return
    }
    writeState.value = await keeper.write(serialize(content()), operations.value + list.value.length)
  }

  function scheduleWrite() {
    if (!keeperRef.value) return
    clearTimeout(timer)
    timer = setTimeout(() => void writeNow(), WRITE_DELAY_MS)
  }

  /** Resolves when the pending write is done: the navigation to the login waits for it (D1). */
  async function flushed(): Promise<void> {
    if (timer !== undefined) await writeNow()
    await keeperRef.value?.flushed()
  }

  // ---- the loss of the session ----

  watch(active, (offline, was) => {
    if (offline && !was) {
      holding.value = true
      blocked = false
      baseSeq.value = state()?.operationSeq ?? 0
      lastShown = copyOf(ctx.shown())
      lastKey = stateKey()
      summary.value = undefined
      recount()
      // at the loss the record is written at once
      void writeNow()
    }
  })

  /** A gesture while offline: counts it, applies the limit of 5,000, records the undo entry and schedules the write (D1, D6, D9). */
  function gesture(): void {
    const key = stateKey()
    if (key === lastKey) return
    const before = lastShown
    const total = diff().length + kept.value.length
    if (total > MAX_KEPT_OPERATIONS && before) {
      // taken back as a whole with the notice
      ctx.setShown(before)
      kept.value = before.kept
      limitReached.value = true
      ctx.tell('diagrams.offline.limit', { limit: MAX_KEPT_OPERATIONS })
      return
    }
    limitReached.value = false
    // the end of the naming of a new shape only commits the name: it is no gesture of its own for the undo
    if (before && !sameBesidesNaming(before, ctx.shown())) ctx.recordUndo(before)
    lastShown = copyOf({ ...ctx.shown(), kept: kept.value })
    lastKey = key
    operations.value = total
    scheduleWrite()
  }

  /** A deep copy: shapes are changed in place (a name typed, a flag cleared), and the state before a gesture must not follow them. */
  function copyOf(state: ShownState): ShownState {
    return JSON.parse(JSON.stringify(state)) as ShownState
  }

  /** Whether two shown states differ only in the naming flags of shapes and the marks of unfinished inputs. */
  function sameBesidesNaming(a: ShownState, b: ShownState): boolean {
    const plain = (state: ShownState) => JSON.stringify({ ...state, kept: undefined, incomplete: undefined, shapes: state.shapes.map((shape) => ({ ...shape, editing: false })) })
    return plain(a) === plain(b)
  }

  /** The state changed without a gesture of the editor (an undo, a deletion kept): count and keep it. */
  function changed(recordUndo = false): boolean {
    const total = diff().length + kept.value.length
    if (total > MAX_KEPT_OPERATIONS) return false
    if (recordUndo && lastShown) ctx.recordUndo(lastShown)
    lastShown = copyOf({ ...ctx.shown(), kept: kept.value })
    lastKey = stateKey()
    operations.value = total
    limitReached.value = false
    scheduleWrite()
    return true
  }

  /** The shown state and the kept deletions as they were before the undo: a refused undo goes back to it. */
  function snapshot(): ShownState {
    return { ...ctx.shown(), kept: kept.value }
  }

  function restoreSnapshot(state: ShownState) {
    ctx.setShown(state)
    kept.value = state.kept
  }

  // ---- kept deletions (D1, D9, D10) ----

  /** Keeps a deletion: `next` is the shown state without the entity. A deletion that would pass the limit of 5,000 is taken back. */
  function keep(entry: KeptDeletion, next: ShownState): boolean {
    const before = snapshot()
    ctx.setShown(next)
    kept.value = [...kept.value, entry]
    if (!changed(true)) {
      restoreSnapshot(before)
      ctx.tell('diagrams.offline.limit', { limit: MAX_KEPT_OPERATIONS })
      return false
    }
    return true
  }

  /** A kept deletion that ended without being applied (cancelled, rejected, undone): the entity is usable again. */
  function release(entityId: number) {
    const entry = kept.value.find((item) => item.entityId === entityId)
    kept.value = kept.value.filter((item) => item.entityId !== entityId)
    if (entry) ctx.showAgain(entry)
    recount()
    scheduleWrite()
  }

  // ---- reading and restoring the record ----

  const person = () => ctx.personId()

  async function open(): Promise<void> {
    const id = person()
    if (id === undefined) return
    try {
      const keeper = (ctx.createKeeper ?? createOfflineKeeper)({ personId: id, diagramId: ctx.diagramId, fetchFn: ctx.fetchFn })
      keeperRef.value = keeper
      const started = keeper.start()
      // the canvas is blocked only while a kept record is read back; without one, editing starts at once
      if (await keeper.hasRecords()) {
        restoring.value = true
        await started
        await loadRecords(keeper)
      } else {
        await started
      }
    } catch {
      // the device cannot be read: the canvas goes on without kept changes
    } finally {
      restoring.value = false
    }
    void whenLive()
  }

  async function loadRecords(keeper: OfflineKeeper) {
    const loaded = await keeper.load()
    if (loaded.discarded > 0) ctx.tell('diagrams.offline.tampered', { count: loaded.discarded })
    others = loaded.others
    const own = loaded.own ? parse(loaded.own.content) : undefined
    if (loaded.own && !own) await keeper.clear()
    if (own) restore(own)
  }

  function restore(own: OfflineContent) {
    list.value = own.list
    baseSeq.value = own.baseSeq
    if (own.shown && own.base) {
      ctx.setConfirmed(own.base)
      ctx.setShown(own.shown)
      kept.value = own.shown.kept ?? []
      holding.value = true
      lastShown = copyOf(snapshot())
      lastKey = stateKey()
      recount()
    }
  }

  // ---- the replay (D4) ----

  /** Runs when the session is live: replays what is kept, reads the view and lists what was not applied. */
  async function whenLive(): Promise<void> {
    const session = ctx.session()
    if (!session || session.state.status !== 'live' || merging.value || restoring.value || blocked) return
    const hasOthers = others.length > 0
    if (!holding.value && !hasOthers) return
    if (!session.state.canEdit) {
      await lose()
      return
    }
    merging.value = true
    buffer = []
    resynced = false
    ctx.tell(undefined)
    try {
      if (holding.value) await replayOwn()
      // `finish` ended the merge of the own record: the records of closed tabs follow while the session is live
      if (hasOthers && others.length > 0 && !holding.value && ctx.session()?.state.status === 'live') {
        merging.value = true
        buffer = []
        resynced = false
        await replayOthers()
      }
    } finally {
      merging.value = false
    }
  }

  /** The session is back but the right to edit is gone: nothing is replayed (D1). */
  async function lose() {
    const lostChanges = operations.value + list.value.length
    holding.value = false
    kept.value = []
    list.value = []
    operations.value = 0
    others = []
    await keeperRef.value?.clear()
    ctx.reload()
    lost.value = { count: lostChanges, reason: 'no-write' }
  }

  /** The access ended while changes were kept (4403, 4404): they are deleted and the canvas names how many and why (D1). */
  async function accessEnded(reason: 'withdrawn' | 'deleted') {
    const lostChanges = operations.value + list.value.length
    if (!holding.value && lostChanges === 0) return
    await clear()
    lost.value = { count: lostChanges, reason }
  }

  async function sendMessage(session: OfflineSession, base: number, groups: WireOperation[][]): Promise<ReplayResult> {
    for (let attempt = 0; attempt < 4; attempt++) {
      const total = groups.reduce((sum, group) => sum + group.length, 0)
      const wait = paceDelay(sent, total, now())
      if (wait > 0) await sleep(wait)
      const prepared: WireOperation[][] = []
      for (const group of groups) prepared.push(await ctx.withUploads(group))
      sent.push({ at: now(), operations: total })
      mergingCount.value = Math.max(0, mergingCount.value)
      const result = await session.replay!(base, prepared)
      if (result.ok || result.code !== 'rate-limited') return result
      await sleep(1_100)
    }
    return { ok: false, code: 'rate-limited', message: '' }
  }

  interface Outcome {
    applied: number
    entries: NotAppliedEntry[]
    /** the replay stopped before the end */
    stopped?: 'connection-lost' | 'forbidden' | 'failed'
  }

  /** Sends the groups of a base state in messages of whole groups; groups not applied become entries. */
  async function sendGroups(base: number, groups: WireOperation[][], shapes: CanvasShape[], edges: CanvasEdge[], notes: NoteModel[] = []): Promise<Outcome> {
    const session = ctx.session()!
    const packed = packGroups(base, groups)
    const entries: NotAppliedEntry[] = packed.limited.map((group) => entryOf(crypto.randomUUID(), group, { outcome: 'limit' }, elementOfGroup(group, shapes, edges, notes)))
    let applied = 0
    mergingCount.value = groups.reduce((sum, group) => sum + group.length, 0)
    for (const message of packed.messages) {
      const result = await sendMessage(session, base, message)
      if (!result.ok) {
        if (result.code === 'connection-lost') return { applied, entries, stopped: 'connection-lost' }
        if (result.code === 'forbidden') return { applied, entries, stopped: 'forbidden' }
        return { applied, entries, stopped: 'failed' }
      }
      const byIndex = new Map<number, ReplayGroupResult>(result.results.map((entry) => [entry.index, entry]))
      message.forEach((group, index) => {
        const answer = byIndex.get(index)
        if (answer?.outcome === 'applied') applied++
        else entries.push(entryOf(crypto.randomUUID(), group, answer ?? { outcome: 'rejected', code: 'internal' }, elementOfGroup(group, shapes, edges, notes)))
      })
    }
    return { applied, entries }
  }

  /** Reads the view after the replay; a `resync` during the read (an `applied` was missed) reads once more. */
  async function readStable(): Promise<DiagramView | undefined> {
    for (let round = 0; round < 3; round++) {
      resynced = false
      const view = await ctx.readView()
      if (!view) return undefined
      if (!resynced) return view
    }
    return ctx.readView()
  }

  async function finish(entries: NotAppliedEntry[], applied: number, groupKept: KeptDeletion[], held: ShownState, rejectedDeletions: Set<number>) {
    list.value = [...entries, ...list.value]
    await keeperRef.value?.flushed()
    const view = await readStable()
    if (!view) {
      // the canvas cannot be brought up to date this way: the list is kept and the page reads the view again
      holding.value = false
      kept.value = []
      operations.value = 0
      lastKey = ''
      await keeperRef.value?.write(serialize({ v: CONTENT_VERSION, baseSeq: baseSeq.value, list: list.value }), list.value.length)
      ctx.reload()
      return
    }
    const session = ctx.session()
    session?.viewRead?.(view.operationSeq)
    ctx.takeView(view, held)
    baseSeq.value = view.operationSeq
    // deletions not sent stay kept and hidden: the dialog asks after the merge
    kept.value = groupKept.filter((entry) => entry.toConfirm)
    ctx.hideKept(kept.value)
    groupKept.filter((entry) => rejectedDeletions.has(entry.entityId)).forEach((entry) => ctx.showAgain(entry))
    holding.value = false
    ctx.dropUndo()
    const after = buffer.filter((operation) => operation.serverSeq > view.operationSeq)
    buffer = []
    merging.value = false
    after.forEach((operation) => ctx.deliver(operation))
    summary.value = { saved: applied, notApplied: entries.length }
    lastShown = copyOf(snapshot())
    lastKey = stateKey()
    recount()
    confirming.value = kept.value[0]
    await writeNow()
  }

  async function replayOwn(): Promise<void> {
    const shown = ctx.shown()
    const held = { ...shown, kept: kept.value }
    const groupKept = kept.value
    const ops = [...diff(), ...keptOperations(groupKept)]
    const groups = ops.length > 0 ? groupOperations(ops, lookup()) : []
    const outcome = groups.length > 0 ? await sendGroups(baseSeq.value, groups, shown.shapes, shown.edges, shown.notes ?? []) : { applied: 0, entries: [] as NotAppliedEntry[], stopped: undefined }
    if (outcome.stopped === 'connection-lost') return
    if (outcome.stopped === 'forbidden') return void (await lose())
    if (outcome.stopped === 'failed') {
      blocked = true
      ctx.tell('diagrams.offline.replayFailed')
      return
    }
    const rejectedDeletions = new Set(outcome.entries.filter((entry) => entry.deletion && entry.entityId !== undefined).map((entry) => entry.entityId!))
    await finish(outcome.entries, outcome.applied, groupKept, held, rejectedDeletions)
  }

  /** Records of closed tabs are replayed one after another, each with its own `baseSeq`; what is not applied joins the list. */
  async function replayOthers(): Promise<void> {
    const pendingRecords = others
    others = []
    for (const record of pendingRecords) {
      const parsed = parse(record.content)
      if (!parsed) {
        await keeperRef.value?.discard(record.tabId)
        continue
      }
      let entries: NotAppliedEntry[] = parsed.list
      let applied = 0
      if (parsed.shown && parsed.base) {
        const requests = ctx.requestsOf(parsed)
        const keptOthers = parsed.shown.kept ?? []
        const shownShapeIds = new Set(parsed.shown.shapes.map((shape) => shape.id))
        const ops = [...operationsBetween(withKeptRequest(requests.base, keptOthers), requests.candidate), ...noteOperationsBetween(parsed.base.notes ?? [], parsed.shown.notes ?? [], (id) => shownShapeIds.has(id)), ...keptOperations(keptOthers)]
        const lookupOthers: ElementLookup = {
          entityOfShape: (id) => {
            const shape = [...parsed.shown!.shapes, ...parsed.base!.shapes].find((entry) => entry.id === id)
            return shape ? keyOf(shape) : undefined
          },
          connectionOfEdge: (id) => {
            const edge = [...parsed.shown!.edges, ...parsed.base!.edges].find((entry) => entry.id === id)
            return edge ? String(edge.connectionId ?? edge.newConnection?.key) : undefined
          },
        }
        const groups = ops.length > 0 ? groupOperations(ops, lookupOthers) : []
        if (groups.length > 0) {
          const outcome = await sendGroups(parsed.baseSeq, groups, parsed.shown.shapes, parsed.shown.edges, parsed.shown.notes ?? [])
          if (outcome.stopped) {
            others = [record, ...pendingRecords.slice(pendingRecords.indexOf(record) + 1)]
            return
          }
          entries = [...outcome.entries, ...entries]
          applied = outcome.applied
        }
      }
      list.value = [...entries, ...list.value]
      summary.value = { saved: (summary.value?.saved ?? 0) + applied, notApplied: (summary.value?.notApplied ?? 0) + entries.length }
      await keeperRef.value?.discard(record.tabId)
    }
    const view = await readStable()
    if (view) {
      ctx.session()?.viewRead?.(view.operationSeq)
      ctx.takeView(view, { ...ctx.shown(), kept: kept.value })
      baseSeq.value = view.operationSeq
      ctx.hideKept(kept.value)
    }
    await writeNow()
  }

  function withKeptRequest(request: DiagramViewWrite, entries: KeptDeletion[]): DiagramViewWrite {
    const gone = new Set(entries.flatMap((entry) => entry.shapes.map((shape) => shape.id)))
    if (gone.size === 0) return request
    const edges = new Set(entries.flatMap((entry) => entry.edges.map((edge) => edge.id)))
    const lines = new Set(entries.flatMap((entry) => entry.lines.map((line) => line.id)))
    return { ...request, shapes: request.shapes.filter((shape) => !gone.has(shape.id)), edges: (request.edges ?? []).filter((edge) => !edges.has(edge.id)), hierarchyLines: (request.hierarchyLines ?? []).filter((line) => !lines.has(line.id)) }
  }

  // ---- what reaches the canvas meanwhile ----

  /** An `applied` message during the merge: kept until the view is read (D4). Returns whether it was taken. */
  function buffering(operation: AppliedOperation): boolean {
    if (!merging.value) return false
    buffer.push(operation)
    return true
  }

  /** The session asks for a read: during the merge it is done after the replay; after an offline phase the replay does it. Returns whether handled. */
  function onResync(): boolean {
    if (merging.value) {
      resynced = true
      return true
    }
    if (holding.value) {
      void whenLive()
      return true
    }
    return false
  }

  // ---- the list ----

  function discard(id: string) {
    list.value = list.value.filter((entry) => entry.id !== id)
    summary.value = summary.value ? { ...summary.value, notApplied: list.value.length } : undefined
    void writeNow()
  }

  /** Takes an entry off the list after "Apply" went through. */
  function applied(id: string) {
    discard(id)
  }

  /** The dialog after the merge ended: "Delete" applied the deletion, "Cancel" lists it as not confirmed. */
  function confirmed(entityId: number, deleted: boolean) {
    const entry = kept.value.find((item) => item.entityId === entityId)
    confirming.value = undefined
    if (!entry) return
    if (!deleted) {
      list.value = [
        {
          id: crypto.randomUUID(),
          element: entry.name,
          reason: 'unconfirmed',
          changes: [{ what: 'deleted' }],
          ops: [],
          shapes: entry.shapes,
          entityId,
          deletion: true,
        },
        ...list.value,
      ]
      release(entityId)
    } else {
      kept.value = kept.value.filter((item) => item.entityId !== entityId)
      recount()
    }
    confirming.value = kept.value[0]
    void writeNow()
  }

  /** The record is deleted for good (the logout, a withdrawn access). */
  async function clear() {
    kept.value = []
    list.value = []
    holding.value = false
    operations.value = 0
    await keeperRef.value?.clear()
  }

  return {
    kept,
    list,
    count,
    baseSeq,
    merging,
    mergingCount,
    restoring,
    holding,
    summary,
    writeState,
    limitReached,
    lost,
    accessEnded,
    confirming,
    active,
    sessionEnded,
    pending,
    blocksLive,
    open,
    whenLive,
    gesture,
    changed,
    keep,
    release,
    snapshot,
    restoreSnapshot,
    recount,
    buffering,
    onResync,
    discard,
    applied,
    confirmedDeletion: confirmed,
    flushed,
    clear,
    withoutKept: <T extends { id: string }>(items: T[], pick: (entry: KeptDeletion) => T[]) => withoutKept(items, kept.value, pick),
  }
}

export type OfflineEditing = ReturnType<typeof useOfflineEditing>
export type { SubmitResult }
