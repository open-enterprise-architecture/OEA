import { reactive } from 'vue'
import { openWith, sealWith } from '../../../shared/offline/offlineCrypto'
import { createKeyHolder } from '../../../shared/offline/offlineKeys'
import { MAX_CHANGES, targetOf, type ChangeInput, type KeptChange } from './changes'
import { solutionStore, type SolutionRecord, type SolutionStore } from './solutionStore'

// The changes of a person kept in solutions (US-169, design D2 of us-169-offline-solution-saving). One object per person and window: it
// decrypts the records of a solution once and keeps them in memory (reactive, for the views), writes every change under the Web Lock
// `oea-offline-solution:<personId>:<solutionId>` (held for that step only, never during a request), and names the record it changed on the
// BroadcastChannel `oea-offline-solution`, so that other tabs read that record again. The channel carries IDs only.

const AAD_PREFIX = 'oea-offline-solution-v1'
const CHANNEL = 'oea-offline-solution'

/** How a save ended: kept on the device, kept in memory only (no key), refused by the limit, or failed (quota, private mode). */
export type KeepOutcome = 'kept' | 'memory' | 'limit' | 'failed'

export interface SolutionOfflineOptions {
  personId: number
  fetchFn?: () => typeof fetch | undefined
  store?: () => SolutionStore
  /** replaced by specs: the channel the tabs talk on */
  channel?: () => Pick<BroadcastChannel, 'postMessage' | 'close'> & { onmessage: ((event: MessageEvent) => void) | null }
}

const additionalData = (personId: number, solutionId: string, changeId: string) => `${AAD_PREFIX}|${personId}|${solutionId}|${changeId}`

export function createSolutionOffline(options: SolutionOfflineOptions) {
  const personId = options.personId
  const store = () => (options.store ?? solutionStore)()
  const holder = createKeyHolder(options.fetchFn)
  const state = reactive({
    /** the changes of the solutions loaded, in the order they were made */
    changes: {} as Record<string, KeptChange[]>,
    /** records that could not be opened and were deleted since the person last looked */
    unreadable: 0,
    /** changes that could not be written to the device (no key, or it refused a write) live in memory only */
    memoryOnly: false,
    /** the key was never fetched: only changes in memory are possible */
    started: false,
  })
  const listeners = new Set<(solutionId: string) => void>()
  // a solution is read from the device once; later changes of other tabs arrive by name
  const loaded = new Map<string, Promise<void>>()
  let channel: ReturnType<NonNullable<SolutionOfflineOptions['channel']>> | undefined

  function emitChanged(solutionId: string) {
    for (const listener of listeners) listener(solutionId)
  }

  async function exclusive<T>(solutionId: string, work: () => Promise<T>): Promise<T> {
    const locks = store().locks()
    if (!locks) return work()
    return (await locks.request(`oea-offline-solution:${personId}:${solutionId}`, work)) as T
  }

  /** Fetches the key of the person (once); without one the changes stay in memory. */
  async function start(): Promise<void> {
    await holder.start()
    state.started = true
    if (!channel) {
      try {
        channel = options.channel ? options.channel() : typeof BroadcastChannel !== 'undefined' ? (new BroadcastChannel(CHANNEL) as never) : undefined
        if (channel) channel.onmessage = (event) => void onMessage(event.data)
      } catch {
        channel = undefined
      }
    }
  }

  function tell(solutionId: string, changeId: string) {
    try {
      channel?.postMessage({ personId, solutionId, changeId })
    } catch {
      // the other tabs read the records at their next start
    }
  }

  async function onMessage(data: { personId?: number; solutionId?: string; changeId?: string } | undefined) {
    if (!data || data.personId !== personId || typeof data.solutionId !== 'string' || typeof data.changeId !== 'string') return
    // a solution this tab did not read yet is read as a whole, the others by the one record
    if (!loaded.has(data.solutionId)) await load(data.solutionId)
    else await readRecord(data.solutionId, data.changeId)
    emitChanged(data.solutionId)
  }

  /** The IDs of the changes that could not be written to the device (no key, quota): they live in this window only. */
  const inMemory = new Set<string>()

  function markMemory(changeId: string, only: boolean) {
    if (only) inMemory.add(changeId)
    else inMemory.delete(changeId)
    state.memoryOnly = inMemory.size > 0
  }

  /** Reads one record again: it replaces, adds or (when gone) removes the change in memory. */
  async function readRecord(solutionId: string, changeId: string): Promise<void> {
    // a change that could not be written to the device is newer here than anything the device holds
    if (inMemory.has(changeId)) return
    let record: SolutionRecord | undefined
    try {
      record = await store().get(personId, solutionId, changeId)
    } catch {
      return
    }
    const list = state.changes[solutionId] ?? []
    if (!record) {
      state.changes[solutionId] = list.filter((change) => change.id !== changeId)
      return
    }
    const change = await decrypt(record)
    if (!change) return
    state.changes[solutionId] = [...list.filter((entry) => entry.id !== changeId), change].sort((a, b) => a.createdAt - b.createdAt)
  }

  /** Decrypts a record; one that cannot be opened is deleted and counted. */
  async function decrypt(record: SolutionRecord, onUnavailable?: () => void): Promise<KeptChange | undefined> {
    const key = await holder.keyFor(record.keyId)
    if (key === 'unavailable') {
      onUnavailable?.()
      return undefined
    }
    const text = key === 'gone' ? undefined : await openWith(key, additionalData(record.personId, record.solutionId, record.changeId), record)
    let parsed: KeptChange | undefined
    try {
      parsed = text === undefined ? undefined : (JSON.parse(text) as KeptChange)
    } catch {
      parsed = undefined
    }
    if (!parsed || parsed.id !== record.changeId) {
      await store().remove(record.personId, record.solutionId, record.changeId).catch(() => undefined)
      state.unreadable++
      return undefined
    }
    return parsed
  }

  /** Reads the records of a solution once and keeps their content in memory; changes held in memory only stay. */
  function load(solutionId: string): Promise<void> {
    let running = loaded.get(solutionId)
    if (!running) {
      running = (async () => {
        await start()
        let records: SolutionRecord[] = []
        try {
          records = await store().recordsOf(personId, solutionId)
        } catch {
          // the store cannot be read (private mode): only memory is left
        }
        const opened: KeptChange[] = []
        let unavailable = false
        for (const record of records) {
          const change = await decrypt(record, () => (unavailable = true))
          if (change) opened.push(change)
        }
        // the key could not be asked for now: the next load reads the records again
        if (unavailable) loaded.delete(solutionId)
        const memory = (state.changes[solutionId] ?? []).filter((change) => !opened.some((entry) => entry.id === change.id))
        state.changes[solutionId] = [...opened, ...memory].sort((a, b) => a.createdAt - b.createdAt)
        emitChanged(solutionId)
      })()
      loaded.set(solutionId, running)
    }
    return running
  }

  /** The solutions the device holds records of for the person (no key needed), then those held in memory. */
  async function solutionIds(): Promise<string[]> {
    let ids: string[] = []
    try {
      ids = (await store().allOf(personId)).map((record) => record.solutionId)
    } catch {
      // nothing readable
    }
    return [...new Set([...ids, ...Object.keys(state.changes).filter((id) => (state.changes[id] ?? []).length > 0)])]
  }

  async function loadAll(): Promise<void> {
    for (const id of await solutionIds()) await load(id)
  }

  /** Writes the change, sealed; the caller holds the lock. */
  async function persist(solutionId: string, change: KeptChange): Promise<KeepOutcome> {
    const key = holder.current()
    if (!key) {
      markMemory(change.id, true)
      return 'memory'
    }
    try {
      const sealed = await sealWith(key, additionalData(personId, solutionId, change.id), JSON.stringify(change))
      await store().put({ personId, solutionId, changeId: change.id, keyId: key.keyId, count: 1, ...sealed, updatedAt: Date.now() })
      markMemory(change.id, false)
      return 'kept'
    } catch {
      markMemory(change.id, true)
      return 'failed'
    }
  }

  /** Writes the changes held in memory only to the device once a key is there, e.g. when the first request for it had failed. */
  async function storeMemory(): Promise<void> {
    if (inMemory.size === 0) return
    await start()
    if (!holder.current()) return
    for (const [solutionId, list] of Object.entries(state.changes)) {
      for (const { id } of list.filter((entry) => inMemory.has(entry.id))) {
        await exclusive(solutionId, async () => {
          const change = (state.changes[solutionId] ?? []).find((entry) => entry.id === id)
          if (change && (await persist(solutionId, change)) === 'kept') tell(solutionId, id)
        })
      }
    }
  }

  function dropFromMemory(solutionId: string, changeId: string) {
    state.changes[solutionId] = (state.changes[solutionId] ?? []).filter((change) => change.id !== changeId)
    markMemory(changeId, false)
  }

  function setInMemory(solutionId: string, change: KeptChange) {
    const list = state.changes[solutionId] ?? []
    state.changes[solutionId] = [...list.filter((entry) => entry.id !== change.id), change].sort((a, b) => a.createdAt - b.createdAt)
  }

  /**
   * Keeps a change. A second save of a target that is kept changes the same record: `own` holds the attributes that differ from what the
   * person read (with `changeId` the new save states them all, otherwise those saved before stay), an attribute kept before keeps its
   * first base, and the revision grows. An edit set back to its base is no change any more and its record goes. The 5,001st change of a
   * solution is refused, and so is one the device refuses to store: the caller keeps the input.
   */
  async function keep(solutionId: string, input: ChangeInput): Promise<KeepOutcome> {
    await load(solutionId)
    return exclusive(solutionId, async () => {
      const edit = input.action === 'modify' || input.action === 'edit-proposal'
      const target = targetOf({ ...input, id: '' })
      const find = () => {
        const list = state.changes[solutionId] ?? []
        return (
          (input.changeId ? list.find((change) => change.id === input.changeId) : undefined) ??
          (edit ? list.find((change) => change.state === 'kept' && change.action === input.action && (targetOf(change) === target || (input.entityId !== undefined && change.entityId === input.entityId))) : undefined)
        )
      }
      let existing = find()
      if (existing) {
        // another tab may have changed or transferred the record, and its message is still on the way
        await readRecord(solutionId, existing.id)
        existing = find()
      }
      if (!existing && (state.changes[solutionId] ?? []).length >= MAX_CHANGES) return 'limit'
      const { changeId, ...given } = input
      const fields = Object.fromEntries(Object.entries(given).filter(([, value]) => value !== undefined)) as typeof given
      const before = existing?.own ?? {}
      const own = edit ? Object.fromEntries(Object.entries(input.own).filter(([key, value]) => key in before || (input.base[key] ?? '') !== (value ?? ''))) : input.own
      let change: KeptChange
      if (existing) {
        const base = { ...existing.base, ...Object.fromEntries(Object.entries(input.base).filter(([key]) => !(key in before))) }
        const merged = changeId === existing.id ? own : { ...before, ...own }
        change = {
          ...existing,
          ...fields,
          id: existing.id,
          labels: { ...existing.labels, ...input.labels },
          base,
          baseVersion: existing.baseVersion ?? input.baseVersion,
          own: edit ? Object.fromEntries(Object.entries(merged).filter(([key, value]) => (base[key] ?? '') !== (value ?? ''))) : merged,
          revision: existing.revision + 1,
          createdAt: existing.createdAt,
          state: 'kept',
          reason: undefined,
          person: undefined,
          message: undefined,
          conflicts: undefined,
        }
        if (edit && Object.keys(change.own).length === 0) {
          dropFromMemory(solutionId, change.id)
          await store().remove(personId, solutionId, change.id).catch(() => undefined)
          tell(solutionId, change.id)
          emitChanged(solutionId)
          return 'kept'
        }
      } else {
        change = { labels: {}, ...fields, own, id: crypto.randomUUID(), createdAt: Date.now(), revision: 1, state: 'kept' }
      }
      const former = existing
      setInMemory(solutionId, change)
      const outcome = await persist(solutionId, change)
      if (outcome === 'failed') {
        // refused by the device (quota): nothing is kept, the state is as before the save
        dropFromMemory(solutionId, change.id)
        if (former) setInMemory(solutionId, former)
      } else if (outcome === 'kept') tell(solutionId, change.id)
      emitChanged(solutionId)
      return outcome
    })
  }

  /** Changes or deletes one change under the lock; `work` gets the change as it is now, and answers the new one or `null` to delete it. */
  async function update(solutionId: string, changeId: string, work: (change: KeptChange) => KeptChange | null, expectedRevision?: number): Promise<'updated' | 'removed' | 'missing' | 'newer'> {
    return exclusive(solutionId, async () => {
      await readRecord(solutionId, changeId).catch(() => undefined)
      const current = (state.changes[solutionId] ?? []).find((change) => change.id === changeId)
      if (!current) return 'missing'
      // the person saved the target again meanwhile: the caller handles it again
      if (expectedRevision !== undefined && current.revision !== expectedRevision) return 'newer'
      const next = work(current)
      if (next === null) {
        dropFromMemory(solutionId, changeId)
        await store().remove(personId, solutionId, changeId).catch(() => undefined)
        tell(solutionId, changeId)
        emitChanged(solutionId)
        return 'removed'
      }
      setInMemory(solutionId, next)
      const outcome = await persist(solutionId, next)
      if (outcome === 'kept') tell(solutionId, changeId)
      emitChanged(solutionId)
      return 'updated'
    })
  }

  /** Deletes a change: nothing is sent. */
  const discard = (solutionId: string, changeId: string) => update(solutionId, changeId, () => null)

  /** Deletes every change of a solution (it does not exist any more, or the person may not change it). Returns how many. */
  async function discardSolution(solutionId: string): Promise<number> {
    const count = (state.changes[solutionId] ?? []).length
    for (const change of state.changes[solutionId] ?? []) markMemory(change.id, false)
    state.changes[solutionId] = []
    await exclusive(solutionId, () => store().removeSolution(personId, solutionId)).catch(() => undefined)
    emitChanged(solutionId)
    return count
  }

  /** Deletes everything of the person, in memory and on the device (a lost permission). Returns how many changes. */
  async function discardAll(): Promise<number> {
    let count = 0
    for (const id of await solutionIds()) count += await discardSolution(id)
    return count
  }

  const changesOf = (solutionId: string): KeptChange[] => state.changes[solutionId] ?? []

  function close() {
    try {
      channel?.close()
    } catch {
      // nothing to close
    }
    channel = undefined
    listeners.clear()
  }

  return {
    personId,
    state,
    start,
    load,
    loadAll,
    solutionIds,
    keep,
    update,
    discard,
    discardSolution,
    discardAll,
    changesOf,
    storeMemory,
    /** the changes the device does not hold: the logout counts them too */
    memoryCount: () => inMemory.size,
    hasKey: () => holder.current() !== undefined,
    onChanged(listener: (solutionId: string) => void) {
      listeners.add(listener)
      return () => listeners.delete(listener)
    },
    close,
  }
}

export type SolutionOffline = ReturnType<typeof createSolutionOffline>
