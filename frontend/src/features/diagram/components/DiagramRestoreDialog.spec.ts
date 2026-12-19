import ui from '@nuxt/ui/vue-plugin'
import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import DiagramRestoreDialog from './DiagramRestoreDialog.vue'

// spec diagram/diagram-checkpoints "Restore preview" and "Apply a restore" (US-166; design D5, D6 of us-166-diagram-checkpoints)
enableAutoUnmount(afterEach)

const DIAGRAM = 'd1000000-0000-4000-8000-000000000001'
const CP = 'c0000000-0000-4000-8000-000000000001'

const preview = (over: object = {}) => ({
  diagramVersion: 7,
  previewDigest: 'abc123',
  operationCount: 5,
  layout: [{ kind: 'shape', added: 1, removed: 1, changed: 1 }],
  layoutElements: [],
  attributes: [{ entityId: 1, name: 'Billing', kind: 'entity', attribute: 'name', currentValue: 'Invoicing', restoredValue: 'Billing' }],
  deletions: [{ entityId: 2, name: 'Fresh', kind: 'entity' }],
  restorations: [{ entityId: 3, name: 'Ledger', kind: 'entity' }],
  otherDiagrams: [{ id: 'd2', name: 'Other view' }],
  otherDiagramCount: 1,
  skipped: [{ reason: 'changed-elsewhere', entityId: 4, name: 'CRM', attribute: 'name' }],
  ...over,
})

type Answer = { status: number; body: unknown }

function mountDialog(answers: { preview: Answer[]; restore?: Answer[] }) {
  const calls: { path: string; body: Record<string, unknown>; ifMatch: string | null }[] = []
  const previews = [...answers.preview]
  const restores = [...(answers.restore ?? [])]
  const fetchFn = (async (input: RequestInfo | URL, init?: RequestInit) => {
    const path = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost').pathname.replace('/api/v1', '')
    const headers = (init?.headers ?? {}) as Record<string, string>
    calls.push({ path, body: JSON.parse((init?.body as string) ?? '{}'), ifMatch: headers['If-Match'] ?? null })
    const answer = (path.endsWith('/preview') ? previews.shift() : restores.shift()) ?? { status: 404, body: {} }
    return new Response(JSON.stringify(answer.body), { status: answer.status, headers: { 'Content-Type': answer.status >= 400 ? 'application/problem+json' : 'application/json' } })
  }) as typeof fetch
  const wrapper = mount(DiagramRestoreDialog, { props: { open: true, diagramId: DIAGRAM, state: { checkpointId: CP }, name: 'Before the merge', fetchFn }, global: { plugins: [ui] }, attachTo: document.body })
  return { wrapper, calls }
}

const body = (testid: string) => document.body.querySelector<HTMLElement>(`[data-testid="${testid}"]`)
const problem = (status: number, type: string) => ({ status, body: { type: `urn:oea:problem:${type}`, title: type, status } })

describe('DiagramRestoreDialog', () => {
  it('renders the sections of the preview', async () => {
    mountDialog({ preview: [{ status: 200, body: preview() }] })
    await flushPromises()
    for (const section of ['layout', 'attributes', 'deletions', 'restorations', 'others', 'skipped']) {
      expect(body(`restore-section-${section}`), section).not.toBeNull()
    }
    expect(body('restore-count')!.textContent).toBe('5 changes')
    expect(body('restore-section-attributes')!.textContent).toContain('Invoicing → Billing')
    expect(body('restore-section-skipped')!.textContent).toContain('changed elsewhere since')
    expect(body('restore-section-others')!.textContent).toContain('Also shown in 1 other diagram')
  })

  it('leaves out empty sections and says so when nothing would change', async () => {
    mountDialog({ preview: [{ status: 200, body: preview({ operationCount: 0, layout: [], attributes: [], deletions: [], restorations: [], otherDiagrams: [], otherDiagramCount: 0, skipped: [] }) }] })
    await flushPromises()
    expect(body('restore-section-layout')).toBeNull()
    expect(body('restore-count')!.textContent).toContain('nothing would change')
    expect((body('restore-submit') as HTMLButtonElement).disabled).toBe(true)
  })

  it('restores with the version of the preview as If-Match and its digest, and reports the result', async () => {
    const { wrapper, calls } = mountDialog({ preview: [{ status: 200, body: preview() }], restore: [{ status: 200, body: { diagramVersion: 8, firstSeq: 10, lastSeq: 14, operationCount: 5, skipped: [] } }] })
    await flushPromises()
    body('restore-submit')!.click()
    await flushPromises()
    const restore = calls.find((call) => call.path.endsWith('/restore-state'))!
    expect(restore.ifMatch).toBe('"7"')
    expect(restore.body).toEqual({ checkpointId: CP, previewDigest: 'abc123' })
    expect(wrapper.emitted('restored')![0]![0]).toMatchObject({ lastSeq: 14 })
  })

  it.each([
    [412, 'stale-version'],
    [409, 'restore-preview-outdated'],
  ])('a %i refreshes the preview and shows the notice', async (status, type) => {
    const { wrapper, calls } = mountDialog({ preview: [{ status: 200, body: preview() }, { status: 200, body: preview({ diagramVersion: 9, previewDigest: 'def456', operationCount: 6 }) }], restore: [problem(status, type)] })
    await flushPromises()
    body('restore-submit')!.click()
    await flushPromises()
    expect(body('restore-notice')!.textContent).toBe('The diagram changed – check the preview again.')
    expect(body('restore-count')!.textContent).toBe('6 changes')
    expect(calls.filter((call) => call.path.endsWith('/preview'))).toHaveLength(2)
    expect(wrapper.emitted('restored')).toBeUndefined()
    // the next restore uses the new version and digest
  })

  it.each([
    ['restore-too-large', 'This state differs in more than 5,000 changes and cannot be restored at once. Restore in steps over intermediate states of the history.'],
    ['state-not-reconstructable', 'This state can no longer be read from the history.'],
  ])('a 422 %s of the preview is shown and nothing can be restored', async (type, text) => {
    mountDialog({ preview: [problem(422, type)] })
    await flushPromises()
    expect(body('restore-failure')!.textContent).toContain(text)
    expect(body('restore-submit') as HTMLButtonElement).toSatisfy((button: HTMLButtonElement) => button.disabled)
  })

  it('a refused restore (422 restore-failed) says that nothing was changed', async () => {
    const { wrapper } = mountDialog({ preview: [{ status: 200, body: preview() }], restore: [problem(422, 'restore-failed')] })
    await flushPromises()
    body('restore-submit')!.click()
    await flushPromises()
    expect(body('restore-failure')!.textContent).toContain('nothing was changed')
    expect(wrapper.emitted('restored')).toBeUndefined()
  })
})
