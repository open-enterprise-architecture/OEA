import { reactive, ref } from 'vue'
import { resolveEntityNames, type EntityNameList, type EntityNameQuery } from '../../../shared/api/entityDetails'
import type { Outcome } from '../../../shared/api/client'
import { collectMentionKeys, MENTION_RESOLVE_BATCH, type MentionResolution, type MentionResolver } from '../../../shared/state/entityMention'

// The names of the entity mentions of the shown texts (design D3 and D4 of us-073-entity-mentions; US-073 AC3 and AC6): the
// distinct IDs of the texts are resolved in one request per 200 IDs, in the state of a solution when the page shows its
// document. A key the answer leaves out is deleted or unknown; a key whose request failed stays pending, so that the mention
// shows its stored name without an action and the chapter stays readable.

/** What the page gives the resolution: the solution whose state is shown, if any. */
export interface MentionNameOptions {
  solutionId: () => string | undefined
  fetchFn?: typeof fetch
  /** the operation that answers the names; the work area's `resolveEntityNames` by default, in the portal `resolvePortalEntityNames` */
  resolver?: (query: EntityNameQuery, fetchFn?: typeof fetch) => Promise<Outcome<EntityNameList>>
}

/** The distinct keys of the mentions as request bodies of at most 200 IDs, entity IDs first. */
export function mentionBatches(keys: readonly string[], solutionId?: string): EntityNameQuery[] {
  const batches: EntityNameQuery[] = []
  for (let from = 0; from < keys.length; from += MENTION_RESOLVE_BATCH) {
    const slice = keys.slice(from, from + MENTION_RESOLVE_BATCH)
    const ids = slice.filter((key) => key.startsWith('entity:')).map((key) => Number(key.slice('entity:'.length)))
    const deltaIds = slice.filter((key) => key.startsWith('delta:')).map((key) => key.slice('delta:'.length))
    batches.push({ ids, deltaIds, ...(solutionId !== undefined ? { solutionId } : {}) })
  }
  return batches
}

/** The resolution of the mentions of the texts the page shows. */
export function useMentionNames(options: MentionNameOptions) {
  const known = reactive(new Map<string, MentionResolution>())
  const requested = new Set<string>()
  const failed = ref(false)
  /** grows with every change of the known names, for what is not rendered by Vue (the node views of the editor) */
  const revision = ref(0)
  let context = options.solutionId()
  let generation = 0

  /** Forgets the names when the state the page shows has changed. */
  function sync() {
    const current = options.solutionId()
    if (current !== context) {
      context = current
      generation++
      known.clear()
      requested.clear()
      failed.value = false
      revision.value++
    }
  }

  /** Resolves the mentions of the texts that are not resolved yet; resolves when all batches are answered. */
  async function request(texts: readonly string[]): Promise<void> {
    sync()
    const keys = collectMentionKeys(texts).filter((key) => !requested.has(key))
    if (keys.length === 0) return
    keys.forEach((key) => requested.add(key))
    const mine = generation
    for (const batch of mentionBatches(keys, context)) {
      // a network failure counts as a failed request: the mention keeps its stored name
      const outcome = await (options.resolver ?? resolveEntityNames)(batch, options.fetchFn).catch(() => undefined)
      if (mine !== generation) return
      const asked = [
        ...(batch.ids ?? []).map((id) => `entity:${id}`),
        ...(batch.deltaIds ?? []).map((id) => `delta:${id}`),
      ]
      if (!outcome?.ok) {
        failed.value = true
        asked.forEach((key) => requested.delete(key))
        continue
      }
      for (const entity of outcome.value.entities) {
        known.set(`entity:${entity.id}`, { status: 'resolved', name: entity.name, entityId: entity.id, deltaId: null })
      }
      for (const delta of outcome.value.deltas) {
        known.set(`delta:${delta.deltaId.toLowerCase()}`, {
          status: 'resolved',
          name: delta.name,
          entityId: delta.entityId,
          deltaId: delta.entityId === null ? delta.deltaId.toLowerCase() : null,
        })
      }
      asked.filter((key) => !known.has(key)).forEach((key) => known.set(key, { status: 'deleted' }))
      revision.value++
    }
  }

  const resolve: MentionResolver = (key) => known.get(key) ?? { status: 'pending' }

  return { resolve, request, failed, revision }
}
