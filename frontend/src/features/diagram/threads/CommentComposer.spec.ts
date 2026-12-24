import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import { PAGE_IN_VIEW } from '../../../shared/workspace/tabContext'
import { ref } from 'vue'
import { unsavedTab } from '../../../test/unsavedTab'
import CommentComposer from './CommentComposer.vue'

// design D6 of us-173-work-area-tabs: a comment that is written and not sent is an unsaved input of the tab; the list of mention
// suggestions closes when the page leaves the view (D7)
afterEach(() => {
  document.body.innerHTML = ''
})

function open(initialText?: string) {
  const tab = unsavedTab()
  const inView = ref(true)
  const wrapper = mount(CommentComposer, {
    props: { diagramId: 'd1', label: 'Comment', submitLabel: 'Send', testid: 'composer', ...(initialText !== undefined ? { initialText } : {}) },
    global: { plugins: [ui], provide: { ...tab.provide, [PAGE_IN_VIEW as symbol]: inView } },
    attachTo: document.body,
  })
  return { wrapper, tab, inView }
}

describe('CommentComposer in a tab', () => {
  it('is dirty after typing, clean when the text is removed again, and clean after the comment was sent (the composer leaves)', async () => {
    const { wrapper, tab } = open()
    expect(tab.dirty()).toBe(false)
    const area = wrapper.get('textarea')
    await area.setValue('A thought')
    expect(tab.dirty()).toBe(true)
    expect(tab.names()).toEqual(['Comment'])
    await area.setValue('')
    expect(tab.dirty()).toBe(false)
    await area.setValue('A thought')
    wrapper.unmount()
    await flushPromises()
    expect(tab.dirty()).toBe(false)
  })

  it('is clean for an edit that still has the stored text, and dirty when it differs', async () => {
    const { wrapper, tab } = open('Stored text')
    expect(tab.dirty()).toBe(false)
    await wrapper.get('textarea').setValue('Stored text, edited')
    expect(tab.dirty()).toBe(true)
    await wrapper.get('textarea').setValue('Stored text')
    expect(tab.dirty()).toBe(false)
  })
})
