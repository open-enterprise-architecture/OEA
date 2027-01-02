import type { MetatypeDetail } from '../api/metamodel'
import { metatypeById } from './store'

/** Whether the connection type allows the type at the end: no list allows every type, an allowed type its subtypes (US-036). */
export function allowsAtEnd(connection: MetatypeDetail, end: 'source' | 'target', metatypeId: string): boolean {
  const allowed = (connection.connectionConstraints ?? [])
    .filter((constraint) => constraint.direction === end && constraint.allowedMetatype)
    .map((constraint) => constraint.allowedMetatype!.id)
  if (allowed.length === 0) return true
  const visited = new Set<string>()
  for (let id: string | null | undefined = metatypeId; id && !visited.has(id); id = metatypeById(id)?.baseMetatypeId) {
    if (allowed.includes(id)) return true
    visited.add(id)
  }
  return false
}
