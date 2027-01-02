import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { createMemoryHistory, createRouter, RouterView } from 'vue-router'
import { defineComponent, h, provide, shallowRef } from 'vue'
import { setLanguage } from '../../../i18n'
import { PROPERTIES_HOST } from '../../../shared/layout/propertiesHost'
import { clearSelection, selectionState } from '../../../shared/state/selection'
import { TAB_CONTEXT, type UnsavedHandle } from '../../../shared/workspace/tabContext'
import {
  APPLICATION_COMPONENT,
  APPLICATION_WITH_DOMAIN,
  APPLICATIONS,
  CATALOG,
  catalogApi,
  DOMAIN_RULE,
  FLOW_CATALOG,
  FLOWS,
  ME_VIEWER,
  OWNER_DEFINITION,
  STATUS_DEFINITION,
  VENDOR_DEFINITION,
  type Application,
  type CatalogRequest,
} from '../../../test/catalogs'
import MandatoryConnectionInput from '../../entity/components/MandatoryConnectionInput.vue'
import { fillable } from '../state/newEntity'
import CatalogPage from './CatalogPage.vue'

// spec catalog/catalog-capture (US-069, design D3 to D5 of us-069-capture-entity-in-catalog)
let wrapper: VueWrapper | undefined
let unsaved: UnsavedHandle[] = []

async function open(options: NonNullable<Parameters<typeof catalogApi>[1]> = {}, rows: Application[] = APPLICATIONS, query = '') {
  const recorded: CatalogRequest[] = []
  const fetchFn = catalogApi(rows, { type: APPLICATION_WITH_DOMAIN, recorded, ...options })
  const id = (options.catalog as { id: string } | undefined)?.id ?? CATALOG.id
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/catalogs/:id', component: CatalogPage, props: (route) => ({ id: route.params.id, fetchFn }) },
      { path: '/:rest(.*)', component: { render: () => h('div') } },
    ],
  })
  await router.push(`/catalogs/${id}${query}`)
  const host = document.createElement('div')
  host.id = 'host'
  document.body.append(host)
  unsaved = []
  wrapper = mount(
    defineComponent({
      setup() {
        provide(PROPERTIES_HOST, shallowRef<HTMLElement | null>(host))
        provide(TAB_CONTEXT, { register: (handle) => (unsaved.push(handle), () => undefined), setTitle: () => undefined })
        return () => h(RouterView)
      },
    }),
    { attachTo: document.body, global: { plugins: [ui, router] } },
  )
  await flushPromises()
  return { created: () => recorded.filter((request) => request.path === '/api/v1/entities').map((request) => request.body), recorded }
}

const at = (testId: string) => document.body.querySelector<HTMLElement>(`[data-testid="${testId}"]`)
const texts = (testId: string) => [...document.body.querySelectorAll(`[data-testid="${testId}"]`)].map((element) => element.textContent?.trim())
const inside = (testId: string) => at(testId)!.querySelector<HTMLInputElement>('input')!
const dirty = () => unsaved.some((handle) => handle.dirty())
async function press(testId: string) {
  at(testId)!.click()
  await flushPromises()
}
async function type(input: HTMLInputElement, value: string) {
  input.value = value
  input.dispatchEvent(new Event('input', { bubbles: true }))
  await flushPromises()
}
async function key(element: HTMLElement, name: string) {
  element.dispatchEvent(new KeyboardEvent('keydown', { key: name, bubbles: true, cancelable: true }))
  await flushPromises()
}
const nameInput = () => at('new-entity-name') as HTMLInputElement
async function chooseDomain(value = { label: 'Sales', value: '902' }) {
  wrapper!.findComponent(MandatoryConnectionInput).vm.$emit('update:modelValue', value)
  await flushPromises()
}
async function fill(name = 'Treasury') {
  await press('new-entity')
  await type(nameInput(), name)
  await type(inside('new-panel-field-Owner'), 'Maria')
  await chooseDomain()
}

beforeEach(() => setLanguage('en'))
afterEach(() => {
  wrapper?.unmount()
  wrapper = undefined
  clearSelection()
  document.body.innerHTML = ''
})

describe('the new row of a catalog', () => {
  it('opens at the top with the focus in the name and the same entity in the panel', async () => {
    await open()
    await press('new-entity')
    expect(at('catalog-table')!.querySelector('tbody tr')).toBe(at('new-entity-row'))
    expect(document.activeElement).toBe(nameInput())
    expect(document.getElementById('host')!.contains(at('new-entity-panel'))).toBe(true)
    await type(nameInput(), 'Treasury')
    expect(at('new-entity-heading')!.textContent).toBe('Treasury')
    expect((at('new-panel-name') as HTMLInputElement).value).toBe('Treasury')
    expect(selectionState.current).toMatchObject({ kind: 'canvas', fallback: { kind: 'catalog', id: CATALOG.id } })
  })

  it('has an input only in the columns that can be filled', async () => {
    const columns = [{ field: 'externalId' }, { field: 'name' }, { propertyDefId: STATUS_DEFINITION.id }, { field: 'updatedAt' }, { propertyDefId: VENDOR_DEFINITION.id }]
    await open({ catalog: { ...CATALOG, columns } })
    await press('new-entity')
    const reachable = [...at('new-entity-row')!.querySelectorAll('td')].map((cell) => cell.querySelector('input, button') !== null)
    expect(reachable.slice(0, 5)).toEqual([false, true, true, false, true])
    expect(at('new-cell-externalId')!.textContent).toContain('This column cannot be filled here.')
  })

  it('opens in an empty catalog too', async () => {
    await open({}, [])
    expect(at('catalog-empty')!.textContent).toContain('plus icon')
    await press('new-entity')
    expect(at('catalog-empty')).toBeNull()
    expect(at('new-entity-row')).not.toBeNull()
    expect(at('catalog-page-info')).toBeNull()
  })

  it('is not offered without entity:write and in a connection catalog', async () => {
    await open({ me: ME_VIEWER })
    expect(at('new-entity')).toBeNull()
    wrapper!.unmount()
    await open({ catalog: FLOW_CATALOG }, FLOWS)
    expect(at('catalog-table')).not.toBeNull()
    expect(at('new-entity')).toBeNull()
  })

  it('is not promised to a reader of an empty catalog', async () => {
    await open({ me: ME_VIEWER }, [])
    expect(at('catalog-empty')!.textContent).not.toContain('plus icon')
  })

  it.each([
    [undefined, true],
    [{ visibilityMode: 'public', readRoles: [], writeRoles: [] }, true],
    [{ visibilityMode: 'role-restricted', readRoles: ['a'], writeRoles: ['finance'] }, true],
    [{ visibilityMode: 'role-restricted', readRoles: ['a'], writeRoles: ['other'] }, false],
    [{ visibilityMode: 'connection-scoped', readRoles: [], writeRoles: [] }, false],
  ])('fills a property with the visibility %j: %s', (visibility, expected) => {
    expect(fillable({ propertyDefinition: { visibility } } as never, new Set(['finance']))).toBe(expected)
  })
})

describe('mandatory information of the new row', () => {
  it('is named, and each entry leads to its field', async () => {
    const { created } = await open()
    await press('new-entity')
    expect(texts('new-entity-missing-entry')).toEqual(['Name', 'Owner', 'Belongs To → Domain'])
    await type(nameInput(), 'Treasury')
    await key(nameInput(), 'Enter')
    expect(created()).toEqual([])
    expect(texts('new-entity-missing-entry')).toEqual(['Owner', 'Belongs To → Domain'])
    expect(document.activeElement).toBe(inside('new-panel-field-Owner'))
    expect(at('new-panel-field-Owner')!.textContent).toContain('Required value missing')
    at('new-entity-actions')!.querySelectorAll<HTMLElement>('[data-testid="new-entity-missing-entry"]')[1]!.click()
    await flushPromises()
    expect(at('new-panel-connection')!.contains(document.activeElement)).toBe(true)
  })

  it('is saved together with Enter, and the next empty row opens', async () => {
    const { created } = await open()
    await fill()
    expect(at('new-entity-missing')).toBeNull()
    await key(nameInput(), 'Enter')
    expect(created()).toEqual([
      {
        metatypeId: APPLICATION_COMPONENT.id,
        name: 'Treasury',
        properties: [{ propertyDefId: OWNER_DEFINITION.id, value: 'Maria' }],
        connections: [{ connectionMetatypeId: DOMAIN_RULE.connectionMetatype.id, direction: 'outgoing', entityId: 902 }],
      },
    ])
    expect(at('new-entity-saved')!.textContent).toContain('“Treasury” was saved.')
    expect(at('catalog-table')!.textContent).toContain('Treasury')
    expect(nameInput().value).toBe('')
    expect(document.activeElement).toBe(nameInput())
    expect(dirty()).toBe(false)
  })

  it('is saved with "Save", which closes the row and shows the entity', async () => {
    const { created } = await open()
    await fill()
    await press('new-entity-save')
    expect(created()).toHaveLength(1)
    expect(at('new-entity-row')).toBeNull()
    expect(at('new-entity-panel')).toBeNull()
    expect(selectionState.current).toEqual({ kind: 'entity', entityId: APPLICATIONS.length + 1, name: 'Treasury' })
  })

  it('says when the saved entity is not among the rows', async () => {
    await open({}, APPLICATIONS, '?filter=status:eq:active')
    await fill()
    await press('new-entity-save')
    expect(at('new-entity-saved')!.textContent).toContain('not among the rows shown')
  })

  it('shows what the server rejected at its field and keeps the inputs', async () => {
    await open({
      rejectEntity: {
        status: 422,
        errors: [
          { field: 'properties[0].value', message: 'Unknown owner', code: 'INVALID_VALUE' },
          { field: 'connections[0].entityId', message: 'The domain was deleted', code: 'TARGET_NOT_FOUND' },
        ],
      },
    })
    await fill()
    await press('new-entity-save')
    expect(at('new-panel-field-Owner')!.textContent).toContain('Unknown owner')
    expect(at('new-panel-connection')!.textContent).toContain('The domain was deleted')
    expect(at('new-entity-failure')).toBeNull()
    expect(nameInput().value).toBe('Treasury')
    expect(inside('new-panel-field-Owner').value).toBe('Maria')
  })

  it('shows a refusal without a field in the row', async () => {
    await open({ rejectEntity: { status: 403 } })
    await fill()
    await press('new-entity-save')
    expect(at('new-entity-failure')!.textContent).toContain('You may not create this entity')
  })

  it('sends an emptied default, so that the server does not fill it in again', async () => {
    const type_ = { ...APPLICATION_COMPONENT, propertyMappings: APPLICATION_COMPONENT.propertyMappings.map((mapping) => (mapping.propertyDefinition.id === VENDOR_DEFINITION.id ? { ...mapping, defaultValue: { valueText: 'SAP' } } : mapping)) }
    const { created } = await open({ type: type_ })
    await press('new-entity')
    expect(inside('new-panel-field-Vendor').value).toBe('SAP')
    await type(nameInput(), 'Treasury')
    await type(inside('new-panel-field-Vendor'), '')
    await press('new-entity-save')
    expect(created()).toMatchObject([{ properties: [{ propertyDefId: VENDOR_DEFINITION.id, value: '' }], connections: [] }])
  })
})

describe('discarding the new row', () => {
  it('writes nothing with Esc and returns the focus to the plus icon', async () => {
    const { created } = await open()
    await fill()
    expect(dirty()).toBe(true)
    await key(nameInput(), 'Escape')
    expect(at('new-entity-row')).toBeNull()
    expect(created()).toEqual([])
    expect(dirty()).toBe(false)
    expect(document.activeElement).toBe(at('new-entity'))
    expect(selectionState.current).toMatchObject({ kind: 'catalog', id: CATALOG.id })
  })

  it('asks for a filled row and not for an empty one', async () => {
    await open()
    await press('new-entity')
    expect(dirty()).toBe(false)
    await type(nameInput(), 'T')
    expect(dirty()).toBe(true)
    expect(unsaved.find((handle) => handle.dirty())!.names()).toEqual(['T'])
    expect(await unsaved.find((handle) => handle.dirty())!.save!()).toBe(false)
  })
})

describe('an existing name', () => {
  const sameName = APPLICATIONS[0]!.name

  it('is named before saving and saved only after "Create anyway"', async () => {
    const { created } = await open()
    await fill(sameName.toUpperCase())
    await key(nameInput(), 'Enter')
    expect(created()).toEqual([])
    expect(at('new-entity-same')!.textContent).toContain(sameName)
    await key(nameInput(), 'Enter')
    expect(created()).toEqual([])
    await press('new-entity-anyway')
    expect(created()).toMatchObject([{ name: sameName.toUpperCase() }])
  })

  it('is asked anew for another name', async () => {
    await open()
    await fill(sameName)
    await press('new-entity-save')
    expect(at('new-entity-same')).not.toBeNull()
    await type(nameInput(), `${sameName} 2`)
    expect(at('new-entity-same')).toBeNull()
  })

  it('can be created although the check failed, but not unnoticed', async () => {
    const { created } = await open({ searchFails: true })
    await fill()
    await press('new-entity-save')
    expect(at('new-entity-same')!.textContent).toContain('could not be checked')
    expect(created()).toEqual([])
    await press('new-entity-anyway')
    expect(created()).toHaveLength(1)
  })
})
