import type { KeptChange } from '../features/solution/offline/changes'
import { currentOffline, knownSolutions, resetSolutionOffline } from '../features/solution/offline/host'
import { mergeStatus } from '../features/solution/offline/runner'
import { createSolutionStore, useSolutionStore } from '../features/solution/offline/solutionStore'

// The kept changes of a story (US-169): the person's state of this window is set directly, so that no key and no server are needed, and the
// device database has a name of its own per story, so that stories do not see each other's records.

let counter = 0

/** Starts a story with an empty device store of its own and the given kept changes in memory (call after `session.me` is set). */
export function presetKept(solutionId: string, solutionName: string, changes: Partial<KeptChange>[], options: { merged?: { saved: number } } = {}): void {
  resetSolutionOffline()
  useSolutionStore(createSolutionStore({ database: `oea-offline-solution-story-${++counter}-${Date.now()}` }))
  const offline = currentOffline()
  if (!offline) throw new Error('set session.me before presetting kept changes')
  knownSolutions[solutionId] = { name: solutionName, completed: false }
  offline.state.changes[solutionId] = changes.map((change, index) => ({
    id: `story-change-${index}`,
    action: 'modify',
    name: 'Entity',
    labels: {},
    createdAt: index + 1,
    revision: 1,
    base: {},
    own: {},
    state: 'kept',
    ...change,
  }))
  mergeStatus.saved = options.merged?.saved ?? 0
}
