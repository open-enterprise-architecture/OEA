import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import type { DocumentationConflict } from '../api/solutionDocumentation'
import { session } from '../../../shared/state/session'
import { ME_DOC_WRITER } from '../../../test/documentation'
import { testRouter } from '../../../test/router'
import { mergeConflict, plateauConflict, SOLUTION_DOCUMENT, SOLUTION_ID } from '../../../test/solutionDocumentation'
import DocumentationConflictsPage from './DocumentationConflictsPage.vue'

// spec solution/solution-go-live "Merge window for documentation conflicts" and "Resolution of documentation conflicts"
// (design D6 of us-071-solution-documentation; US-158; SCR-070)
interface Sent {
  path: string
  method: string
  body: Record<string, unknown> | undefined
  ifMatch: string | undefined
}

/** A fake backend of the conflicts: they leave the list when resolved; `rejectWith` answers the next resolution with a status. */
function conflictsApi(conflicts: DocumentationConflict[], options: { me?: unknown; rejectWith?: { status: number; fields?: string[]; refresh?: DocumentationConflict } } = {}) {
  const sent: Sent[] = []
  const list = [...conflicts]
  const respond = (status: number, body: unknown) =>
    new Response(status === 204 ? null : JSON.stringify(body), { status, headers: { 'Content-Type': status >= 400 ? 'application/problem+json' : 'application/json' } })
  const fetchFn = (async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
    const method = (init?.method ?? 'GET').toUpperCase()
    const headers = (init?.headers ?? {}) as Record<string, string>
    if (url.pathname === '/api/v1/me') return respond(200, options.me ?? { ...ME_DOC_WRITER, permissions: [{ permission: 'solution:write', grantedBy: [] }] })
    if (url.pathname === `/api/v1/solutions/${SOLUTION_ID}`) {
      return respond(200, { id: SOLUTION_ID, name: 'CRM Renewal', status: 'draft', ownerId: 12, ownerName: 'Michael', createdAt: '2026-11-10T09:30:00Z', description: null, fromPlateauId: null, toPlateauId: null, createdBy: { principalType: 'person', id: 12, displayName: 'Michael' }, openIssueCount: 0 })
    }
    if (url.pathname === `/api/v1/solutions/${SOLUTION_ID}/documentation-conflicts`) return respond(200, list)
    if (url.pathname === `/api/v1/solutions/${SOLUTION_ID}/documents/${SOLUTION_DOCUMENT}` && method === 'GET') return respond(200, { id: SOLUTION_DOCUMENT, version: 7 })
    if (method !== 'GET') {
      const body = init?.body ? (JSON.parse(String(init.body)) as Record<string, unknown>) : undefined
      sent.push({ path: url.pathname, method, body, ifMatch: headers['If-Match'] })
      if (options.rejectWith) {
        const { status, fields = [], refresh } = options.rejectWith
        options.rejectWith = undefined
        if (refresh) list.splice(0, list.length, refresh)
        return respond(status, { type: `urn:oea:problem:${status === 412 ? 'stale-version' : 'conflict'}`, title: 'x', status, invalidFields: fields })
      }
      const resolved = /\/conflicts\/([^/]+)$/.exec(url.pathname)?.[1] ?? /chapters\/([^/]+)$/.exec(url.pathname)?.[1]
      const index = list.findIndex((candidate) => candidate.chapterId === resolved)
      if (index >= 0) list.splice(index, 1)
      return respond(200, { id: SOLUTION_DOCUMENT, version: 8, content: '' })
    }
    return respond(404, { type: 'urn:oea:problem:not-found', title: 'x', status: 404 })
  }) as typeof fetch
  return { fetch: fetchFn, sent, list }
}

const mounted: VueWrapper[] = []

async function mountPage(api: ReturnType<typeof conflictsApi>) {
  const router = testRouter()
  await router.push(`/solutions/${SOLUTION_ID}/documentation-conflicts`)
  const wrapper = mount(DocumentationConflictsPage, { props: { id: SOLUTION_ID, fetchFn: api.fetch }, global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  return wrapper
}

const testId = (id: string) => document.querySelector<HTMLElement>(`[data-testid="${id}"]`)
const area = () => testId('conflict-content') as HTMLTextAreaElement
const click = async (id: string) => {
  testId(id)!.click()
  await flushPromises()
}
async function typeInto(element: HTMLInputElement | HTMLTextAreaElement, value: string) {
  element.value = value
  element.dispatchEvent(new Event('input', { bubbles: true }))
  await flushPromises()
}

const OVERLAP = mergeConflict({
  chapterId: 'c1000000-0000-4000-8000-000000000002',
  chapterTitle: 'Risks',
  base: { version: 1, title: 'Risks', alias: null, content: 'One.\n\nTwo.' },
  repository: { version: 3, title: 'Risks', alias: null, content: 'One.\n\nTwo from the repository.' },
  solution: { version: 2, title: 'Risks', alias: null, content: 'One.\n\nTwo from the solution.' },
})

beforeEach(() => {
  session.me = undefined
  session.loaded = false
})

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
})

describe('DocumentationConflictsPage', () => {
  it('merges separate changes without a marker and enables "Mark as resolved"', async () => {
    await mountPage(conflictsApi([mergeConflict()]))
    expect(area().value).toBe('First paragraph, extended in the solution.\n\nSecond paragraph, changed in the solution.\n\nThird paragraph, extended in the repository.')
    expect(document.querySelectorAll('[data-testid^="conflict-block-"]')).toHaveLength(0)
    expect(testId('conflict-resolve')!.hasAttribute('disabled')).toBe(false)
  })

  it('gives an overlapping change as one block and keeps "Mark as resolved" disabled while a marker is left', async () => {
    await mountPage(conflictsApi([OVERLAP]))
    expect(area().value).toContain('<<<<<<< Solution')
    expect(area().value).toContain('>>>>>>> Repository')
    expect(document.querySelectorAll('[data-testid^="conflict-block-"]')).toHaveLength(1)
    expect(testId('conflict-resolve')!.hasAttribute('disabled')).toBe(true)
    expect(testId('conflict-markers-left')).not.toBeNull()
    await typeInto(area(), 'One.\n\nTwo, edited by hand.')
    expect(testId('conflict-resolve')!.hasAttribute('disabled')).toBe(false)
  })

  it.each([
    ['accept-solution', 'One.\n\nTwo from the solution.'],
    ['accept-repository', 'One.\n\nTwo from the repository.'],
    ['accept-both', 'One.\n\nTwo from the solution.\nTwo from the repository.'],
  ])('%s gives the expected text and enables "Mark as resolved"', async (button, expected) => {
    await mountPage(conflictsApi([OVERLAP]))
    await click(button)
    expect(area().value).toBe(expected)
    expect(testId('conflict-resolve')!.hasAttribute('disabled')).toBe(false)
    expect(document.querySelectorAll('[data-testid^="conflict-block-"]')).toHaveLength(0)
  })

  it('resolves with the merged text against the repository version shown and the solution chapter version', async () => {
    const api = conflictsApi([OVERLAP])
    await mountPage(api)
    await click('accept-both')
    await click('conflict-resolve')
    expect(api.sent).toEqual([
      {
        path: `/api/v1/solutions/${SOLUTION_ID}/documents/${SOLUTION_DOCUMENT}/conflicts/${OVERLAP.chapterId}`,
        method: 'POST',
        body: { resolution: 'merged', repositoryVersion: 3, title: 'Risks', alias: null, content: 'One.\n\nTwo from the solution.\nTwo from the repository.' },
        ifMatch: '"2"',
      },
    ])
    expect(testId('conflicts-none')).not.toBeNull()
  })

  it('reloads on a 409 naming the repository version and keeps the previous merge in a panel', async () => {
    const refreshed = { ...OVERLAP, repository: { ...OVERLAP.repository!, version: 4, content: 'One.\n\nTwo, changed again.' } }
    const api = conflictsApi([OVERLAP], { rejectWith: { status: 409, fields: ['repositoryVersion'], refresh: refreshed } })
    await mountPage(api)
    await click('accept-solution')
    await click('conflict-resolve')
    expect(testId('conflict-message')!.textContent).toContain('changed again meanwhile')
    expect(testId('conflict-previous')!.textContent).toContain('One.\n\nTwo from the solution.')
    expect(area().value).toContain('Two, changed again.')
    expect(document.body.textContent).toContain('Repository version 4')
    expect(api.list).toHaveLength(1)
  })

  it.each([
    [100_000, false],
    [100_001, true],
  ])('shows the limit message for a merged content of %i characters: %s', async (length, tooLong) => {
    await mountPage(conflictsApi([OVERLAP]))
    await click('accept-solution')
    await typeInto(area(), 'x'.repeat(length))
    expect(testId('conflict-too-long') !== null).toBe(tooLong)
    expect(testId('conflict-resolve')!.hasAttribute('disabled')).toBe(tooLong)
  })

  it.each([
    ['', true],
    ['t'.repeat(200), false],
  ])('checks the title (%j characters): disabled=%s', async (title, disabled) => {
    await mountPage(conflictsApi([mergeConflict()]))
    await typeInto(testId('conflict-title') as HTMLInputElement, title)
    expect(testId('conflict-resolve')!.hasAttribute('disabled')).toBe(disabled)
  })

  it('offers "Keep" and "Drop" for a chapter deleted in the repository', async () => {
    const deleted = mergeConflict({ kind: 'deleted-in-repository', repository: null })
    const api = conflictsApi([deleted])
    await mountPage(api)
    expect(testId('conflict-keep')).not.toBeNull()
    expect(testId('conflict-drop')).not.toBeNull()
    expect(testId('conflict-resolve')).toBeNull()
    await click('conflict-keep')
    expect(api.sent[0]).toMatchObject({ body: { resolution: 'keep' }, ifMatch: '"3"' })
  })

  it.each([
    ['conflict-keep-deletion', 'keep-deletion'],
    ['conflict-withdraw-deletion', 'withdraw-deletion'],
  ])('resolves a chapter deleted in the solution with %s against the document version and the repository version', async (button, resolution) => {
    const deleted = mergeConflict({ kind: 'deleted-in-solution', solution: null, base: null })
    const api = conflictsApi([deleted])
    await mountPage(api)
    expect(testId('conflict-keep')).toBeNull()
    await click(button)
    expect(api.sent[0]).toMatchObject({ body: { resolution, repositoryVersion: 4 }, ifMatch: '"7"' })
  })

  it('saves the alias for an alias taken', async () => {
    const taken = mergeConflict({ kind: 'alias-taken', repository: null, solution: { version: 3, title: 'Quality Goals', alias: 'goals', content: 'Text' } })
    const api = conflictsApi([taken])
    await mountPage(api)
    expect(testId('conflict-resolve')).toBeNull()
    await typeInto(testId('conflict-alias') as HTMLInputElement, 'quality-goals')
    await click('conflict-save-alias')
    expect(api.sent[0]).toMatchObject({
      method: 'PUT',
      body: { title: 'Quality Goals', alias: 'quality-goals', content: 'Text' },
      ifMatch: '"3"',
    })
    expect(testId('conflicts-none')).not.toBeNull()
  })

  it('lists several conflicts and shows the one clicked', async () => {
    await mountPage(conflictsApi([mergeConflict(), OVERLAP]))
    expect(document.querySelectorAll('[data-testid^="conflict-c1"]')).toHaveLength(2)
    await click(`conflict-${OVERLAP.chapterId}`)
    expect(area().value).toContain('Two from the solution.')
  })

  it('says so when there is no conflict, and without solution:write', async () => {
    await mountPage(conflictsApi([]))
    expect(testId('conflicts-none')).not.toBeNull()
  })
})

// spec solution/plateau-go-live "Resolution of plateau documentation conflicts" (design D5 and D7 of
// us-071-plateau-documentation; US-159; SCR-070 against an earlier solution of the plateau)
describe('DocumentationConflictsPage against an earlier solution of a plateau', () => {
  const OVERLAPPING = plateauConflict({
    base: { version: null, title: 'Risks', alias: null, content: 'One.\n\nTwo.' },
    repository: { version: null, title: 'Risks', alias: null, content: 'One.\n\nTwo from CRM Replacement.' },
    solution: { version: 2, title: 'Risks', alias: null, content: 'One.\n\nTwo from ERP Extension.' },
  })

  it('names the earlier solution in the marker, the header and the accept button instead of the repository', async () => {
    await mountPage(conflictsApi([OVERLAPPING]))
    expect(area().value).toContain('>>>>>>> CRM Replacement')
    expect(area().value).not.toContain('>>>>>>> Repository')
    expect(testId('conflict-sides')!.textContent).toContain('CRM Renewal against CRM Replacement')
    expect(testId('accept-repository')!.textContent).toContain('Accept CRM Replacement')
    expect(testId('conflict-origin')!.textContent).toContain('CRM Replacement')
    expect(document.querySelector('[data-testid="conflict-detail"]')!.textContent).not.toContain('version')
  })

  it('accepts the other side by its name and sends the state token without a repository version', async () => {
    const api = conflictsApi([OVERLAPPING])
    await mountPage(api)
    await click('accept-repository')
    expect(area().value).toBe('One.\n\nTwo from CRM Replacement.')
    await click('conflict-resolve')
    expect(api.sent).toHaveLength(1)
    expect(api.sent[0]!.body).toEqual({ resolution: 'merged', stateToken: 'a'.repeat(64), title: 'Risks', alias: null, content: 'One.\n\nTwo from CRM Replacement.' })
    expect(api.sent[0]!.ifMatch).toBe('"2"')
  })

  it('reloads on a 409 naming the state token and keeps the previous merge', async () => {
    const refreshed = plateauConflict({ ...OVERLAPPING, stateToken: 'b'.repeat(64), repository: { ...OVERLAPPING.repository!, content: 'One.\n\nTwo, saved again.' } })
    const api = conflictsApi([OVERLAPPING], { rejectWith: { status: 409, fields: ['stateToken'], refresh: refreshed } })
    await mountPage(api)
    await click('accept-solution')
    await click('conflict-resolve')
    expect(testId('conflict-message')!.textContent).toContain('changed meanwhile')
    expect(testId('conflict-previous')!.textContent).toContain('Two from ERP Extension.')
    expect(area().value).toContain('Two, saved again.')
    await click('accept-solution')
    await click('conflict-resolve')
    expect(api.sent[1]!.body).toMatchObject({ stateToken: 'b'.repeat(64) })
  })

  it.each(['keep-deletion', 'withdraw-deletion'] as const)('resolves a deletion %s against the state token', async (resolution) => {
    const deleted = plateauConflict({ kind: 'deleted-in-solution', solution: null, base: null })
    const api = conflictsApi([deleted])
    await mountPage(api)
    expect(testId('conflict-repository-text')).not.toBeNull()
    await click(`conflict-${resolution}`)
    expect(api.sent[0]!.body).toEqual({ resolution, stateToken: 'a'.repeat(64) })
    expect(api.sent[0]!.ifMatch).toBe('"7"')
  })

  it('still sends the repository version in a project solution', async () => {
    const api = conflictsApi([mergeConflict()])
    await mountPage(api)
    await click('conflict-resolve')
    expect(api.sent[0]!.body).toMatchObject({ resolution: 'merged', repositoryVersion: 4 })
    expect(api.sent[0]!.body).not.toHaveProperty('stateToken')
    expect(testId('conflict-origin')).toBeNull()
  })
})
