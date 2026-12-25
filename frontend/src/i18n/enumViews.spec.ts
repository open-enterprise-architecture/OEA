import ui from '@nuxt/ui/vue-plugin'
import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import TableWidget from '../features/dashboard/components/TableWidget.vue'
import PropertyInput from '../features/entity/components/PropertyInput.vue'
import { fieldValue } from '../features/entity/state/fields'
import { shownOf, inputOf } from '../features/entity/state/panelFields'
import { shownValue, display } from '../features/solution/state/deltaEditing'
import PropertyValueText from '../shared/components/PropertyValueText.vue'
import { widgetData, TABLE_WIDGET } from '../test/dashboards'
import { clearLabels, labels } from './labels'
import type { PropertyMapping } from '../features/metamodel/api/metamodel'

// US-172, issue #475, design D9 of us-172-message-log: the text of an enumeration value in every view, the stored value everywhere else
enableAutoUnmount(afterEach)
const STATUS = 'a1000000-0000-4000-8000-0000000000c3'
const t = ((key: string) => key) as (key: string) => string
const label = (value: string, text: string) => ({ [`property-def.${STATUS}.value.${value}`]: text })

beforeEach(() => {
  clearLabels()
  labels.locale = 'de'
  labels.bundle = { ...label('active', 'Aktiv'), ...label('retired', 'Ausgemustert') }
})
afterEach(() => clearLabels())

describe('the text of a value (details of the entity, panels, portal)', () => {
  const value = (extra: Record<string, unknown>) => ({ propertyDefId: STATUS, propertyName: 'Status', dataType: 'enum', redacted: false, ...extra }) as never

  it('shows the translated text', () => {
    const wrapper = mount(PropertyValueText, { props: { value: value({ valueEnum: 'active' }) } })
    expect(wrapper.get('[data-testid="value-text"]').text()).toBe('Aktiv')
  })

  it.each([
    ['a value without a key', { valueEnum: 'planned' }, 'planned'],
    ['a text value, never translated', { valueText: 'active' }, 'active'],
    ['an integer', { valueInt: 5 }, '5'],
  ])('shows %s as it is stored', (_name, extra, shown) => {
    const wrapper = mount(PropertyValueText, { props: { value: value(extra) } })
    expect(wrapper.get('[data-testid="value-text"]').text()).toBe(shown)
  })

  it('keeps "Restricted" and "No value"', () => {
    expect(mount(PropertyValueText, { props: { value: value({ redacted: true, valueEnum: 'active' }) } }).get('[data-testid="value-restricted"]').text()).toBe('Restricted')
    expect(mount(PropertyValueText, { props: { value: value({}) } }).find('[data-testid="value-none"]').exists()).toBe(true)
  })

  it('follows a bundle that was read again', async () => {
    const wrapper = mount(PropertyValueText, { props: { value: value({ valueEnum: 'planned' }) } })
    expect(wrapper.get('[data-testid="value-text"]').text()).toBe('planned')
    labels.bundle = { ...labels.bundle, ...label('planned', 'Geplant') }
    await flushPromises()
    expect(wrapper.get('[data-testid="value-text"]').text()).toBe('Geplant')
  })
})

describe('the panels: the text is shown, the stored value is kept', () => {
  const stored = { propertyDefId: STATUS, propertyName: 'Status', dataType: 'enum', redacted: false, valueEnum: 'active' } as never

  it('shows the text as the value of the entity and keeps the stored value as the input', () => {
    expect(shownOf(stored)).toBe('Aktiv')
    expect(inputOf(stored)).toBe('active')
  })

  it('shows the text of a value of a solution, and keeps the stored one as the input', () => {
    expect(shownValue({ valueEnum: 'retired' }, STATUS)).toBe('Ausgemustert')
    expect(display({ valueEnum: 'retired' })).toBe('retired')
    expect(shownValue({ valueEnum: 'retired' })).toBe('retired')
    expect(shownValue({ valueText: 'retired' }, STATUS)).toBe('retired')
    expect(shownValue(undefined, STATUS)).toBeUndefined()
  })
})

describe('the input', () => {
  const mapping = {
    id: 'm1',
    necessity: 'optional',
    validFrom: '2026-01-01',
    sortOrder: 1,
    propertyDefinition: { id: STATUS, name: 'Status', dataType: 'enum', enumValues: [{ value: 'active', sortOrder: 0 }, { value: 'planned', sortOrder: 1 }], refMetatype: null },
  } as unknown as PropertyMapping

  it('lists the translated texts and sends the stored value', async () => {
    const wrapper = mount(PropertyInput, { props: { mapping, modelValue: 'active' }, global: { plugins: [ui] } })
    await flushPromises()
    const select = wrapper.getComponent({ name: 'Select' })
    const items = select.props('items') as { label: string; value: string }[]
    expect(items).toEqual([
      { label: 'Aktiv', value: 'active' },
      { label: 'planned', value: 'planned' },
    ])
    expect(wrapper.text()).toContain('Aktiv')
    select.vm.$emit('update:modelValue', 'planned')
    expect(wrapper.emitted('update:modelValue')?.at(-1)).toEqual(['planned'])
  })
})

describe('the history, the restore and the merge', () => {
  it.each([
    ['active', 'enum', 'Aktiv'],
    ['planned', 'enum', 'planned'],
    ['active', 'string', 'active'],
    ['active', 'text', 'active'],
    ['', 'enum', '—'],
    [null, 'enum', '—'],
  ] as const)('shows %s of the type %s as %s', (value, dataType, shown) => {
    expect(fieldValue(value, dataType, STATUS, t)).toBe(shown)
  })

  it('never translates a system field, even when it has the stored name of a value', () => {
    expect(fieldValue('active', 'system', 'name', t)).toBe('active')
  })
})

describe('the table widget', () => {
  it('shows an enumeration column in the language of the person and the others as they are', () => {
    const data = widgetData(TABLE_WIDGET)
    data.table!.columns = [{ ...data.table!.columns[0]!, key: 'status', label: 'Status', filterType: 'enum', propertyDefId: STATUS } as never, { ...data.table!.columns[0]!, key: 'note', label: 'Note', filterType: 'text' } as never]
    data.table!.rows = [{ entityId: 1, values: { status: 'active', note: 'active' } } as never, { entityId: 2, values: { status: 'planned', note: null } } as never]
    const wrapper = mount(TableWidget, { props: { data, loadPage: async () => ({ ok: true as const, value: data }) }, global: { plugins: [ui] } })
    const rows = wrapper.findAll('[data-testid="widget-row"]').map((row) => row.findAll('td').map((cell) => cell.text()))
    expect(rows).toEqual([['Aktiv', 'active'], ['planned', '']])
  })
})
