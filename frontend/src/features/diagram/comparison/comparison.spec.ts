import ui from '@nuxt/ui/vue-plugin'
import { enableAutoUnmount, mount } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import type { DiagramComparison } from '../api/diagramCheckpoints'
import DiagramComparisonMarks from './DiagramComparisonMarks.vue'
import DiagramComparisonPanel from './DiagramComparisonPanel.vue'
import { itemsOf, MARK_ICONS, type MarkKind } from './comparisonModel'

// spec diagram/diagram-checkpoints "Compare a state with the current state" (US-166; design D6 of us-166-diagram-checkpoints)
enableAutoUnmount(afterEach)

const box = (x: number) => ({ x, y: 20, width: 100, height: 40 })
const comparison: DiagramComparison = {
  operationSeq: 3,
  differenceCount: 6,
  shapes: [
    { id: 's-added', kind: 'shape', change: 'added', label: 'Billing', entityId: 1, throughDiagram: true, old: null, current: box(10), attributes: [] },
    { id: 's-removed', kind: 'shape', change: 'removed', label: 'Ledger', entityId: 2, throughDiagram: true, old: box(200), current: null, attributes: [] },
    { id: 's-moved', kind: 'shape', change: 'moved', label: 'CRM', entityId: 3, throughDiagram: true, old: box(0), current: box(50), attributes: [{ attribute: 'x', oldValue: 0, newValue: 50, throughDiagram: true }] },
    { id: 's-resized', kind: 'shape', change: 'resized', label: 'ERP', entityId: 4, throughDiagram: true, old: box(0), current: { ...box(0), width: 150 }, attributes: [] },
  ],
  edges: [],
  hierarchyLines: [],
  notes: [{ id: 'n1', kind: 'note', change: 'added', label: 'Check', entityId: null, throughDiagram: true, old: null, current: box(5), attributes: [] }],
  entities: [
    { id: 7, kind: 'entity', change: 'changed', name: 'Invoicing', throughDiagram: false, attributes: [{ attribute: 'name', oldValue: 'Billing', newValue: 'Invoicing', throughDiagram: false }] },
  ],
}
const items = itemsOf(comparison, (id) => (id === 7 ? box(300) : undefined))

describe('comparison model', () => {
  it('derives the marks from the differences and centres a renamed entity on its shape', () => {
    expect(items.map((item) => [item.key, item.mark])).toEqual([
      ['shapes-s-added', 'added'], ['shapes-s-removed', 'removed'], ['shapes-s-moved', 'moved'], ['shapes-s-resized', 'resized'], ['notes-n1', 'added'], ['entities-7', 'renamed'],
    ])
    expect(items.find((item) => item.key === 'shapes-s-removed')!.box).toEqual(box(200))
    expect(items.find((item) => item.key === 'shapes-s-moved')!.oldBox).toEqual(box(0))
    expect(items.find((item) => item.key === 'entities-7')!.box).toEqual(box(300))
    expect(items.find((item) => item.key === 'entities-7')!.throughDiagram).toBe(false)
  })
})

describe('DiagramComparisonMarks', () => {
  const kinds = Object.keys(MARK_ICONS) as MarkKind[]

  it.each(kinds)('a %s mark has an icon, a text label and an accessible name', (mark) => {
    const wrapper = mount(DiagramComparisonMarks, {
      props: { items: [{ key: 'k', group: 'shapes', mark, label: 'Billing', box: box(0), throughDiagram: true, attributes: [] }], viewport: { x: 0, y: 0, zoom: 1 } },
      global: { plugins: [ui] },
    })
    const element = wrapper.get('[data-testid="comparison-mark-k"]')
    expect(element.attributes('role')).toBe('img')
    expect(element.attributes('aria-label')).toContain('Billing')
    expect(element.text().length).toBeGreaterThan(0)
    expect(element.find('[aria-hidden="true"]').exists()).toBe(true)
  })

  it('draws the old outline of a moved element dashed and a removed element dashed and faded', () => {
    const wrapper = mount(DiagramComparisonMarks, { props: { items, viewport: { x: 0, y: 0, zoom: 1 } }, global: { plugins: [ui] } })
    expect(wrapper.find('[data-testid="comparison-old-shapes-s-moved"]').classes()).toContain('border-dashed')
    expect(wrapper.get('[data-testid="comparison-mark-shapes-s-removed"]').classes()).toEqual(expect.arrayContaining(['border-dashed', 'opacity-60']))
    expect(wrapper.get('[data-testid="comparison-mark-shapes-s-removed"]').text()).toContain('Removed')
    expect(wrapper.get('[data-testid="comparison-mark-shapes-s-added"]').text()).toContain('Added')
    expect(wrapper.get('[data-testid="comparison-mark-entities-7"]').text()).toContain('Renamed')
  })
})

describe('DiagramComparisonPanel', () => {
  const panel = (extra: object = {}) => mount(DiagramComparisonPanel, { props: { title: 'Before the merge', count: 6, items, ...extra }, global: { plugins: [ui] } })

  it('groups the differences by kind, names the attributes, and says that the diagram is read-only', () => {
    const wrapper = panel()
    expect(wrapper.get('[data-testid="comparison-readonly"]').text()).toContain('read-only')
    expect(wrapper.get('[data-testid="comparison-count"]').text()).toBe('6 differences')
    expect(wrapper.get('[data-testid="comparison-panel"]').text()).toContain('Entities and connections (1)')
    expect(wrapper.get('[data-testid="comparison-item-entities-7"]').text()).toContain('name: Billing → Invoicing')
    expect(wrapper.get('[data-testid="comparison-item-entities-7"]').text()).toContain('outside the diagram')
  })

  it('offers no editing action: only the items and "Close comparison"', () => {
    const wrapper = panel()
    const labels = wrapper.findAll('button').map((button) => button.attributes('data-testid') ?? '')
    expect(labels.filter((id) => !id.startsWith('comparison-item-'))).toEqual(['comparison-close'])
  })

  it('says so when there is no difference', () => {
    const wrapper = panel({ count: 0, items: [] })
    expect(wrapper.get('[data-testid="comparison-count"]').text()).toBe('No differences')
    expect(wrapper.find('[data-testid="comparison-none"]').exists()).toBe(true)
  })

  it('emits the chosen item and the close, and marks the chosen item as pressed', async () => {
    const wrapper = panel({ selected: 'shapes-s-moved' })
    expect(wrapper.get('[data-testid="comparison-item-shapes-s-moved"]').attributes('aria-pressed')).toBe('true')
    await wrapper.get('[data-testid="comparison-item-shapes-s-added"]').trigger('click')
    await wrapper.get('[data-testid="comparison-close"]').trigger('click')
    expect((wrapper.emitted('choose')![0]![0] as { key: string }).key).toBe('shapes-s-added')
    expect(wrapper.emitted('close')).toHaveLength(1)
  })
})
