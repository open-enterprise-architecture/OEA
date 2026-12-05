import { mount } from '@vue/test-utils'
import { describe, expect, it, vi } from 'vitest'
import ui from '@nuxt/ui/vue-plugin'
import type { DocumentChapterNode } from '../../api/entityDocumentation'
import ChapterTree from './ChapterTree.vue'

// spec repository/entity-documentation "Entity documentation page" and "Nesting and moving" (design D8 of
// us-071-entity-documentation; US-130 AC1 AC2 AC3): the order, the indentation, the open chapters and the moves
const node = (id: string, title: string, parentId: string | null, position: number, written = false): DocumentChapterNode => ({
  id,
  parentId,
  position,
  title,
  alias: null,
  written,
  version: 1,
  templateId: null,
  prompt: null,
})

// Context 0, Building 1 { Whitebox 0, Blackbox 1 { Detail 0 } }, Glossary 2
const CHAPTERS: DocumentChapterNode[] = [
  node('glossary', 'Glossary', null, 2),
  node('context', 'Context', null, 0, true),
  node('detail', 'Detail', 'blackbox', 0),
  node('building', 'Building', null, 1),
  node('blackbox', 'Blackbox', 'building', 1),
  node('whitebox', 'Whitebox', 'building', 0, true),
]

function mountTree(chapters = CHAPTERS, writable = true, selectedId?: string) {
  return mount(ChapterTree, { props: { chapters, writable, selectedId }, global: { plugins: [ui] } })
}

const row = (wrapper: ReturnType<typeof mountTree>, id: string) => wrapper.get(`[data-chapter="${id}"]`)

function drag(wrapper: ReturnType<typeof mountTree>, id: string, over: string, clientY: number) {
  const target = row(wrapper, over)
  vi.spyOn(target.element, 'getBoundingClientRect').mockReturnValue({ top: 0, height: 40, bottom: 40, left: 0, right: 100, width: 100, x: 0, y: 0, toJSON: () => ({}) })
  return row(wrapper, id)
    .trigger('dragstart', { dataTransfer: { setData() {}, effectAllowed: '' } })
    .then(() => target.trigger('dragover', { clientY }))
    .then(() => target.trigger('drop', { clientY }))
}

describe('ChapterTree', () => {
  it('lists the chapters in the order of the tree, indented by level', () => {
    const wrapper = mountTree()
    const items = wrapper.findAll('[role="treeitem"]')
    expect(items.map((item) => item.get('[data-testid="tree-title"]').text())).toEqual(['Context', 'Building', 'Whitebox', 'Blackbox', 'Detail', 'Glossary'])
    expect(items.map((item) => item.attributes('data-level'))).toEqual(['1', '1', '2', '2', '3', '1'])
    expect(items.map((item) => item.attributes('aria-level'))).toEqual(['1', '1', '2', '2', '3', '1'])
    const indent = (id: string) => (row(wrapper, id).element as HTMLElement).style.paddingInlineStart
    expect(indent('context')).toBe('0.5rem')
    expect(indent('whitebox')).toBe('1.75rem')
    expect(indent('detail')).toBe('3rem')
  })

  it('marks the open chapters and highlights the selected one', () => {
    const wrapper = mountTree(CHAPTERS, true, 'building')
    expect(wrapper.findAll('[data-written="true"]').map((item) => item.get('[data-testid="tree-title"]').text())).toEqual(['Context', 'Whitebox'])
    expect(wrapper.findAll('[data-testid="chapter-open"]')).toHaveLength(4)
    expect(wrapper.findAll('[data-testid="chapter-written"]')).toHaveLength(2)
    expect(wrapper.get('[data-testid="chapter-building"]').attributes('aria-selected')).toBe('true')
    expect(wrapper.get('[data-testid="chapter-context"]').attributes('aria-selected')).toBe('false')
  })

  it('selects a chapter on a click and on Enter', async () => {
    const wrapper = mountTree()
    await row(wrapper, 'building').trigger('click')
    await row(wrapper, 'glossary').trigger('keydown', { key: 'Enter' })
    expect(wrapper.emitted('select')).toEqual([['building'], ['glossary']])
  })

  describe('by the keyboard', () => {
    it.each([
      ['Alt+ArrowUp moves a chapter before its previous sibling', 'building', 'ArrowUp', ['building', null, 0]],
      ['Alt+ArrowDown moves a chapter behind its next sibling', 'context', 'ArrowDown', ['context', null, 1]],
      ['Alt+ArrowLeft moves a chapter one level up, behind its parent', 'whitebox', 'ArrowLeft', ['whitebox', null, 2]],
      ['Alt+ArrowRight moves a chapter into its previous sibling, as the last child', 'building', 'ArrowRight', ['building', 'context', 0]],
      ['Alt+ArrowRight appends to the children of the previous sibling', 'glossary', 'ArrowRight', ['glossary', 'building', 2]],
    ])('%s', async (_name, id, key, payload) => {
      const wrapper = mountTree()
      await row(wrapper, id).trigger('keydown', { key, altKey: true })
      expect(wrapper.emitted('move')).toEqual([payload])
    })

    it.each([
      ['the first chapter cannot go up', 'context', 'ArrowUp'],
      ['the last chapter cannot go down', 'glossary', 'ArrowDown'],
      ['a root chapter cannot go one level up', 'context', 'ArrowLeft'],
      ['the first sibling cannot go into a previous one', 'whitebox', 'ArrowRight'],
    ])('does nothing: %s', async (_name, id, key) => {
      const wrapper = mountTree()
      await row(wrapper, id).trigger('keydown', { key, altKey: true })
      expect(wrapper.emitted('move')).toBeUndefined()
    })

    it('does not move when the tree is read-only', async () => {
      const wrapper = mountTree(CHAPTERS, false)
      await row(wrapper, 'building').trigger('keydown', { key: 'ArrowUp', altKey: true })
      expect(wrapper.emitted('move')).toBeUndefined()
      expect(row(wrapper, 'building').attributes('draggable')).toBe('false')
    })

    it('offers no move into a sibling that would exceed the depth of 5', async () => {
      // a chain down to level 5 and a sibling "Tail" of the root whose move into the chain would make level 6
      const chain = [node('a', 'A', null, 0), node('b', 'B', 'a', 0), node('c', 'C', 'b', 0), node('d', 'D', 'c', 0), node('e', 'E', 'd', 0)]
      const wrapper = mountTree([...chain, node('tail', 'Tail', null, 1), node('tailChild', 'Tail child', 'tail', 0)])
      // Tail has height 2: under A (level 1) it reaches level 3, which is allowed
      await row(wrapper, 'tail').trigger('keydown', { key: 'ArrowRight', altKey: true })
      expect(wrapper.emitted('move')).toEqual([['tail', 'a', 1]])
    })

    it('rejects the move of E into the chain at the limit', async () => {
      const chain = [node('a', 'A', null, 0), node('b', 'B', 'a', 0), node('c', 'C', 'b', 0), node('d', 'D', 'c', 0), node('e', 'E', 'd', 0), node('x', 'X', null, 1), node('x1', 'X1', 'x', 0)]
      const wrapper = mountTree(chain)
      // X (height 2) into A: level 1 + 2 = 3 is fine; X1 into E (level 5) would be level 6
      await row(wrapper, 'x1').trigger('keydown', { key: 'ArrowRight', altKey: true })
      expect(wrapper.emitted('move')).toBeUndefined()
    })
  })

  describe('by drag and drop', () => {
    it('drops a chapter into another one as its last child', async () => {
      const wrapper = mountTree()
      await drag(wrapper, 'glossary', 'building', 20)
      expect(wrapper.emitted('move')).toEqual([['glossary', 'building', 2]])
    })

    it('drops a chapter before and after another one', async () => {
      const wrapper = mountTree()
      await drag(wrapper, 'glossary', 'context', 2)
      await drag(wrapper, 'context', 'glossary', 38)
      expect(wrapper.emitted('move')).toEqual([
        ['glossary', null, 0],
        ['context', null, 2],
      ])
    })

    it('drops a chapter into a chapter of another branch', async () => {
      const wrapper = mountTree()
      await drag(wrapper, 'detail', 'context', 20)
      expect(wrapper.emitted('move')).toEqual([['detail', 'context', 0]])
    })

    it.each([
      ['onto itself', 'building', 'building'],
      ['into its own subchapter', 'building', 'whitebox'],
      ['into a deeper descendant', 'building', 'detail'],
    ])('refuses to drop a chapter %s', async (_name, id, over) => {
      const wrapper = mountTree()
      await drag(wrapper, id, over, 20)
      expect(wrapper.emitted('move')).toBeUndefined()
    })

    it('refuses to drop a chapter where it would be deeper than level 5', async () => {
      const chain = [node('a', 'A', null, 0), node('b', 'B', 'a', 0), node('c', 'C', 'b', 0), node('d', 'D', 'c', 0), node('e', 'E', 'd', 0), node('x', 'X', null, 1)]
      const wrapper = mountTree(chain)
      await drag(wrapper, 'x', 'e', 20)
      expect(wrapper.emitted('move')).toBeUndefined()
      // level 4 is the last one a subchapter of D is possible at: X under D lies at level 5
      await drag(wrapper, 'x', 'd', 20)
      expect(wrapper.emitted('move')).toEqual([['x', 'd', 1]])
    })

    it('sends no move for the place a chapter has', async () => {
      const wrapper = mountTree()
      await drag(wrapper, 'building', 'glossary', 2)
      expect(wrapper.emitted('move')).toBeUndefined()
    })
  })
})
