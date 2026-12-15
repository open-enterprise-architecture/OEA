import type { TrmCategoryNode } from '../api/trm'
import { TRM_LIMITS } from '../api/trm'

// The rules of the tree of SCR-033 that the page decides in the browser before it asks the server (design D7 of
// us-115-trm-categories): which node is visible under the review filter and which drops are allowed. The server decides again
// on every move; these functions only keep a person from sending a request that is certain to be rejected.

export interface TrmIndex {
  byId: Map<number, TrmCategoryNode>
  children: Map<number | null, number[]>
}

/** The nodes by ID and the IDs of the children of each node, in the order of the tree. */
export function indexOf(nodes: readonly TrmCategoryNode[]): TrmIndex {
  const byId = new Map<number, TrmCategoryNode>()
  const children = new Map<number | null, number[]>()
  for (const node of nodes) byId.set(node.entityId, node)
  for (const node of nodes) {
    // a node whose parent is not in the answer is shown at the top level
    const parent = node.parentEntityId != null && byId.has(node.parentEntityId) ? node.parentEntityId : null
    children.set(parent, [...(children.get(parent) ?? []), node.entityId])
  }
  return { byId, children }
}

/** The IDs of the nodes below `id` on all levels. */
export function descendantsOf(index: TrmIndex, id: number): Set<number> {
  const found = new Set<number>()
  const stack = [...(index.children.get(id) ?? [])]
  while (stack.length > 0) {
    const next = stack.pop()!
    found.add(next)
    stack.push(...(index.children.get(next) ?? []))
  }
  return found
}

/** The number of levels of the subtree: 1 for a node without children. */
export function heightOf(index: TrmIndex, id: number): number {
  const below = index.children.get(id) ?? []
  return 1 + below.reduce((deepest, child) => Math.max(deepest, heightOf(index, child)), 0)
}

/** The IDs of the stale nodes and of all their ancestors; the nodes the review filter keeps. */
export function reviewFilter(index: TrmIndex, nodes: readonly TrmCategoryNode[]): Set<number> {
  const kept = new Set<number>()
  for (const node of nodes) {
    if (!node.stale) continue
    let current: TrmCategoryNode | undefined = node
    while (current && !kept.has(current.entityId)) {
      kept.add(current.entityId)
      current = current.parentEntityId != null ? index.byId.get(current.parentEntityId) : undefined
    }
  }
  return kept
}

export type DropVerdict = { allowed: true } | { allowed: false; reason: 'self' | 'descendant' | 'depth' | 'imported' | 'unchanged' }

/**
 * Whether `dragged` may be dropped under `target` (`null`: the top level): not on itself, not below one of its own subcategories,
 * not so deep that its subtree passes the fifth level, never an imported category, and not under the parent it has.
 */
export function dropVerdict(index: TrmIndex, dragged: number, target: number | null): DropVerdict {
  const node = index.byId.get(dragged)
  if (!node) return { allowed: false, reason: 'unchanged' }
  if (node.sourcePackage) return { allowed: false, reason: 'imported' }
  if (target === dragged) return { allowed: false, reason: 'self' }
  if (target !== null && descendantsOf(index, dragged).has(target)) return { allowed: false, reason: 'descendant' }
  const current = node.parentEntityId ?? null
  if (current === target) return { allowed: false, reason: 'unchanged' }
  const targetLevel = target === null ? 0 : (index.byId.get(target)?.level ?? 0)
  if (targetLevel + heightOf(index, dragged) > TRM_LIMITS.maxLevel) return { allowed: false, reason: 'depth' }
  return { allowed: true }
}
