import { searchDiagramEntities, type DiagramEntity } from '../api/diagramView'
import type { Rejection } from '../../../shared/api/problem'

// The searches behind the pop-up of a stencil (US-171, design D4, D5 and D8 of us-171-stencil-list): the entities of one type that contain the
// typed text, and the check whether an entity of the type has the typed name. A request without an answer, and a 401 because the login session
// has ended, count as "without a connection"; every other refusal is shown as such.

/** The entities the pop-up lists at most. */
export const POPUP_MATCHES = 8
/** The pause after the last key before the search runs, in ms. */
export const POPUP_DEBOUNCE_MS = 200

export type SearchOutcome =
  | { kind: 'found'; items: DiagramEntity[]; total: number }
  | { kind: 'offline' }
  | { kind: 'refused'; rejection: Rejection }

function offlineOf(rejection: Rejection): boolean {
  return rejection.status === 401
}

async function run(diagramId: string, typeId: string, text: string, match: 'contains' | 'exact', fetchFn?: typeof fetch): Promise<SearchOutcome> {
  try {
    const outcome = await searchDiagramEntities(diagramId, { q: text, match, metatypeId: typeId, pageSize: POPUP_MATCHES }, fetchFn)
    if (outcome.ok) {
      return { kind: 'found', items: outcome.value.items, total: outcome.value.page.totalElements }
    }
    return offlineOf(outcome.rejection) ? { kind: 'offline' } : { kind: 'refused', rejection: outcome.rejection }
  } catch {
    return { kind: 'offline' }
  }
}

/** The entities of the type whose name contains the text (at most 8, with the total). */
export function searchOfType(diagramId: string, typeId: string, text: string, fetchFn?: typeof fetch): Promise<SearchOutcome> {
  return run(diagramId, typeId, text, 'contains', fetchFn)
}

/** The entities of the type with exactly this name, ignoring case and spaces around it. */
export function entitiesNamed(diagramId: string, typeId: string, name: string, fetchFn?: typeof fetch): Promise<SearchOutcome> {
  return run(diagramId, typeId, name, 'exact', fetchFn)
}

/** Whether two names are the same, ignoring case and spaces around them. */
export function sameName(a: string, b: string): boolean {
  return a.trim().toLocaleLowerCase() === b.trim().toLocaleLowerCase()
}

/** The entities the page knows of a type whose name contains the text (ignoring case), for the list without a connection. */
export function knownContaining(known: DiagramEntity[], typeId: string, text: string): DiagramEntity[] {
  const needle = text.trim().toLocaleLowerCase()
  return known.filter((entity) => entity.metatype.id === typeId && entity.name.toLocaleLowerCase().includes(needle))
}
