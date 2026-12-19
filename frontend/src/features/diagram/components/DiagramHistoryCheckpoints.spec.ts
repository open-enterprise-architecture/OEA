import ui from '@nuxt/ui/vue-plugin'
import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import DiagramHistoryPanel from './DiagramHistoryPanel.vue'

// spec diagram/diagram-checkpoints "Name and rename checkpoints" and "Compare a state with the current state" (US-166; design D6 of
// us-166-diagram-checkpoints): the history panel with the checkpoints
enableAutoUnmount(afterEach)

const DIAGRAM = 'd1000000-0000-4000-8000-000000000001'
const author = { id: 1, name: 'Kurt' }
const version = (id: number, firstSeq: number, lastSeq: number, restore: unknown = null) => ({
  id, author, openedAt: '2026-12-17T09:00:00Z', lastOperationAt: '2026-12-17T09:01:00Z', closedAt: '2026-12-17T09:03:00Z',
  objectType: 'layout', objectId: null, objectName: null, operationCount: lastSeq - firstSeq + 1, open: false, firstSeq, lastSeq, restore,
})
const checkpoint = (id: string, name: string, operationSeq: number, v = 1) => ({
  id, name, operationSeq, version: v, createdBy: author, createdAt: '2026-12-17T09:02:00Z', renamedBy: null, renamedAt: null,
})
const CP1 = 'c0000000-0000-4000-8000-000000000001'
const CP2 = 'c0000000-0000-4000-8000-000000000002'

interface Backend {
  list: { items: ReturnType<typeof checkpoint>[]; reconstructableFromSeq: number }
  versions: ReturnType<typeof version>[]
  post?: (body: { name: string }) => { status: number; body: unknown }
  patch?: (body: { name: string }, ifMatch: string | null) => { status: number; body: unknown }
}

function mountPanel(backend: Backend, canWrite = true) {
  const calls: { method: string; path: string; body?: string; ifMatch: string | null }[] = []
  const fetchFn = (async (input: RequestInfo | URL, init?: RequestInit) => {
    const path = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost').pathname.replace('/api/v1', '')
    const method = init?.method ?? 'GET'
    const headers = (init?.headers ?? {}) as Record<string, string>
    calls.push({ method, path, body: init?.body as string | undefined, ifMatch: headers['If-Match'] ?? null })
    const json = (status: number, body: unknown) => new Response(JSON.stringify(body), { status, headers: { 'Content-Type': status >= 400 ? 'application/problem+json' : 'application/json' } })
    if (path === `/diagrams/${DIAGRAM}/history`) return json(200, { versions: backend.versions, nextCursor: null })
    if (path === `/diagrams/${DIAGRAM}/checkpoints` && method === 'GET') return json(200, backend.list)
    if (path === `/diagrams/${DIAGRAM}/checkpoints` && method === 'POST') {
      const answer = backend.post?.(JSON.parse(init!.body as string)) ?? { status: 201, body: checkpoint(CP2, 'x', 9) }
      return json(answer.status, answer.body)
    }
    if (path.startsWith(`/diagrams/${DIAGRAM}/checkpoints/`) && method === 'PATCH') {
      const answer = backend.patch?.(JSON.parse(init!.body as string), headers['If-Match'] ?? null) ?? { status: 200, body: checkpoint(CP1, 'renamed', 3, 2) }
      return json(answer.status, answer.body)
    }
    return json(404, {})
  }) as typeof fetch
  const wrapper = mount(DiagramHistoryPanel, { props: { diagramId: DIAGRAM, canWrite, fetchFn }, global: { plugins: [ui] }, attachTo: document.body })
  return { wrapper, calls }
}

const body = (testid: string) => document.body.querySelector<HTMLElement>(`[data-testid="${testid}"]`)

describe('DiagramHistoryPanel with checkpoints', () => {
  const base = (): Backend => ({
    list: { items: [checkpoint(CP1, 'Before the merge', 3), checkpoint(CP2, 'After the merge', 7)], reconstructableFromSeq: 0 },
    versions: [version(3, 8, 9), version(2, 4, 7), version(1, 1, 3)],
  })

  it('places the checkpoints between the versions by position, the state after a version above the version', async () => {
    const { wrapper } = mountPanel(base())
    await flushPromises()
    const order = wrapper.findAll('[data-testid="diagram-history-versions"] > li').map((li) => li.find('[data-testid]')!.attributes('data-testid'))
    expect(order).toEqual([`diagram-version-3`, `diagram-checkpoint-${CP2}`, 'diagram-version-2', `diagram-checkpoint-${CP1}`, 'diagram-version-1'])
    expect(wrapper.get(`[data-testid="diagram-checkpoint-${CP1}"]`).text()).toContain('Before the merge')
  })

  it('marks the versions of a restore with the state restored to', async () => {
    const backend = base()
    backend.versions = [version(3, 8, 9, { checkpointName: 'Before the merge', versionId: null }), version(2, 4, 7, { checkpointName: null, versionId: 1 }), version(1, 1, 3)]
    const { wrapper } = mountPanel(backend)
    await flushPromises()
    expect(wrapper.get('[data-testid="diagram-version-3"]').get('[data-testid="diagram-version-restore"]').text()).toContain('Restore to “Before the merge”')
    expect(wrapper.get('[data-testid="diagram-version-2"]').get('[data-testid="diagram-version-restore"]').text()).toContain('Restore to version 1')
    expect(wrapper.get('[data-testid="diagram-version-1"]').find('[data-testid="diagram-version-restore"]').exists()).toBe(false)
  })

  it('offers "Compare", "Restore…" and "Rename" to a writer and only "Compare" to a reader', async () => {
    const writer = mountPanel(base(), true)
    await flushPromises()
    for (const id of [`checkpoint-compare-${CP1}`, `checkpoint-restore-${CP1}`, `checkpoint-rename-${CP1}`, 'version-compare-2', 'version-restore-2', 'checkpoint-name-current']) {
      expect(writer.wrapper.find(`[data-testid="${id}"]`).exists(), id).toBe(true)
    }
    writer.wrapper.unmount()
    const reader = mountPanel(base(), false)
    await flushPromises()
    expect(reader.wrapper.find(`[data-testid="checkpoint-compare-${CP1}"]`).exists()).toBe(true)
    expect(reader.wrapper.find('[data-testid="version-compare-2"]').exists()).toBe(true)
    for (const id of [`checkpoint-restore-${CP1}`, `checkpoint-rename-${CP1}`, 'version-restore-2', 'checkpoint-name-current']) {
      expect(reader.wrapper.find(`[data-testid="${id}"]`).exists(), id).toBe(false)
    }
  })

  it.each([
    [3, true],
    [4, false],
  ])('with the log complete from %i the checkpoint at 3 offers compare and restore: %s', async (from, offered) => {
    const backend = base()
    backend.list.reconstructableFromSeq = from
    const { wrapper } = mountPanel(backend)
    await flushPromises()
    expect(wrapper.find(`[data-testid="checkpoint-compare-${CP1}"]`).exists()).toBe(offered)
    expect(wrapper.find(`[data-testid="checkpoint-restore-${CP1}"]`).exists()).toBe(offered)
    // the version ending at 3 is at the same position
    expect(wrapper.find('[data-testid="version-compare-1"]').exists()).toBe(offered)
    // the checkpoint below the position can still be renamed
    expect(wrapper.find(`[data-testid="checkpoint-rename-${CP1}"]`).exists()).toBe(true)
  })

  it('emits the state and its name for "Compare" and "Restore…"', async () => {
    const { wrapper } = mountPanel(base())
    await flushPromises()
    await wrapper.get(`[data-testid="checkpoint-compare-${CP1}"]`).trigger('click')
    await wrapper.get('[data-testid="version-restore-2"]').trigger('click')
    expect(wrapper.emitted('compare')).toEqual([[{ checkpointId: CP1 }, 'Before the merge']])
    expect(wrapper.emitted('restore')).toEqual([[{ versionId: 2 }, 'version 2']])
  })

  async function openNaming(wrapper: ReturnType<typeof mountPanel>['wrapper']) {
    await wrapper.get('[data-testid="checkpoint-name-current"]').trigger('click')
    await flushPromises()
  }

  it.each([
    [1, true],
    [200, true],
    [201, false],
    [0, false],
  ])('a name of %i characters: the counter shows it and "Create checkpoint" is enabled: %s', async (length, enabled) => {
    const { wrapper } = mountPanel(base())
    await flushPromises()
    await openNaming(wrapper)
    const input = body('checkpoint-name') as HTMLInputElement
    input.value = 'n'.repeat(length)
    input.dispatchEvent(new Event('input'))
    await flushPromises()
    expect(body('checkpoint-counter')!.textContent).toContain(`${length} / 200`)
    expect((body('checkpoint-submit') as HTMLButtonElement).disabled).toBe(!enabled)
    expect(body('checkpoint-counter')!.className.includes('text-error')).toBe(length > 200)
  })

  it('creates the checkpoint, reads the list again, and shows 409 at the name', async () => {
    const backend = base()
    backend.post = (request) => (request.name === 'Taken' ? { status: 409, body: { type: 'urn:oea:problem:name-taken', title: 'Name taken', status: 409 } } : { status: 201, body: checkpoint(CP2, request.name, 9) })
    const { wrapper, calls } = mountPanel(backend)
    await flushPromises()
    await openNaming(wrapper)
    const input = body('checkpoint-name') as HTMLInputElement
    input.value = 'Taken'
    input.dispatchEvent(new Event('input'))
    await flushPromises()
    body('checkpoint-submit')!.click()
    await flushPromises()
    expect(document.body.textContent).toContain('This name is already used in this diagram.')
    input.value = 'Fresh'
    input.dispatchEvent(new Event('input'))
    await flushPromises()
    const lists = () => calls.filter((call) => call.method === 'GET' && call.path.endsWith('/checkpoints')).length
    const before = lists()
    body('checkpoint-submit')!.click()
    await flushPromises()
    expect(calls.filter((call) => call.method === 'POST').map((call) => JSON.parse(call.body!).name)).toEqual(['Taken', 'Fresh'])
    expect(lists()).toBe(before + 1)
  })

  it('renames with the version of the checkpoint and reads the list again after a 412', async () => {
    const backend = base()
    backend.patch = () => ({ status: 412, body: { type: 'urn:oea:problem:stale-version', title: 'Stale', status: 412, currentVersion: 2 } })
    const { wrapper, calls } = mountPanel(backend)
    await flushPromises()
    await wrapper.get(`[data-testid="checkpoint-rename-${CP1}"]`).trigger('click')
    await flushPromises()
    const input = body('checkpoint-name') as HTMLInputElement
    expect(input.value).toBe('Before the merge')
    input.value = 'Renamed'
    input.dispatchEvent(new Event('input'))
    await flushPromises()
    const before = calls.filter((call) => call.method === 'GET' && call.path.endsWith('/checkpoints')).length
    body('checkpoint-submit')!.click()
    await flushPromises()
    expect(calls.find((call) => call.method === 'PATCH')!.ifMatch).toBe('"1"')
    expect(calls.filter((call) => call.method === 'GET' && call.path.endsWith('/checkpoints')).length).toBe(before + 1)
    expect(document.body.textContent).toContain('The checkpoint changed meanwhile.')
  })
})
