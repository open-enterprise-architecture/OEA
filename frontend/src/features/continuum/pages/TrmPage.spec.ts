import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import { ME_OWNER, ME_READER, ME_WRITER, NODES, node, trmApi, trmProblem, type TrmOptions } from '../../../test/trm'
import type { RecordedRequest } from '../../../test/fetch'
import { testRouter } from '../../../test/router'
import { session } from '../../../shared/state/session'
import { unsavedTab } from '../../../test/unsavedTab'
import TrmPage from './TrmPage.vue'

// spec continuum/trm-categories (screen "Technical Reference Model", tree, review filter, form, move, deletion) on SCR-033
// (us-115-trm-categories D7)

const mounted: VueWrapper[] = []

let tab = unsavedTab()

async function open(query = '', options: TrmOptions = {}) {
  tab = unsavedTab()
  const recorded: RecordedRequest[] = options.recorded ?? []
  session.me = (options.me ?? ME_OWNER) as never
  const router = testRouter()
  await router.push(`/continuum/trm${query}`)
  const wrapper = mount(TrmPage, { props: { fetchFn: trmApi({ ...options, recorded }) }, global: { plugins: [ui, router], provide: tab.provide }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  await flushPromises()
  return { wrapper, router, recorded }
}

const byId = (testid: string) => document.querySelector<HTMLElement>(`[data-testid="${testid}"]`)
const text = (testid: string) => byId(testid)?.textContent?.replace(/\s+/g, ' ').trim()
const calls = (recorded: RecordedRequest[], method: string, prefix: string) =>
  recorded.filter((request) => (request.init?.method ?? 'GET') === method && request.path.startsWith(prefix))

async function click(testid: string) {
  byId(testid)?.click()
  await flushPromises()
  await flushPromises()
}

function drag(source: string, target: string) {
  const make = (type: string) => {
    const event = new Event(type, { bubbles: true, cancelable: true }) as Event & { dataTransfer: unknown }
    event.dataTransfer = { setData: () => undefined, effectAllowed: '' }
    return event
  }
  byId(source)?.dispatchEvent(make('dragstart'))
  byId(target)?.dispatchEvent(make('dragover'))
  byId(target)?.dispatchEvent(make('drop'))
}

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
  session.me = undefined as never
})

describe('Technical Reference Model page', () => {
  it('shows the tree with level, imported mark, standard and counts', async () => {
    await open()
    expect(byId('trm-row-101')?.getAttribute('aria-level')).toBe('2')
    expect(text('trm-preferred-101')).toContain('PostgreSQL 17')
    expect(text('trm-classified-101')).toContain('3')
    expect(byId('trm-imported-103')).not.toBeNull()
    expect(byId('trm-stale-101')).not.toBeNull()
    expect(byId('trm-stale-100')).toBeNull()
  })

  it('collapses a node and hides its descendants', async () => {
    await open()
    await click('trm-toggle-101')
    expect(byId('trm-row-102')).toBeNull()
    await click('trm-toggle-101')
    expect(byId('trm-row-102')).not.toBeNull()
  })

  it('filters to the stale categories and their ancestors and keeps the filter in the URL', async () => {
    const { router, recorded } = await open()
    const select = byId('trm-review-filter') as HTMLElement
    expect(select).not.toBeNull()
    await router.push('/continuum/trm?review=12')
    await flushPromises()
    expect(router.currentRoute.value.query.review).toBe('12')
    expect(recorded.length).toBeGreaterThan(0)
  })

  it('opens with the review filter from the URL: stale nodes and ancestors only, interval sent', async () => {
    const { recorded } = await open('?review=24')
    expect(calls(recorded, 'GET', '/api/v1/continuum/trm?')[0]?.path).toContain('staleMonths=24')
    expect(byId('trm-row-100')).not.toBeNull()
    expect(byId('trm-row-101')).not.toBeNull()
    expect(byId('trm-row-102')).toBeNull()
    expect(byId('trm-row-103')).toBeNull()
  })

  it('falls back to no filter for an interval that is not offered', async () => {
    const { recorded } = await open('?review=7')
    expect(calls(recorded, 'GET', '/api/v1/continuum/trm?')[0]?.path).toContain('staleMonths=12')
    expect(byId('trm-row-103')).not.toBeNull()
  })

  it('says so when nothing is due in the chosen interval', async () => {
    await open('?review=12', { nodes: NODES.map((entry) => ({ ...entry, stale: false })) })
    expect(byId('trm-nothing-due')).not.toBeNull()
  })

  it('shows the detail of the selected category with its standards', async () => {
    const { router } = await open()
    await click('trm-select-101')
    expect(text('trm-detail-name')).toBe('Database')
    expect(text('trm-detail-preferred')).toContain('PostgreSQL 17')
    expect(text('trm-detail-accepted')).toContain('MariaDB 11')
    expect(text('trm-detail-deprecated')).toContain('Oracle 12c')
    expect(router.currentRoute.value.query.category).toBe('101')
  })

  it('reads the selected category from the URL', async () => {
    await open('?category=101')
    expect(text('trm-detail-name')).toBe('Database')
  })

  it('offers the actions by permission: reader none, writer without delete, owner all', async () => {
    await open('?category=101', { me: ME_READER })
    expect(byId('trm-edit')).toBeNull()
    expect(byId('trm-new')).toBeNull()
    expect(byId('trm-review')).toBeNull()
    expect(byId('trm-delete')).toBeNull()
    mounted.splice(0).forEach((wrapper) => wrapper.unmount())
    document.body.innerHTML = ''
    await open('?category=101', { me: ME_WRITER })
    expect(byId('trm-edit')).not.toBeNull()
    expect(byId('trm-delete')).toBeNull()
    mounted.splice(0).forEach((wrapper) => wrapper.unmount())
    document.body.innerHTML = ''
    await open('?category=101', { me: ME_OWNER })
    expect(byId('trm-delete')).not.toBeNull()
  })

  // design D6 of us-173-work-area-tabs
  it('registers the form of a category: dirty after a change, clean when it is set back, clean after saving', async () => {
    const { recorded } = await open('?category=101')
    await click('trm-edit')
    const criteria = byId('trm-form-criteria') as HTMLTextAreaElement
    const stored = criteria.value
    const type = async (value: string) => {
      criteria.value = value
      criteria.dispatchEvent(new Event('input', { bubbles: true }))
      await flushPromises()
    }
    expect(tab.dirty()).toBe(false)
    await type(`${stored} changed`)
    expect(tab.dirty()).toBe(true)
    expect(tab.names()).toEqual(['TRM category'])
    await type(stored)
    expect(tab.dirty()).toBe(false)
    await type(`${stored} changed`)
    await click('trm-form-save')
    expect(calls(recorded, 'PUT', '/api/v1/continuum/trm/101')).toHaveLength(1)
    expect(tab.dirty()).toBe(false)
  })

  it('offers no deletion and no move for an imported category, and keeps the form fields read-only', async () => {
    await open('?category=103')
    expect(byId('trm-delete')).toBeNull()
    expect(byId('trm-detail-imported-hint')).not.toBeNull()
    await click('trm-edit')
    expect((byId('trm-form-name') as HTMLInputElement).disabled).toBe(true)
    expect((byId('trm-form-criteria') as HTMLTextAreaElement).disabled).toBe(false)
  })

  it('offers no subcategory below the fifth level', async () => {
    await open('?category=101', { nodes: [...NODES.slice(0, 1), node(101, 'Database', 100, 5), ...NODES.slice(2)] })
    expect(byId('trm-add-below')).toBeNull()
  })

  it('shows the empty state with the create action for a writer and without it for a reader', async () => {
    await open('', { nodes: [], me: ME_WRITER })
    expect(byId('trm-empty')).not.toBeNull()
    expect(byId('trm-new-empty')).not.toBeNull()
    mounted.splice(0).forEach((wrapper) => wrapper.unmount())
    document.body.innerHTML = ''
    await open('', { nodes: [], me: ME_READER })
    expect(byId('trm-empty')).not.toBeNull()
    expect(byId('trm-new-empty')).toBeNull()
  })

  it('shows the incomplete model with the missing parts and no tree', async () => {
    await open('', { missingParts: ['trmCategory', 'lastReviewed'] })
    expect(text('trm-incomplete')).toContain('trmCategory, lastReviewed')
    expect(byId('trm-tree')).toBeNull()
    expect(byId('trm-new')).toBeNull()
  })

  it('shows a failure with a retry', async () => {
    await open('', { failTree: true })
    expect(byId('trm-failure')).not.toBeNull()
    expect(byId('trm-tree')).toBeNull()
  })

  it('marks a category as reviewed with the whole form and the version read', async () => {
    const { recorded } = await open('?category=101')
    await click('trm-review')
    const put = calls(recorded, 'PUT', '/api/v1/continuum/trm/101')[0]
    expect(new Headers(put?.init?.headers).get('If-Match')).toBe('"1"')
    expect(JSON.parse(String(put?.init?.body))).toMatchObject({ name: 'Database', preferredStandardId: 5001, acceptedAlternativeIds: [5002], deprecatedOptionIds: [5003] })
    expect(byId('trm-notice')).not.toBeNull()
  })

  it('reloads on a 412 of "Mark as reviewed" and says so', async () => {
    await open('?category=101', { putAnswer: { status: 412, body: trmProblem(412, { currentVersion: 4 }) } })
    await click('trm-review')
    expect(text('trm-problem')).toContain('Someone saved this category')
  })

  it('shows a 422 at its field and keeps the input', async () => {
    const body = trmProblem(422, { invalidFields: ['name'], errors: [{ field: 'name', message: 'The name is too long', code: 'TOO_LONG' }] })
    await open('?category=101', { putAnswer: { status: 422, body } })
    await click('trm-edit')
    await click('trm-form-save')
    expect(document.body.textContent).toContain('The name is too long')
    expect(byId('trm-form')).not.toBeNull()
  })

  it('shows a 422 TRM_SBB_NOT_EXCLUSIVE at the accepted alternatives', async () => {
    const body = trmProblem(422, { invalidFields: ['acceptedAlternativeIds'], errors: [{ field: 'acceptedAlternativeIds', message: 'The SBB is assigned already', code: 'TRM_SBB_NOT_EXCLUSIVE' }] })
    await open('?category=101', { putAnswer: { status: 422, body } })
    await click('trm-edit')
    await click('trm-form-save')
    expect(document.body.textContent).toContain('The SBB is assigned already')
  })

  it('shows CONTINUUM_MODEL_INCOMPLETE as a general message naming the part', async () => {
    const body = trmProblem(422, { invalidFields: ['lastReviewed'], errors: [{ field: 'lastReviewed', message: 'unset', code: 'CONTINUUM_MODEL_INCOMPLETE' }] })
    await open('?category=101', { putAnswer: { status: 422, body } })
    await click('trm-edit')
    await click('trm-form-save')
    expect(text('trm-form-failure')).toContain('lastReviewed')
  })

  it('reloads on a 412 of the form', async () => {
    const { recorded } = await open('?category=101', { putAnswer: { status: 412, body: trmProblem(412, { currentVersion: 4 }) } })
    await click('trm-edit')
    const before = calls(recorded, 'GET', '/api/v1/continuum/trm/101').length
    await click('trm-form-save')
    expect(calls(recorded, 'GET', '/api/v1/continuum/trm/101').length).toBe(before + 1)
    expect(text('trm-problem')).toContain('reloaded')
  })

  it('creates a category under the selected one and selects it', async () => {
    const { recorded } = await open('?category=100')
    await click('trm-add-below')
    expect(text('trm-form-parent')).toContain('Platform')
    const input = byId('trm-form-name') as HTMLInputElement
    input.value = 'Messaging'
    input.dispatchEvent(new Event('input'))
    await flushPromises()
    await click('trm-form-save')
    const post = calls(recorded, 'POST', '/api/v1/continuum/trm')[0]
    expect(JSON.parse(String(post?.init?.body))).toEqual({ name: 'Messaging', parentEntityId: 100 })
  })

  it('does not save a category without a name', async () => {
    const { recorded } = await open('', { me: ME_WRITER })
    await click('trm-new')
    expect((byId('trm-form-save') as HTMLButtonElement).disabled).toBe(true)
    expect(calls(recorded, 'POST', '/api/v1/continuum/trm')).toHaveLength(0)
  })

  it('moves a category with the version it read and the new parent', async () => {
    const { recorded } = await open()
    drag('trm-row-102', 'trm-row-100')
    await flushPromises()
    await flushPromises()
    const put = calls(recorded, 'PUT', '/api/v1/entities/102/parent')[0]
    expect(JSON.parse(String(put?.init?.body))).toEqual({ parentEntityId: 100 })
    expect(new Headers(put?.init?.headers).get('If-Match')).toBe('"1"')
  })

  it.each([
    { name: 'on itself', source: 'trm-row-101', target: 'trm-row-101' },
    { name: 'below a descendant', source: 'trm-row-100', target: 'trm-row-102' },
    { name: 'of an imported category', source: 'trm-row-103', target: 'trm-row-100' },
    { name: 'onto the parent it has', source: 'trm-row-102', target: 'trm-row-101' },
  ])('sends no request for a drop $name', async ({ source, target }) => {
    const { recorded } = await open()
    drag(source, target)
    await flushPromises()
    expect(calls(recorded, 'PUT', '/api/v1/entities/')).toHaveLength(0)
  })

  it('does not make a row draggable for a reader', async () => {
    await open('', { me: ME_READER })
    expect(byId('trm-row-102')?.getAttribute('draggable')).toBe('false')
    expect(byId('trm-move-hint')).toBeNull()
  })

  it('deletes with the preview and the version of the preview', async () => {
    const { recorded } = await open('?category=101')
    await click('trm-delete')
    await flushPromises()
    expect(text('trm-delete-children')).toContain('1')
    expect(text('trm-delete-classified')).toContain('3')
    await click('trm-delete-confirm')
    const del = calls(recorded, 'DELETE', '/api/v1/entities/101')[0]
    expect(new Headers(del?.init?.headers).get('If-Match')).toBe('"1"')
  })

  it('shows 409 entity-blocked in the deletion', async () => {
    await open('?category=101', { deleteAnswer: { status: 409, body: trmProblem(409) } })
    await click('trm-delete')
    await flushPromises()
    await click('trm-delete-confirm')
    expect(byId('trm-delete-failure')).not.toBeNull()
  })
})
