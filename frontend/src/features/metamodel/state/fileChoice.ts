import type { MetamodelFileEntry } from '../api/metamodel'

// The choice of the entries of a metamodel file on the tab "Import" (design D10 of us-033-metamodel-file-import): which entries can be
// chosen, what choosing one chooses with it and what removing one removes. The server checks the same closure and rejects a choice
// that misses a required entry (422), so the screen never sends one.

/** An entry can be chosen when the import would write it: it is new or changed. */
export function choosable(entry: MetamodelFileEntry): boolean {
  return entry.status === 'new' || entry.status === 'changed'
}

/** The entries of the preview by key. */
export function byKey(entries: readonly MetamodelFileEntry[]): Map<string, MetamodelFileEntry> {
  return new Map(entries.map((entry) => [entry.key, entry]))
}

/**
 * The keys an entry needs, transitively and without itself: only entries that the import writes. A required entry that is
 * unchanged is in the instance already; one that is not in the list is no business of the choice.
 */
export function required(entries: Map<string, MetamodelFileEntry>, key: string): string[] {
  const found = new Set<string>()
  const queue = [key]
  while (queue.length > 0) {
    const current = entries.get(queue.shift() as string)
    for (const next of current?.requires ?? []) {
      const target = entries.get(next)
      if (target && choosable(target) && next !== key && !found.has(next)) {
        found.add(next)
        queue.push(next)
      }
    }
  }
  return [...found]
}

/** The entry needs, transitively, an entry that cannot be imported: it cannot be chosen, and `blockedBy` names that entry. */
export function blockedBy(entries: Map<string, MetamodelFileEntry>, key: string): MetamodelFileEntry | undefined {
  const seen = new Set<string>([key])
  const queue = [key]
  while (queue.length > 0) {
    const current = entries.get(queue.shift() as string)
    for (const next of current?.requires ?? []) {
      const target = entries.get(next)
      if (!target || seen.has(next)) {
        continue
      }
      if (target.status === 'blocked') {
        return target
      }
      seen.add(next)
      queue.push(next)
    }
  }
  return undefined
}

/** The result of changing the choice: the new choice and the other entries that changed with it. */
export interface Change {
  chosen: Set<string>
  /** the entries chosen or removed besides the one the person pressed */
  also: string[]
}

/** Chooses the entry and what it requires. */
export function choose(entries: Map<string, MetamodelFileEntry>, chosen: ReadonlySet<string>, key: string): Change {
  const next = new Set(chosen)
  const also: string[] = []
  for (const needed of required(entries, key)) {
    if (!next.has(needed)) {
      next.add(needed)
      also.push(needed)
    }
  }
  next.add(key)
  return { chosen: next, also }
}

/** Removes the entry and every chosen entry that requires it, transitively. */
export function remove(entries: Map<string, MetamodelFileEntry>, chosen: ReadonlySet<string>, key: string): Change {
  const next = new Set(chosen)
  next.delete(key)
  const also: string[] = []
  let changed = true
  while (changed) {
    changed = false
    for (const candidate of [...next]) {
      const needs = required(entries, candidate)
      if (needs.some((need) => !next.has(need))) {
        next.delete(candidate)
        also.push(candidate)
        changed = true
      }
    }
  }
  return { chosen: next, also }
}

/** The choice after a new preview: the entries of the old choice that the new preview still lets the person choose, with their needs. */
export function keepChoice(entries: Map<string, MetamodelFileEntry>, before: ReadonlySet<string>): Set<string> {
  let next = new Set<string>()
  for (const key of before) {
    const entry = entries.get(key)
    if (entry && choosable(entry) && !blockedBy(entries, key)) {
      next = choose(entries, next, key).chosen
    }
  }
  return next
}

/** The entries the server marks as preselected, as far as they can be chosen. */
export function preselection(entries: readonly MetamodelFileEntry[]): Set<string> {
  const map = byKey(entries)
  let chosen = new Set<string>()
  for (const entry of entries) {
    if (entry.selected && choosable(entry) && !blockedBy(map, entry.key)) {
      chosen = choose(map, chosen, entry.key).chosen
    }
  }
  return chosen
}
