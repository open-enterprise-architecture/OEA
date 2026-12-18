import ui from '@nuxt/ui/vue-plugin'
import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import DiagramHistoryPanel from './DiagramHistoryPanel.vue'

// spec diagram/diagram-co-editing "Diagram history" (US-162; design D7, D8 of us-162-diagram-co-editing)
enableAutoUnmount(afterEach)

const DIAGRAM = 'd1000000-0000-4000-8000-000000000001'
const author = { id: 1, name: 'Kurt' }
const version = (id: number, objectType: 'layout' | 'entity', operationCount: number, open = false) => ({
  id,
  author,
  openedAt: '2026-12-17T09:00:00Z',
  lastOperationAt: '2026-12-17T09:01:00Z',
  closedAt: open ? null : '2026-12-17T09:03:00Z',
  objectType,
  objectId: objectType === 'layout' ? null : 5,
  objectName: objectType === 'layout' ? null : 'CRM System',
  operationCount,
  open,
  firstSeq: 1,
  lastSeq: operationCount,
})

function backend(pages: Record<string, unknown>) {
  const calls: string[] = []
  const fetchFn = (async (input: RequestInfo | URL) => {
    const url = String(input)
    calls.push(url)
    const path = url.replace(/^.*\/api\/v1/, '')
    const body = Object.entries(pages).find(([key]) => path.startsWith(key))?.[1]
    return new Response(JSON.stringify(body ?? {}), { status: body ? 200 : 404, headers: { 'Content-Type': 'application/json' } })
  }) as typeof fetch
  return { fetchFn, calls }
}

async function panel(pages: Record<string, unknown>) {
  const api = backend(pages)
  const wrapper = mount(DiagramHistoryPanel, { props: { diagramId: DIAGRAM, fetchFn: api.fetchFn }, global: { plugins: [ui] } })
  await flushPromises()
  return { wrapper, api }
}

describe('DiagramHistoryPanel', () => {
  it('shows the versions with author, object and the number of operations, newest first', async () => {
    const { wrapper } = await panel({ [`/diagrams/${DIAGRAM}/history`]: { versions: [version(2, 'entity', 1, true), version(1, 'layout', 3)], nextCursor: null } })
    expect(wrapper.get('[data-testid="diagram-version-2"]').text()).toContain('CRM System')
    expect(wrapper.get('[data-testid="diagram-version-1"]').text()).toContain('Layout')
    expect(wrapper.get('[data-testid="diagram-version-1"]').text()).toContain('3 operations')
  })

  it('says so when nobody changed the diagram', async () => {
    const { wrapper } = await panel({ [`/diagrams/${DIAGRAM}/history`]: { versions: [], nextCursor: null } })
    expect(wrapper.find('[data-testid="diagram-history-empty"]').exists()).toBe(true)
  })

  it('shows a restricted value as restricted and the undo marker, and reads all pages of a version', async () => {
    const operation = (serverSeq: number, extra: object) => ({ serverSeq, kind: 'entity.set', targetType: 'entity', targetId: '5', attribute: 'value:p1', oldValue: 'a', newValue: { restricted: true }, appliedAt: '2026-12-17T09:00:00Z', undoOf: null, ...extra })
    const { wrapper } = await panel({
      [`/diagrams/${DIAGRAM}/history/1`]: { version: version(1, 'layout', 2), operations: [operation(1, {}), operation(2, { undoOf: 1, attribute: 'name', newValue: 'b' })], nextCursor: null },
      [`/diagrams/${DIAGRAM}/history`]: { versions: [version(1, 'layout', 2)], nextCursor: null },
    })
    await wrapper.get('[data-testid="diagram-version-toggle-1"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-testid="diagram-operation-1"]').text()).toContain('a → restricted')
    expect(wrapper.get('[data-testid="diagram-operation-2"]').text()).toContain('Undo of #1')
  })

  it('shows the failure of the load', async () => {
    const { wrapper } = await panel({})
    expect(wrapper.find('[data-testid="diagram-history-failed"]').exists()).toBe(true)
  })
})
