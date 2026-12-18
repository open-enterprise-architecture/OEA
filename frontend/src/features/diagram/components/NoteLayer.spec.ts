import ui from '@nuxt/ui/vue-plugin'
import { enableAutoUnmount, mount } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import { nextTick } from 'vue'
import type { NoteModel } from '../notes/noteModel'
import NoteLayer from './NoteLayer.vue'

// spec diagram/diagram-notes "Notes on the canvas" (US-165; design D7 of us-165-diagram-notes-and-threads)
enableAutoUnmount(afterEach)

const NOTE: NoteModel = { id: 'n1', text: 'Check the **interface**', color: 'yellow', hiddenInExport: false, x: 10, y: 20, width: 160, height: 100, z: 0, links: ['s1'] }
const BOX = { x: 300, y: 40, width: 100, height: 50 }

function layer(props: { editable?: boolean; notes?: NoteModel[]; linking?: string } = {}) {
  return mount(NoteLayer, {
    props: { notes: [NOTE], viewport: { x: 0, y: 0, zoom: 1 }, bounds: (id: string) => (id === 's1' ? BOX : undefined), editable: true, ...props },
    global: { plugins: [ui] },
    attachTo: document.body,
  })
}

const id = (value: string) => `[data-testid="${value}"]`

describe('the notes on the canvas', () => {
  it('shows the Markdown text and a dashed link to the linked shape', () => {
    const wrapper = layer()
    expect(wrapper.get(id('note-text-n1')).html()).toContain('<strong>interface</strong>')
    expect(wrapper.get(id('note-link-n1-s1')).attributes('stroke-dasharray')).toBeTruthy()
  })

  it('renders a script and a javascript link inert', () => {
    const text = '<script>window.hacked = 1</script> [x](javascript:alert(1)) <img src=x onerror=alert(1)>'
    const root = layer({ notes: [{ ...NOTE, text }] }).get(id('note-text-n1'))
    expect(root.find('script, img, a, [onerror]').exists()).toBe(false)
    expect(root.text()).toContain('<script>')
  })

  it('opens a link outside of the application without a reference to it', () => {
    const html = layer({ notes: [{ ...NOTE, text: '[OEA](https://example.org)' }] }).get(id('note-text-n1'))
    const link = html.get('a')
    expect(link.attributes('rel')).toBe('noopener noreferrer')
  })

  it('can be reached with Tab and has a name', () => {
    const note = layer().get(id('note-n1'))
    expect(note.attributes('tabindex')).toBe('0')
    expect(note.attributes('aria-label')).toContain('Check the **interface**')
  })

  it('gives readers no actions and no edit', async () => {
    const wrapper = layer({ editable: false })
    expect(wrapper.find(id('note-actions-n1')).exists()).toBe(false)
    await wrapper.get(id('note-n1')).trigger('dblclick')
    await wrapper.get(id('note-n1')).trigger('keydown', { key: 'Enter' })
    expect(wrapper.find(id('note-input-n1')).exists()).toBe(false)
    await wrapper.get(id('note-n1')).trigger('contextmenu')
    expect(wrapper.find(id('note-menu-n1')).exists()).toBe(false)
  })

  it('edits with a double click and sends the text with Ctrl+Enter', async () => {
    const wrapper = layer()
    await wrapper.get(id('note-n1')).trigger('dblclick')
    const input = wrapper.get(id('note-input-n1'))
    await input.setValue('Changed')
    await input.trigger('keydown', { key: 'Enter', ctrlKey: true })
    expect(wrapper.emitted('change')).toEqual([['n1', { text: 'Changed' }]])
    expect(wrapper.find(id('note-input-n1')).exists()).toBe(false)
  })

  it('starts editing with Enter and keeps Enter alone for a new line', async () => {
    const wrapper = layer()
    await wrapper.get(id('note-n1')).trigger('keydown', { key: 'Enter' })
    await nextTick()
    const input = wrapper.get(id('note-input-n1'))
    await input.trigger('keydown', { key: 'Enter' })
    expect(wrapper.emitted('change')).toBeUndefined()
    expect(wrapper.find(id('note-input-n1')).exists()).toBe(true)
  })

  it('cancels the edit with Escape and sends nothing', async () => {
    const wrapper = layer()
    await wrapper.get(id('note-n1')).trigger('dblclick')
    await wrapper.get(id('note-input-n1')).setValue('Changed')
    await wrapper.get(id('note-input-n1')).trigger('keydown', { key: 'Escape' })
    expect(wrapper.find(id('note-input-n1')).exists()).toBe(false)
    expect(wrapper.emitted('change')).toBeUndefined()
  })

  it.each([
    [1, true],
    [4000, true],
    [4001, false],
    [0, false],
  ])('a text of %i characters can be sent: %s, with a counter', async (length, sendable) => {
    const wrapper = layer()
    await wrapper.get(id('note-n1')).trigger('dblclick')
    await wrapper.get(id('note-input-n1')).setValue('a'.repeat(length))
    expect(wrapper.get(id('note-counter-n1')).text()).toBe(`${length} / 4000`)
    expect((wrapper.get(id('note-save-n1')).element as HTMLButtonElement).disabled).toBe(!sendable)
    await wrapper.get(id('note-input-n1')).trigger('keydown', { key: 'Enter', ctrlKey: true })
    expect(wrapper.emitted('change')?.length ?? 0).toBe(sendable ? 1 : 0)
  })

  it('counts code points: 4000 emoji can be sent', async () => {
    const wrapper = layer()
    await wrapper.get(id('note-n1')).trigger('dblclick')
    await wrapper.get(id('note-input-n1')).setValue('😀'.repeat(4000))
    expect(wrapper.get(id('note-counter-n1')).text()).toBe('4000 / 4000')
    expect((wrapper.get(id('note-save-n1')).element as HTMLButtonElement).disabled).toBe(false)
  })

  it('offers colour, export, link, unlink and removal in the menu and emits them', async () => {
    const wrapper = layer()
    await wrapper.get(id('note-actions-n1')).trigger('click')
    await wrapper.get(id('note-colour-n1-pink')).trigger('click')
    await wrapper.get(id('note-actions-n1')).trigger('click')
    await wrapper.get(id('note-export-n1')).trigger('click')
    await wrapper.get(id('note-actions-n1')).trigger('click')
    await wrapper.get(id('note-link-start-n1')).trigger('click')
    await wrapper.get(id('note-actions-n1')).trigger('click')
    await wrapper.get(id('note-unlink-n1-s1')).trigger('click')
    await wrapper.get(id('note-actions-n1')).trigger('click')
    await wrapper.get(id('note-remove-n1')).trigger('click')
    expect(wrapper.emitted('change')).toEqual([['n1', { color: 'pink' }], ['n1', { hiddenInExport: true }]])
    expect(wrapper.emitted('link-start')).toEqual([['n1']])
    expect(wrapper.emitted('unlink')).toEqual([['n1', 's1']])
    expect(wrapper.emitted('remove')).toEqual([['n1']])
  })

  it('does not send the colour a note has already', async () => {
    const wrapper = layer()
    await wrapper.get(id('note-actions-n1')).trigger('click')
    await wrapper.get(id('note-colour-n1-yellow')).trigger('click')
    expect(wrapper.emitted('change')).toBeUndefined()
  })

  it('cancels the link mode with Escape', async () => {
    const wrapper = layer({ linking: 'n1' })
    await wrapper.get(id('note-n1')).trigger('keydown', { key: 'Escape' })
    expect(wrapper.emitted('link-cancel')).toHaveLength(1)
  })

  it('marks a note that is hidden in exports', () => {
    expect(layer({ notes: [{ ...NOTE, hiddenInExport: true }] }).find(id('note-hidden-n1')).exists()).toBe(true)
  })

  it('draws no link to a shape that is not on the canvas', () => {
    expect(layer({ notes: [{ ...NOTE, links: ['gone'] }] }).find(id('note-link-n1-gone')).exists()).toBe(false)
  })
})
