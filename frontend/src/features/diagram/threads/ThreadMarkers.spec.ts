import ui from '@nuxt/ui/vue-plugin'
import { enableAutoUnmount, mount } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import { createI18n } from 'vue-i18n'
import en from '../../../i18n/en.json'
import ThreadMarkers from './ThreadMarkers.vue'
import type { ThreadSummary } from './threadApi'

// spec diagram/comment-threads "Markers" (US-165; design D7 of us-165-diagram-notes-and-threads)
enableAutoUnmount(afterEach)

const ANNA = { id: 7, name: 'Anna' }
const summary = (id: string, over: Partial<ThreadSummary> = {}): ThreadSummary => ({
  id,
  anchor: { kind: 'position', x: 10, y: 20 },
  detached: false,
  status: 'open',
  resolvedBy: null,
  resolvedAt: null,
  author: ANNA,
  firstCommentAt: '2026-12-18T10:00:00Z',
  commentCount: 1,
  createdAt: '2026-12-18T10:00:00Z',
  updatedAt: '2026-12-18T10:00:00Z',
  ...over,
})

function mountMarkers(threads: ThreadSummary[], place: (t: ThreadSummary) => { x: number; y: number } | undefined = () => undefined) {
  return mount(ThreadMarkers, { props: { threads, viewport: { x: 5, y: 7, zoom: 1 }, place }, global: { plugins: [ui, i18n()] } })
}

function i18n() {
  return createI18n({ legacy: false, locale: 'en', messages: { en } })
}

describe('ThreadMarkers', () => {
  it('shows one marker per thread with the number of comments and opens it on a click', async () => {
    const wrapper = mountMarkers([summary('a', { commentCount: 3 }), summary('b')])
    expect(wrapper.findAll('button')).toHaveLength(2)
    expect(wrapper.get('[data-testid="thread-marker-a"]').text()).toContain('3')
    await wrapper.get('[data-testid="thread-marker-b"]').trigger('click')
    expect(wrapper.emitted('open')).toEqual([['b']])
  })

  it('places a marker at the place of its element and falls back to the anchor', () => {
    const wrapper = mountMarkers([summary('a'), summary('b', { anchor: { kind: 'position', x: 100, y: 100 } })], (t) => (t.id === 'a' ? { x: 50, y: 60 } : undefined))
    const style = (id: string) => wrapper.get(`[data-testid="thread-marker-${id}"]`).attributes('style') ?? ''
    expect(style('a')).toMatch(/left: (\d+(\.\d+)?)px/)
    expect(style('a')).not.toEqual(style('b'))
  })

  it('marks a detached thread for assistive technology and with a dashed border', () => {
    const wrapper = mountMarkers([summary('a', { detached: true }), summary('b')])
    expect(wrapper.get('[data-testid="thread-marker-a"]').attributes('aria-label')).toContain('Detached')
    expect(wrapper.get('[data-testid="thread-marker-a"]').classes()).toContain('border-dashed')
    expect(wrapper.get('[data-testid="thread-marker-b"]').attributes('aria-label')).not.toContain('Detached')
    expect(wrapper.get('[data-testid="thread-marker-b"]').classes()).not.toContain('border-dashed')
  })
})
