// A fake backend for the history, the checkpoints, the comparison and the restore of a diagram (US-166), in front of another fake
// (`diagramApi`); used by the stories of SCR-021 and SCR-072 and by specs.

export const CHECKPOINT_BEFORE = 'c0000000-0000-4000-8000-000000000001'
export const CHECKPOINT_AFTER = 'c0000000-0000-4000-8000-000000000002'
const KURT = { id: 1, name: 'Kurt' }

export const checkpoint = (id: string, name: string, operationSeq: number, version = 1) => ({
  id, name, operationSeq, version, createdBy: KURT, createdAt: '2026-12-17T10:00:00Z', renamedBy: null, renamedAt: null,
})

export const checkpointVersion = (id: number, firstSeq: number, lastSeq: number, restore: { checkpointName: string | null; versionId: number | null } | null = null) => ({
  id, author: KURT, openedAt: '2026-12-17T09:00:00Z', lastOperationAt: '2026-12-17T09:01:00Z', closedAt: '2026-12-17T09:03:00Z',
  objectType: 'layout' as const, objectId: null, objectName: null, operationCount: lastSeq - firstSeq + 1, open: false, firstSeq, lastSeq, restore,
})

export const COMPARISON = {
  operationSeq: 3,
  differenceCount: 3,
  shapes: [
    { id: 'd1000000-0000-4000-8000-000000000001', kind: 'shape', change: 'moved', label: 'SAP ERP', entityId: 12, throughDiagram: true, old: { x: 60, y: 60, width: 120, height: 60 }, current: { x: 120, y: 60, width: 120, height: 60 }, attributes: [{ attribute: 'x', oldValue: 60, newValue: 120, throughDiagram: true }] },
    { id: 'd1000000-0000-4000-8000-000000000009', kind: 'shape', change: 'removed', label: 'Ledger', entityId: 20, throughDiagram: true, old: { x: 300, y: 200, width: 120, height: 60 }, current: null, attributes: [] },
  ],
  edges: [],
  hierarchyLines: [],
  notes: [],
  entities: [{ id: 13, kind: 'entity', change: 'changed', name: 'Salesforce CRM', throughDiagram: false, attributes: [{ attribute: 'name', oldValue: 'Salesforce', newValue: 'Salesforce CRM', throughDiagram: false }] }],
}

export const PREVIEW = {
  diagramVersion: 4,
  previewDigest: 'f3a1c0',
  operationCount: 4,
  layout: [{ kind: 'shape', added: 1, removed: 0, changed: 1 }],
  layoutElements: [],
  attributes: [{ entityId: 12, name: 'SAP ERP', kind: 'entity', attribute: 'description', currentValue: 'Invoicing', restoredValue: 'Billing' }],
  deletions: [{ entityId: 21, name: 'Archive', kind: 'entity' }],
  restorations: [{ entityId: 20, name: 'Ledger', kind: 'entity' }],
  otherDiagrams: [{ id: 'd2000000-0000-4000-8000-000000000001', name: 'Landscape' }],
  otherDiagramCount: 1,
  skipped: [{ reason: 'changed-elsewhere', entityId: 13, name: 'Salesforce', attribute: 'name' }],
}

/** The history, the checkpoints, the comparison and the restore of one diagram; every other call goes to `base`. */
export function withCheckpoints(base: typeof fetch, diagramId: string, options: { reconstructableFromSeq?: number } = {}): typeof fetch {
  const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status, headers: { 'Content-Type': status >= 400 ? 'application/problem+json' : 'application/json' } })
  const items = [checkpoint(CHECKPOINT_AFTER, 'After the merge', 7), checkpoint(CHECKPOINT_BEFORE, 'Before the merge', 3)]
  return (async (input: RequestInfo | URL, init?: RequestInit) => {
    const path = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost').pathname.replace('/api/v1', '')
    const method = init?.method ?? 'GET'
    if (path === `/diagrams/${diagramId}/history`) return json({ versions: [checkpointVersion(3, 8, 9, { checkpointName: 'Before the merge', versionId: null }), checkpointVersion(2, 4, 7), checkpointVersion(1, 1, 3)], nextCursor: null })
    if (path === `/diagrams/${diagramId}/checkpoints` && method === 'GET') return json({ items, reconstructableFromSeq: options.reconstructableFromSeq ?? 0 })
    if (path === `/diagrams/${diagramId}/checkpoints` && method === 'POST') {
      const name = (JSON.parse(init!.body as string) as { name: string }).name
      return items.some((item) => item.name.toLowerCase() === name.toLowerCase()) ? json({ type: 'urn:oea:problem:name-taken', title: 'Name taken', status: 409 }, 409) : json(checkpoint('c0000000-0000-4000-8000-000000000003', name, 9), 201)
    }
    if (path === `/diagrams/${diagramId}/comparison`) return json(COMPARISON)
    if (path === `/diagrams/${diagramId}/restore-state/preview`) return json(PREVIEW)
    if (path === `/diagrams/${diagramId}/restore-state`) return json({ diagramVersion: 5, firstSeq: 10, lastSeq: 13, operationCount: 4, skipped: PREVIEW.skipped })
    if (path.includes('/threads')) return json({ items: [], nextCursor: null })
    return base(input, init)
  }) as typeof fetch
}
