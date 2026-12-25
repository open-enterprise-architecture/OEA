import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { BrowserItem } from '../../../shared/api/navigation'
import { measureWindow, setCollapsed } from '../../../shared/layout/panelLayout'
import { emitLive } from '../../../shared/live/live'
import type { LiveEvent } from '../../../shared/live/sse'
import { browser as browserState, clearBrowser, drag, loadBrowser, reloadHierarchy } from '../../../shared/state/navigation'
import { session } from '../../../shared/state/session'
import { BROWSER, BROWSER_ITEMS, DASHBOARD_LIST, HIERARCHY, ME_HIERARCHY_MANAGER, navigationApi, type TreeRequest } from '../../../test/navigation'
import { testRouter } from '../../../test/router'
import SolutionBrowser from './SolutionBrowser.vue'

// spec navigation/solution-browser "Explorer follows dashboards" (US-176, design D4 of us-176-dashboards-in-explorer): the browser
const TIMERS = ['setTimeout', 'clearTimeout', 'setInterval', 'clearInterval', 'Date'] as const
const mounted: VueWrapper[] = []
const DASHBOARDS = 'current-state:dashboards'

type Options = NonNullable<Parameters<typeof navigationApi>[0]>

/** The answers held back until `release()`; a request that matches is answered with what the fake knew when it was sent. */
let held: { match: (path: string, method: string) => boolean; gate: Promise<void> } | undefined
let release: () => void = () => undefined

function hold(match: (path: string, method: string) => boolean) {
  held = { match, gate: new Promise<void>((resolve) => (release = resolve)) }
}

function dashboards(count: number): BrowserItem[] {
  return Array.from({ length: count }, (_, index) => ({
    kind: 'dashboard' as const,
    id: `d2000000-0000-4000-8000-${String(index).padStart(12, '0')}`,
    name: `Board ${String(index).padStart(3, '0')}`,
    metatypeAbbreviation: null,
    entityId: null,
    solutionId: null,
    deltaType: null,
    notation: null,
    childCount: 0,
    structuringAid: false,
    version: 0,
  }))
}

function withDashboards(rows: BrowserItem[]): Pick<Options, 'browser' | 'browserItems'> {
  return {
    browser: { ...BROWSER, currentState: { ...BROWSER.currentState, dashboards: rows.length } },
    browserItems: { ...BROWSER_ITEMS, [DASHBOARDS]: rows },
  }
}

async function mountBrowser(options: Options = {}, around: (inner: typeof fetch) => typeof fetch = (inner) => inner) {
  const recorded: TreeRequest[] = []
  // the options object stays the one of the test, so that a test can change what the fake answers next
  options.recorded = recorded
  options.components ??= HIERARCHY
  const fake = navigationApi(options)
  const gated = ((input: RequestInfo | URL, init?: RequestInit) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://oea.test')
    const answered = fake(input, init)
    const gate = held?.match(url.pathname + url.search, init?.method ?? 'GET') ? held.gate : undefined
    return gate ? gate.then(() => answered) : answered
  }) as typeof fetch
  const fetchFn = around(gated)
  const router = testRouter()
  await router.push('/')
  const wrapper = mount(SolutionBrowser, { props: { fetchFn }, global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  return { wrapper, recorded, fetchFn }
}

const row = (key: string) => document.querySelector<HTMLElement>(`[data-node-key="${key}"]`)!

async function expand(key: string) {
  row(key).querySelector<HTMLButtonElement>('[data-testid="browser-toggle"]')!.click()
  await flushPromises()
}

async function expandDashboards() {
  await expand('current-state')
  await expand(DASHBOARDS)
}

const labelOf = (key: string) => row(key).querySelector('[data-testid="browser-label"]')!.textContent?.replace(/\s+/g, ' ').trim()
const namesOf = (key: string) => [...row(key).querySelectorAll('[data-testid="browser-item"] [data-testid="browser-item-link"]')].map((link) => link.textContent?.trim())
const topReads = (recorded: TreeRequest[]) => recorded.filter((request) => request.path === '/api/v1/views/browser').length
const pages = (recorded: TreeRequest[], category: string) =>
  recorded.filter((request) => request.path.startsWith('/api/v1/views/browser/items') && request.path.includes(`category=${category}`)).map((request) => /page=(\d+)/.exec(request.path)![1])

const hint = (overrides: Partial<Extract<LiveEvent, { type: 'changes' }>> = {}): LiveEvent => ({
  type: 'changes',
  entities: [],
  catalogs: [],
  dashboards: [DASHBOARD_LIST[0]!.id],
  solutions: [],
  all: false,
  ...overrides,
})

async function settle(ms = 400) {
  await vi.advanceTimersByTimeAsync(ms)
  await flushPromises()
}

beforeEach(() => {
  held = undefined
  clearBrowser()
  session.me = ME_HIERARCHY_MANAGER as never
  session.loaded = true
  measureWindow()
  setCollapsed('explorer', false)
  vi.useFakeTimers({ toFake: [...TIMERS] })
})

afterEach(() => {
  release()
  vi.useRealTimers()
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
  session.me = undefined
  session.loaded = false
  setCollapsed('explorer', false)
})

describe('SolutionBrowser follows dashboards', () => {
  describe('what concerns the browser', () => {
    it.each([
      ['a hint with a dashboard', hint()],
      ['a hint for everything', hint({ dashboards: [], all: true })],
      ['a change of access', { type: 'access_changed' } as LiveEvent],
      ['a lost stream', { type: 'resync' } as LiveEvent],
    ])('reads the top level again for %s', async (_name, event) => {
      const { recorded } = await mountBrowser()
      const before = topReads(recorded)
      emitLive(event)
      await settle()
      expect(topReads(recorded)).toBe(before + 1)
    })

    it.each([
      ['entities', hint({ dashboards: [], entities: [{ id: 1, metatypeId: 'm' }] })],
      ['catalogs', hint({ dashboards: [], catalogs: ['c0000000-0000-4000-8000-000000000001'] })],
      ['solutions', hint({ dashboards: [], solutions: ['d0000000-0000-4000-8000-000000000001'] })],
    ])('reads nothing for a hint that names only %s', async (_name, event) => {
      const { recorded } = await mountBrowser()
      const before = recorded.length
      emitLive(event)
      await settle(5000)
      expect(recorded.length).toBe(before)
    })
  })

  describe('what is read', () => {
    it('shows a dashboard that was shared meanwhile with the new count, and keeps the category expanded', async () => {
      const rows = dashboards(3)
      const options: Options = withDashboards(rows)
      const { recorded } = await mountBrowser(options)
      await expandDashboards()
      expect(labelOf(DASHBOARDS)).toBe('Dashboards (3)')
      const toggle = row(DASHBOARDS).querySelector<HTMLButtonElement>('[data-testid="browser-toggle"]')!
      toggle.focus()
      Object.assign(options, withDashboards(dashboards(4)))
      emitLive(hint())
      await settle()
      expect(labelOf(DASHBOARDS)).toBe('Dashboards (4)')
      expect(namesOf(DASHBOARDS)).toEqual(['Board 000', 'Board 001', 'Board 002', 'Board 003'])
      expect(row(DASHBOARDS).getAttribute('aria-expanded')).toBe('true')
      expect(row('current-state').getAttribute('aria-expanded')).toBe('true')
      expect(document.activeElement).toBe(toggle)
      expect(topReads(recorded)).toBe(2)
    })

    it('reads the loaded pages of Dashboards again, but not the other categories and not the pages that are not loaded', async () => {
      const options: Options = withDashboards(dashboards(120))
      const { recorded } = await mountBrowser(options)
      await expandDashboards()
      await expand('current-state:components')
      row(DASHBOARDS).querySelector<HTMLButtonElement>('[data-testid="browser-load-more"]')!.click()
      await flushPromises()
      expect(pages(recorded, 'dashboards')).toEqual(['0', '1'])
      expect(pages(recorded, 'components')).toEqual(['0'])
      emitLive(hint())
      await settle()
      expect(pages(recorded, 'dashboards')).toEqual(['0', '1', '0', '1'])
      expect(pages(recorded, 'components')).toEqual(['0'])
      expect(namesOf(DASHBOARDS)).toHaveLength(100)
    })

    it('reads no page of Dashboards while it was never expanded', async () => {
      const { recorded } = await mountBrowser(withDashboards(dashboards(3)))
      emitLive(hint())
      await settle()
      expect(topReads(recorded)).toBe(2)
      expect(pages(recorded, 'dashboards')).toEqual([])
    })

    it('shows what a deleted dashboard leaves: fewer dashboards, and the empty category greyed out', async () => {
      const options: Options = withDashboards(dashboards(1))
      await mountBrowser(options)
      await expandDashboards()
      Object.assign(options, withDashboards([]))
      emitLive(hint())
      await settle()
      expect(labelOf(DASHBOARDS)).toBe('Dashboards (0)')
      expect(row(DASHBOARDS).querySelector('[data-testid="browser-label"]')!.getAttribute('data-empty')).toBe('true')
      expect(namesOf(DASHBOARDS)).toEqual([])
    })

    it('sends the read in the background, so that it does not extend the idle timeout of the session', async () => {
      const marks: Array<string | null> = []
      await mountBrowser(withDashboards(dashboards(3)), (inner) => ((input, init) => {
        marks.push(new Headers(init?.headers).get('OEA-Background'))
        return inner(input, init)
      }) as typeof fetch)
      const initial = marks.length
      emitLive(hint())
      await settle()
      expect(marks.slice(0, initial).every((mark) => mark === null)).toBe(true)
      expect(marks.length).toBeGreaterThan(initial)
      expect(marks.slice(initial).every((mark) => mark === 'true')).toBe(true)
    })
  })

  describe('when the read waits', () => {
    /** `own`: the reads the closing step sends itself, besides the one read after the hint */
    async function afterwards(open: () => void | Promise<void>, close: () => void | Promise<void>, own = 0) {
      const { recorded } = await mountBrowser(withDashboards(dashboards(3)))
      await open()
      const before = topReads(recorded)
      emitLive(hint())
      await settle(5000)
      expect(topReads(recorded)).toBe(before)
      await close()
      await settle()
      expect(topReads(recorded)).toBe(before + 1 + own)
    }

    it('waits while a drag runs and reads once afterwards', async () => {
      await afterwards(
        () => {
          drag.item = BROWSER_ITEMS['current-state:components']![0]
        },
        () => {
          drag.item = undefined
        },
      )
    })

    it('waits while the dialog "Move to…" is open and reads once after it is closed', async () => {
      let dialog: VueWrapper | undefined
      await afterwards(
        async () => {
          await expand('current-state')
          await expand('current-state:components')
          const actions = document.querySelector<HTMLElement>('[data-item-id="9202"] [data-testid="browser-item-actions"]')!
          actions.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }))
          await flushPromises()
          await vi.waitFor(() => expect(document.querySelectorAll('[role="menuitem"]').length).toBeGreaterThan(0))
          ;[...document.querySelectorAll<HTMLElement>('[role="menuitem"]')].find((entry) => entry.textContent?.trim() === 'Move to…')!.click()
          await flushPromises()
          expect(document.querySelector('[data-testid="move-to-root"]')).not.toBeNull()
          dialog = mounted[0]
        },
        async () => {
          dialog!.findComponent({ name: 'MoveToDialog' }).vm.$emit('update:open', false)
          await flushPromises()
        },
      )
    })

    it('waits while a write of the explorer runs and reads once after its answer', async () => {
      await afterwards(
        async () => {
          await expand('current-state')
          await expand('current-state:components')
          hold((path, method) => method === 'PUT' && path.endsWith('/parent'))
          const source = document.querySelector<HTMLElement>('[data-item-id="9202"] [data-testid="browser-entity-row"]')!
          const target = document.querySelector<HTMLElement>('[data-item-id="9201"] [data-testid="browser-entity-row"]')!
          const event = (type: string) => {
            const made = new Event(type, { bubbles: true, cancelable: true })
            Object.defineProperty(made, 'dataTransfer', { value: { effectAllowed: '', dropEffect: '', setData: () => undefined, getData: () => '' } })
            return made
          }
          source.dispatchEvent(event('dragstart'))
          target.dispatchEvent(event('dragover'))
          target.dispatchEvent(event('drop'))
          source.dispatchEvent(event('dragend'))
          await flushPromises()
        },
        async () => {
          release()
          await flushPromises()
        },
        // the write reads the hierarchy again
        1,
      )
    })

    it('waits while "Load more" of Dashboards runs and reads once afterwards', async () => {
      const { recorded } = await mountBrowser(withDashboards(dashboards(120)))
      await expandDashboards()
      hold((path) => path.includes('category=dashboards') && path.includes('page=1'))
      row(DASHBOARDS).querySelector<HTMLButtonElement>('[data-testid="browser-load-more"]')!.click()
      await flushPromises()
      const before = topReads(recorded)
      emitLive(hint())
      await settle(5000)
      expect(topReads(recorded)).toBe(before)
      release()
      await flushPromises()
      await settle()
      expect(topReads(recorded)).toBe(before + 1)
      expect(namesOf(DASHBOARDS)).toHaveLength(100)
    })

    it('reads nothing while the explorer is collapsed, and once when it is expanded', async () => {
      const options: Options = withDashboards(dashboards(3))
      const { recorded } = await mountBrowser(options)
      await expandDashboards()
      setCollapsed('explorer', true)
      await flushPromises()
      const before = recorded.length
      Object.assign(options, withDashboards(dashboards(4)))
      emitLive(hint())
      await settle(5000)
      expect(recorded.length).toBe(before)
      setCollapsed('explorer', false)
      await settle()
      expect(topReads(recorded)).toBe(2)
      expect(labelOf(DASHBOARDS)).toBe('Dashboards (4)')
    })
  })

  describe('late answers', () => {
    it('drops an answer that a newer read of the top level overtook', async () => {
      const options: Options = withDashboards(dashboards(3))
      const { recorded, fetchFn } = await mountBrowser(options)
      hold((path) => path === '/api/v1/views/browser')
      emitLive(hint())
      await settle()
      // the held read was sent when there were 3 dashboards; the write of the hierarchy reads 5 and answers first
      Object.assign(options, withDashboards(dashboards(5)))
      held = undefined
      await reloadHierarchy(fetchFn)
      expect(browserState.view?.currentState.dashboards).toBe(5)
      release()
      await flushPromises()
      expect(browserState.view?.currentState.dashboards).toBe(5)
      expect(topReads(recorded)).toBeGreaterThanOrEqual(3)
    })

    it('ends the loading state of a reload that a write of the hierarchy overtook', async () => {
      const options: Options = withDashboards(dashboards(3))
      const { fetchFn } = await mountBrowser(options)
      hold((path) => path === '/api/v1/views/browser')
      const reload = loadBrowser(fetchFn, true)
      held = undefined
      Object.assign(options, withDashboards(dashboards(5)))
      await reloadHierarchy(fetchFn)
      release()
      await reload
      expect(browserState.view?.currentState.dashboards).toBe(5)
      expect(browserState.loading).toBe(false)
    })

    it('drops an answer that arrives after a logout, so that it never reaches the next person', async () => {
      await mountBrowser(withDashboards(dashboards(3)))
      hold((path) => path === '/api/v1/views/browser')
      emitLive(hint())
      await settle()
      clearBrowser()
      release()
      await flushPromises()
      expect(browserState.view).toBeUndefined()
      expect(browserState.loading).toBe(false)
    })

    it('does not leave a loading state when "Load more" is overtaken by a read after a hint', async () => {
      await mountBrowser(withDashboards(dashboards(120)))
      await expandDashboards()
      hold((path) => path.includes('category=dashboards') && path.includes('page=1'))
      row(DASHBOARDS).querySelector<HTMLButtonElement>('[data-testid="browser-load-more"]')!.click()
      await flushPromises()
      release()
      await flushPromises()
      expect(browserState.categories[DASHBOARDS]!.loading).toBe(false)
      expect(namesOf(DASHBOARDS)).toHaveLength(100)
      expect(row(DASHBOARDS).querySelector('[data-testid="browser-category-loading"]')).toBeNull()
    })
  })

  describe('failure', () => {
    it('keeps what is shown when the read fails and reads again later', async () => {
      const options: Options = withDashboards(dashboards(3))
      const { recorded } = await mountBrowser(options)
      await expandDashboards()
      options.failingBrowser = true
      emitLive(hint())
      await settle()
      expect(labelOf(DASHBOARDS)).toBe('Dashboards (3)')
      expect(namesOf(DASHBOARDS)).toHaveLength(3)
      expect(document.querySelector('[data-testid="browser-load-failed"]')).toBeNull()
      const failed = topReads(recorded)
      options.failingBrowser = false
      Object.assign(options, withDashboards(dashboards(4)))
      await settle(31_000)
      expect(topReads(recorded)).toBe(failed + 1)
      expect(labelOf(DASHBOARDS)).toBe('Dashboards (4)')
    })

    it('waits as long as a 429 asks', async () => {
      let limited = false
      const { recorded } = await mountBrowser(withDashboards(dashboards(3)), (inner) => ((input, init) => {
        const path = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://oea.test').pathname
        if (limited && path === '/api/v1/views/browser') {
          const headers = { 'Content-Type': 'application/problem+json', 'Retry-After': '90' }
          return Promise.resolve(new Response(JSON.stringify({ type: 'urn:oea:problem:too-many-requests', status: 429 }), { status: 429, headers }))
        }
        return inner(input, init)
      }) as typeof fetch)
      limited = true
      emitLive(hint())
      await settle()
      const asked = topReads(recorded)
      limited = false
      await settle(80_000)
      expect(topReads(recorded)).toBe(asked)
      await settle(20_000)
      expect(topReads(recorded)).toBe(asked + 1)
    })
  })
})
