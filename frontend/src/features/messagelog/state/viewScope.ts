// What "Only this view" of the log means for the active page of the work area (US-172, design D6 of us-172-message-log): a diagram, a
// solution, a catalog, or the history of an entity. A page without such an object has no scope, and the filter is disabled.
export type ViewScope =
  | { kind: 'diagram'; id: string }
  | { kind: 'solution'; id: string }
  | { kind: 'catalog'; id: string }
  | { kind: 'entity'; id: number }

const UUID = '([0-9a-fA-F-]{36})'
const RULES: Array<{ pattern: RegExp; make: (match: RegExpExecArray) => ViewScope }> = [
  { pattern: new RegExp(`^/diagrams/${UUID}$`), make: (m) => ({ kind: 'diagram', id: m[1]! }) },
  { pattern: new RegExp(`^/catalogs/${UUID}$`), make: (m) => ({ kind: 'catalog', id: m[1]! }) },
  { pattern: new RegExp(`^/solutions/${UUID}(/.*)?$`), make: (m) => ({ kind: 'solution', id: m[1]! }) },
  { pattern: /^\/entities\/(\d+)\/(history|documentation\/.+)$/, make: (m) => ({ kind: 'entity', id: Number(m[1]) }) },
]

/** The scope of the page at a path, or undefined for a page without one. */
export function scopeOf(path: string): ViewScope | undefined {
  const clean = path.length > 1 ? path.replace(/\/+$/, '') : path
  for (const rule of RULES) {
    const match = rule.pattern.exec(clean)
    if (match) return rule.make(match)
  }
  return undefined
}

/** The query parameter of a scope. */
export function scopeQuery(scope: ViewScope | undefined): { diagramId?: string; solutionId?: string; catalogId?: string; entityId?: number } {
  if (!scope) return {}
  switch (scope.kind) {
    case 'diagram':
      return { diagramId: scope.id }
    case 'solution':
      return { solutionId: scope.id }
    case 'catalog':
      return { catalogId: scope.id }
    default:
      return { entityId: scope.id }
  }
}
