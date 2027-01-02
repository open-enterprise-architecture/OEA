import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { createMemoryHistory, createRouter, RouterView, type Router } from 'vue-router'
import { defineComponent, h, provide } from 'vue'
import { setLanguage } from '../../../i18n'
import { clearSelection, panelQuestion, select, selectionState } from '../../../shared/state/selection'
import { TAB_CONTEXT, type UnsavedHandle } from '../../../shared/workspace/tabContext'
import { registerPanelInputs } from '../../../shared/workspace/unsaved'
import {
  APPLICATIONS,
  CATALOG,
  catalogApi,
  INTERFACES_JOIN,
  LEGACY_CRM,
  ME_RESTORER,
  ME_VIEWER,
  STATUS_DEFINITION,
  VENDOR_DEFINITION,
  type Application,
  type CatalogRequest,
} from '../../../test/catalogs'
import CatalogPage from './CatalogPage.vue'

// spec catalog/catalog-cell-editing (US-190, design D1 to D6 of us-190-edit-rows-in-catalog)
const WIDE = { ...CATALOG, columns: [{ field: 'name' }, { field: 'externalId' }, { propertyDefId: STATUS_DEFINITION.id }, { propertyDefId: VENDOR_DEFINITION.id }, { field: 'description' }] }
let wrapper: VueWrapper | undefined
let unsaved: UnsavedHandle[] = []
let router: Router
let offPanel: (() => void) | undefined

async function open(options: NonNullable<Parameters<typeof catalogApi>[1]> = {}, rows: Application[] = APPLICATIONS, query = '') {
  const recorded: CatalogRequest[] = []
  const fetchFn = catalogApi(rows, { catalog: WIDE, recorded, ...options })
  router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/catalogs/:id', component: CatalogPage, props: (route) => ({ id: route.params.id, fetchFn }) },
      { path: '/:rest(.*)', component: { render: () => h('div') } },
    ],
  })
  await router.push(`/catalogs/${CATALOG.id}${query}`)
  unsaved = []
  wrapper = mount(
    defineComponent({
      setup() {
        provide(TAB_CONTEXT, { register: (handle) => (unsaved.push(handle), () => undefined), setTitle: () => undefined })
        return () => h(RouterView)
      },
    }),
    { attachTo: document.body, global: { plugins: [ui, router] } },
  )
  await flushPromises()
  const patches = () => recorded.filter((request) => request.method === 'PATCH')
  const queries = () => recorded.filter((request) => request.path.endsWith('/query'))
  return { patches, queries, recorded }
}

const at = (testId: string) => document.body.querySelector<HTMLElement>(`[data-testid="${testId}"]`)
const cell = (row: number, key: string) => document.body.querySelector<HTMLElement>(`[data-row="${row}"][data-cell="${key}"]`)!
const control = (row: number, key: string) => cell(row, key).querySelector<HTMLElement>('[data-testid="entity-name"]') ?? cell(row, key)
const input = () => at('cell-editor')!.querySelector<HTMLInputElement>('input, textarea')!
const hint = () => at('cell-hint')?.textContent
const focused = () => (document.activeElement as HTMLElement).closest<HTMLElement>('[data-cell]')
const dirty = () => unsaved.some((handle) => handle.dirty())
async function key(element: HTMLElement, name: string, more: KeyboardEventInit = {}) {
  const event = new KeyboardEvent('keydown', { key: name, bubbles: true, cancelable: true, ...more })
  element.dispatchEvent(event)
  await flushPromises()
  return event
}
async function edit(row: number, column: string, name = 'F2') {
  control(row, column).focus()
  await key(control(row, column), name)
}
async function type(value: string) {
  input().value = value
  input().dispatchEvent(new Event('input', { bubbles: true }))
  await flushPromises()
}
async function clickElsewhere() {
  document.body.dispatchEvent(new Event('pointerdown', { bubbles: true }))
  await flushPromises()
}

beforeEach(() => setLanguage('en'))
afterEach(() => {
  offPanel?.()
  offPanel = undefined
  wrapper?.unmount()
  wrapper = undefined
  clearSelection()
  document.body.innerHTML = ''
})

describe('editing a cell of a catalog', () => {
  it.each(['F2', 'Enter'])('opens with %s, selects the entity and saves the one value when the cell is left', async (name) => {
    const { patches } = await open()
    await edit(1, 'vendor', name)
    expect(selectionState.current).toMatchObject({ kind: 'entity', entityId: 2, name: 'ERP' })
    expect(document.activeElement).toBe(input())
    expect(input().value).toBe('SAP')
    expect(input().getAttribute('aria-label')).toBe('Vendor of ERP')
    await type('Oracle')
    expect(dirty()).toBe(true)
    await clickElsewhere()
    expect(at('cell-editor')).toBeNull()
    expect(patches()).toMatchObject([{ path: '/api/v1/entities/2', ifMatch: '"1"', body: { properties: [{ propertyDefId: VENDOR_DEFINITION.id, value: 'Oracle' }] } }])
    expect(cell(1, 'vendor').textContent).toBe('Oracle')
    expect(at('cell-saved')!.textContent).toBe('Vendor of “ERP” was saved.')
    expect(dirty()).toBe(false)
  })

  it('renames an entity, and the selection follows', async () => {
    const { patches } = await open()
    await edit(1, 'name', 'Enter')
    expect(router.currentRoute.value.path).toBe(`/catalogs/${CATALOG.id}`)
    await type('ERP 2')
    await key(input(), 'Enter')
    expect(patches()[0]!.body).toEqual({ name: 'ERP 2' })
    expect(focused()).toBe(cell(1, 'name'))
    expect(cell(1, 'name').textContent).toBe('ERP 2')
    expect(selectionState.current).toMatchObject({ entityId: 2, name: 'ERP 2' })
  })

  it('removes a value and edits a description', async () => {
    const { patches } = await open()
    await edit(0, 'vendor')
    await type('')
    await key(input(), 'Enter')
    await edit(0, 'description')
    await type('All customers')
    await key(input(), 'Enter')
    expect(patches().map((request) => request.body)).toEqual([{ properties: [{ propertyDefId: VENDOR_DEFINITION.id, value: '' }] }, { description: 'All customers' }])
    expect(patches()[1]!.ifMatch).toBe('"2"')
  })

  it('writes nothing for an unchanged value and restores the old one with Esc', async () => {
    const { patches } = await open()
    await edit(1, 'vendor')
    await clickElsewhere()
    expect(at('cell-editor')).toBeNull()
    await edit(1, 'vendor')
    await type('Oracle')
    await key(input(), 'Escape')
    expect(cell(1, 'vendor').textContent).toBe('SAP')
    expect(focused()).toBe(cell(1, 'vendor'))
    expect(patches()).toHaveLength(0)
  })

  it('takes a name of 255 characters and no longer one', async () => {
    await open()
    await edit(1, 'name')
    expect(input().maxLength).toBe(255)
  })

  it('offers no editing to a reader, and Enter opens the history', async () => {
    await open({ me: ME_VIEWER })
    expect(document.querySelector('[data-cell]')).toBeNull()
    expect(at('cell-keys')).toBeNull()
    const name = [...document.querySelectorAll<HTMLElement>('[data-testid="entity-name"]')].find((element) => element.textContent === 'ERP')!
    await key(name, 'F2')
    expect(at('cell-editor')).toBeNull()
    await key(name, 'Enter')
    expect(router.currentRoute.value.path).toBe('/entities/2/history')
  })
})

describe('the keys', () => {
  it('goes with Tab to the next cell that can be changed and on to the next row', async () => {
    const { patches } = await open({ locked: [STATUS_DEFINITION.id] })
    await edit(0, 'name')
    await type('CRM')
    // external ID is a system field, the status is locked
    await key(input(), 'Tab')
    expect(patches()).toHaveLength(1)
    expect(at('cell-editor')!.closest('td')!.cellIndex).toBe(3)
    await key(input(), 'Tab')
    expect(at('cell-editor')!.closest('td')!.cellIndex).toBe(4)
    await key(input(), 'Tab')
    expect(input().getAttribute('aria-label')).toBe('Name of ERP')
    expect(selectionState.current).toMatchObject({ entityId: 2 })
    await key(input(), 'Tab', { shiftKey: true })
    expect(input().getAttribute('aria-label')).toBe('Description of CRM')
    expect(patches()).toHaveLength(1)
  })

  it('stays at the cell after the last and before the first one', async () => {
    await open()
    await edit(2, 'description')
    await key(input(), 'Tab')
    expect(at('cell-editor')).toBeNull()
    expect(focused()).toBe(cell(2, 'description'))
    await edit(0, 'name')
    await key(input(), 'Tab', { shiftKey: true })
    expect(focused()).toBe(cell(0, 'name'))
  })

  it('passes a deleted row and the further rows of the same entity', async () => {
    await open({ me: ME_RESTORER, catalog: { ...WIDE, joinDefinitions: [INTERFACES_JOIN] } }, [APPLICATIONS[0]!, LEGACY_CRM, APPLICATIONS[1]!], `?deleted=1&mode=${INTERFACES_JOIN.id}:rows`)
    await edit(0, 'description')
    await key(input(), 'Tab')
    expect(input().getAttribute('aria-label')).toBe('Name of ERP')
  })

  it('keeps Shift+Enter for a new line and saves with Enter', async () => {
    const { patches } = await open()
    await edit(0, 'description')
    expect((await key(input(), 'Enter', { shiftKey: true })).defaultPrevented).toBe(false)
    expect(at('cell-editor')).not.toBeNull()
    await type('One\nTwo')
    await key(input(), 'Enter')
    expect(patches()[0]!.body).toEqual({ description: 'One\nTwo' })
  })

  it('moves between the cells with the arrow keys and selects with Space', async () => {
    await open()
    control(0, 'name').focus()
    await key(control(0, 'name'), 'ArrowRight')
    expect(focused()).toBe(cell(0, 'externalId'))
    await key(focused()!, 'ArrowDown')
    expect(focused()).toBe(cell(1, 'externalId'))
    await key(focused()!, ' ')
    expect(selectionState.current).toMatchObject({ entityId: 2 })
    await key(focused()!, 'ArrowLeft')
    expect(document.activeElement).toBe(control(1, 'name'))
    await key(document.activeElement as HTMLElement, 'ArrowUp')
    await key(document.activeElement as HTMLElement, 'ArrowUp')
    expect(focused()).toBe(cell(0, 'name'))
  })
})

describe('the mouse', () => {
  it('selects with a click and opens the history with a double click', async () => {
    await open()
    cell(1, 'status').click()
    await flushPromises()
    expect(selectionState.current).toMatchObject({ entityId: 2, name: 'ERP' })
    expect(document.activeElement).toBe(cell(1, 'status'))
    cell(1, 'status').dispatchEvent(new MouseEvent('dblclick', { bubbles: true }))
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/entities/2/history')
  })
})

describe('cells that cannot be edited', () => {
  const join = { ...WIDE, joinDefinitions: [INTERFACES_JOIN] }
  it.each<[string, string, string, NonNullable<Parameters<typeof open>[0]>]>([
    ['a system field', 'externalId', 'The system sets this field; it cannot be changed here.', {}],
    ['a joined value', `${INTERFACES_JOIN.id}.protocol`, 'This value belongs to another entity. Change it there.', { catalog: join }],
    ['a joined name', `${INTERFACES_JOIN.id}.name`, 'This value belongs to another entity. Change it there.', { catalog: join }],
    ['a restricted column', 'vendor', 'You may not see this value.', { unreadable: ['vendor'] }],
    ['an imported entity', 'name', 'The package of this entity locks this field.', { imported: [1] }],
    ['a property without the right to write', 'vendor', 'You may not change this value.', { locked: [VENDOR_DEFINITION.id] }],
  ])('says why for %s', async (_, column, text, options) => {
    await open(options)
    await edit(0, column)
    expect(at('cell-editor')).toBeNull()
    expect(hint()).toBe(text)
  })

  it('edits a property of the organization of an imported entity', async () => {
    await open({ imported: [1] })
    await edit(0, 'vendor')
    expect(at('cell-editor')).not.toBeNull()
  })

  it('says it for a deleted entity, whose name keeps Enter for the history', async () => {
    await open({ me: ME_RESTORER }, [LEGACY_CRM], '?deleted=1')
    await edit(0, 'name')
    expect(hint()).toBe('This entity is deleted. Restore it first.')
    await key(control(0, 'name'), 'Enter')
    expect(router.currentRoute.value.path).toBe('/entities/1/history')
  })
})

describe('a rejected cell', () => {
  const MISSING = { status: 422, errors: [{ field: 'properties[0]', message: 'Vendor is mandatory', code: 'MANDATORY_MISSING' }] }

  it('stays open with the reason and lets no other cell open', async () => {
    const { patches } = await open({ rejectPatch: MISSING })
    await edit(1, 'vendor')
    await type('')
    await key(input(), 'Tab')
    expect(at('cell-message')!.textContent).toBe('Vendor is mandatory')
    expect(input().getAttribute('aria-describedby')).toBe(at('cell-message')!.id)
    await edit(0, 'name')
    expect(input().getAttribute('aria-label')).toBe('Vendor of ERP')
    expect(patches()).toHaveLength(2)
    await key(input(), 'Escape')
    expect(cell(1, 'vendor').textContent).toBe('SAP')
  })

  it.each<[string, NonNullable<Parameters<typeof catalogApi>[1]>['rejectPatch'], string]>([
    ['a missing connection', { status: 422, errors: [{ field: 'connections', message: 'Connection missing: Belongs To → Domain', code: 'MANDATORY_CONNECTION_MISSING' }] }, 'Connection missing: Belongs To → Domain'],
    ['a missing permission', { status: 403, type: 'forbidden' }, 'You may not change this value.'],
    ['a deleted entity', { status: 404, type: 'not-found' }, 'This entity was deleted meanwhile or is no longer available.'],
    ['an open issue', { status: 409, type: 'entity-blocked', entities: [{ id: 2, issues: [{ solutionName: 'CRM Migration' }] }] }, 'Open issues of the solutions CRM Migration block this change.'],
    ['no connection', 'offline', 'The backend is not reachable.'],
  ])('says so for %s', async (_, rejectPatch, text) => {
    await open({ rejectPatch })
    await edit(1, 'vendor')
    await type('Oracle')
    await clickElsewhere()
    expect(at('cell-message')!.textContent).toBe(text)
    expect(input().value).toBe('Oracle')
  })

  it('is not sent again by every further click, but after a change', async () => {
    const { patches } = await open({ rejectPatch: MISSING })
    await edit(1, 'vendor')
    await type('')
    await clickElsewhere()
    await clickElsewhere()
    expect(patches()).toHaveLength(1)
    await type('Oracle')
    await clickElsewhere()
    expect(patches()).toHaveLength(2)
  })

  it('keeps the order of the rows, and sorts once the value is saved', async () => {
    const { queries } = await open({ rejectPatch: MISSING })
    const before = queries().length
    await edit(1, 'vendor')
    await type('')
    at('sort-name')!.click()
    await flushPromises()
    expect(queries()).toHaveLength(before)
    expect(at('cell-message')).not.toBeNull()
    expect(await unsaved.find((handle) => handle.dirty())!.save!()).toBe(false)
  })

  it('sorts after the save of an open cell', async () => {
    const { patches, recorded } = await open()
    await edit(1, 'vendor')
    await type('Oracle')
    at('sort-name')!.click()
    await flushPromises()
    expect(patches()).toHaveLength(1)
    expect(recorded.at(-1)!.query.sort).toBe('name:asc')
  })
})

describe('changed by others meanwhile', () => {
  it('saves beside the change of another field', async () => {
    const { patches } = await open({ beforePatch: (application, attempt) => attempt === 1 && ((application.status = 'planned'), true) })
    await edit(1, 'vendor')
    await type('Oracle')
    await key(input(), 'Enter')
    expect(patches().map((request) => request.ifMatch)).toEqual(['"1"', '"2"'])
    expect(at('cell-editor')).toBeNull()
  })

  it('shows another value of the same field and stores the own one with the next save', async () => {
    const { patches } = await open({ beforePatch: (application, attempt) => attempt === 1 && ((application.vendor = 'Microsoft'), true) })
    await edit(1, 'vendor')
    await type('Oracle')
    await key(input(), 'Enter')
    expect(at(`edit-notice-${VENDOR_DEFINITION.id}`)!.textContent).toContain('“Microsoft”')
    // a click elsewhere does not replace the value of the other person
    await clickElsewhere()
    expect(patches()).toHaveLength(1)
    // Tab reaches the buttons of the notice
    expect((await key(input(), 'Tab')).defaultPrevented).toBe(false)
    await key(input(), 'Enter')
    expect(at('cell-editor')).toBeNull()
    expect(cell(1, 'vendor').textContent).toBe('Oracle')
  })

  it('takes the other value over', async () => {
    const { patches } = await open({ beforePatch: (application, attempt) => attempt === 1 && ((application.vendor = 'Microsoft'), true) })
    await edit(1, 'vendor')
    await type('Oracle')
    await key(input(), 'Enter')
    at(`edit-takeover-${VENDOR_DEFINITION.id}`)!.click()
    await flushPromises()
    expect(input().value).toBe('Microsoft')
    await key(input(), 'Enter')
    expect(patches()).toHaveLength(1)
    expect(cell(1, 'vendor').textContent).toBe('Microsoft')
  })

  it.each([
    [2, false, 3],
    [3, true, 3],
  ])('after %i changes of others in a row: rejected %s', async (changes, rejected, sent) => {
    const { patches } = await open({ beforePatch: (_, attempt) => attempt <= changes })
    await edit(1, 'vendor')
    await type('Oracle')
    await key(input(), 'Enter')
    expect(at('cell-message') !== null).toBe(rejected)
    expect(patches()).toHaveLength(sent)
  })
})

describe('beside the panel and the live update', () => {
  it('does not open while the panel asks about the inputs of another entity', async () => {
    await open()
    select({ kind: 'entity', entityId: 1, name: 'CRM System' })
    offPanel = registerPanelInputs({ key: () => 'entity:::1', label: () => 'CRM System', dirty: () => true, save: async () => true, discard: () => undefined })
    await edit(1, 'vendor')
    expect(at('cell-editor')).toBeNull()
    expect(panelQuestion.pending).toMatchObject({ entityId: 2 })
  })

  it('reads the rows again only when the cell is closed, and keeps the focus on the entity', async () => {
    const { queries } = await open({}, APPLICATIONS, '?sort=vendor:asc')
    const before = queries().length
    const row = [0, 1, 2].find((index) => cell(index, 'name').textContent === 'ERP')!
    await edit(row, 'vendor')
    await type('Aaa')
    await key(input(), 'Tab')
    await new Promise((resolve) => setTimeout(resolve, 1500))
    expect(queries()).toHaveLength(before)
    await key(input(), 'Escape')
    await expect.poll(() => queries().length, { timeout: 8000 }).toBeGreaterThan(before)
    await flushPromises()
    const moved = [0, 1, 2].find((index) => cell(index, 'name').textContent === 'ERP')!
    expect(moved).not.toBe(row)
    expect(focused()).toBe(cell(moved, 'description'))
  }, 15_000)
})
