import { mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, nextTick, provide, ref } from 'vue'
import { useIds } from './ids'
import { usePageTitle } from './pageTitle'
import { REFRESH_MIN_MS, useRefreshWhenShown } from './refresh'
import { PAGE_IN_VIEW, TAB_CONTEXT, type UnsavedHandle } from './tabContext'
import { announceLoggedOut, confirmInputsLost, onLoggedOut, setInputsConfirmer, useUnsavedInputs } from './unsaved'

// design D6, D7 and D8 of us-173-work-area-tabs: the pieces the pages use

function inTab<T>(setup: () => T, shown = ref(true), context: Partial<{ handles: UnsavedHandle[]; titles: string[] }> = {}) {
  const result = {} as { value: T }
  const Child = defineComponent({
    setup() {
      result.value = setup()
      return () => h('div')
    },
  })
  const Parent = defineComponent({
    setup() {
      provide(PAGE_IN_VIEW, shown)
      provide(TAB_CONTEXT, {
        register: (handle) => (context.handles?.push(handle), () => context.handles?.splice(context.handles.indexOf(handle), 1)),
        setTitle: (title) => context.titles?.push(title),
      })
      return () => h(Child)
    },
  })
  const wrapper = mount(Parent)
  return { wrapper, result: result.value }
}

describe('useRefreshWhenShown (D8)', () => {
  let clock = 0
  beforeEach(() => {
    clock = 10_000
  })
  const now = () => clock

  it('reads once when the page comes into view again, and not while it stays in view', async () => {
    const read = vi.fn(async () => undefined)
    const shown = ref(true)
    inTab(() => useRefreshWhenShown(read, { now }), shown)
    shown.value = false
    await nextTick()
    expect(read).not.toHaveBeenCalled()
    clock += 5000
    shown.value = true
    await nextTick()
    expect(read).toHaveBeenCalledTimes(1)
  })

  it.each([
    [REFRESH_MIN_MS - 1, 0],
    [REFRESH_MIN_MS, 1],
  ])('reads again at %d ms after the last read: %d read(s)', async (wait, reads) => {
    const read = vi.fn(async () => undefined)
    const shown = ref(true)
    inTab(() => useRefreshWhenShown(read, { now }), shown)
    shown.value = false
    await nextTick()
    clock += wait
    shown.value = true
    await nextTick()
    expect(read).toHaveBeenCalledTimes(reads)
  })

  describe('shown again within the 2 s', () => {
    beforeEach(() => vi.useFakeTimers())
    afterEach(() => vi.useRealTimers())

    async function returnAfter(ms: number) {
      const read = vi.fn(async () => undefined)
      const shown = ref(true)
      const { wrapper } = inTab(() => useRefreshWhenShown(read), shown)
      shown.value = false
      await nextTick()
      vi.advanceTimersByTime(ms)
      shown.value = true
      await nextTick()
      expect(read).not.toHaveBeenCalled()
      return { read, shown, wrapper }
    }

    it('reads once when the 2 s are over: a list shows what was created right before', async () => {
      const { read } = await returnAfter(500)
      await vi.advanceTimersByTimeAsync(REFRESH_MIN_MS - 501)
      expect(read).not.toHaveBeenCalled()
      await vi.advanceTimersByTimeAsync(1)
      expect(read).toHaveBeenCalledTimes(1)
      await vi.advanceTimersByTimeAsync(10 * REFRESH_MIN_MS)
      expect(read).toHaveBeenCalledTimes(1)
    })

    it('does not read out of view or after the unmount, and reads when shown the next time', async () => {
      const first = await returnAfter(500)
      first.shown.value = false
      await nextTick()
      await vi.advanceTimersByTimeAsync(2 * REFRESH_MIN_MS)
      expect(first.read).not.toHaveBeenCalled()
      first.shown.value = true
      await nextTick()
      expect(first.read).toHaveBeenCalledTimes(1)
      const second = await returnAfter(500)
      second.wrapper.unmount()
      await vi.advanceTimersByTimeAsync(2 * REFRESH_MIN_MS)
      expect(second.read).not.toHaveBeenCalled()
    })
  })

  it('waits for an open dialog, an open form or an unsaved input, and reads when it ends', async () => {
    const read = vi.fn(async () => undefined)
    const shown = ref(true)
    const busy = ref(true)
    inTab(() => useRefreshWhenShown(read, { now, busy: () => busy.value }), shown)
    shown.value = false
    await nextTick()
    clock += 10_000
    shown.value = true
    await nextTick()
    expect(read).not.toHaveBeenCalled()
    busy.value = false
    await nextTick()
    expect(read).toHaveBeenCalledTimes(1)
  })

  it('tells the page that the answer is no longer current: busy meanwhile, a newer read, unmounted', async () => {
    const answers: Array<() => void> = []
    const seen: boolean[] = []
    const read = vi.fn(async (current: () => boolean) => {
      await new Promise<void>((resolve) => answers.push(resolve))
      seen.push(current())
    })
    const shown = ref(true)
    const busy = ref(false)
    inTab(() => useRefreshWhenShown(read, { now, busy: () => busy.value }), shown)
    shown.value = false
    await nextTick()
    clock += 5000
    shown.value = true
    await nextTick()
    // the person starts an input while the read runs: its answer is dropped ...
    busy.value = true
    answers.shift()!()
    await vi.waitFor(() => expect(seen).toEqual([false]))
    // ... and read again when the page is free
    busy.value = false
    await nextTick()
    expect(read).toHaveBeenCalledTimes(2)
    answers.shift()!()
    await vi.waitFor(() => expect(seen).toEqual([false, true]))
  })

  it('drops the answer of a read when the page was unmounted meanwhile', async () => {
    const answers: Array<() => void> = []
    const seen: boolean[] = []
    const read = vi.fn(async (current: () => boolean) => {
      await new Promise<void>((resolve) => answers.push(resolve))
      seen.push(current())
    })
    const shown = ref(true)
    const { wrapper } = inTab(() => useRefreshWhenShown(read, { now }), shown)
    shown.value = false
    await nextTick()
    clock += 5000
    shown.value = true
    await nextTick()
    wrapper.unmount()
    answers.shift()!()
    await vi.waitFor(() => expect(seen).toEqual([false]))
  })

  it('keeps going after a failed read', async () => {
    const read = vi.fn(async () => {
      throw new Error('down')
    })
    const shown = ref(true)
    inTab(() => useRefreshWhenShown(read, { now }), shown)
    for (let at = 0; at < 2; at++) {
      shown.value = false
      await nextTick()
      clock += 5000
      shown.value = true
      await nextTick()
      await Promise.resolve()
    }
    expect(read).toHaveBeenCalledTimes(2)
  })

  it('is not marked as a background read: it uses no background fetch header', async () => {
    const source = await import('./refresh?raw')
    expect(String(source.default)).not.toContain('backgroundFetch')
  })
})

describe('useUnsavedInputs and usePageTitle', () => {
  it('registers with the tab until the page unmounts, and does nothing outside a tab', () => {
    const handles: UnsavedHandle[] = []
    const handle = { dirty: () => true, names: () => ['x'] }
    const { wrapper } = inTab(() => useUnsavedInputs(handle), ref(true), { handles })
    expect(handles).toEqual([handle])
    wrapper.unmount()
    expect(handles).toEqual([])
    expect(() => mount(defineComponent({ setup: () => (useUnsavedInputs(handle), () => h('div')) }))).not.toThrow()
  })

  it('names the tab, and keeps the former title for an empty name', async () => {
    const titles: string[] = []
    const name = ref<string | undefined>(undefined)
    inTab(() => usePageTitle(() => name.value), ref(true), { titles })
    expect(titles).toEqual([])
    name.value = 'SAP ERP'
    await nextTick()
    name.value = ''
    await nextTick()
    expect(titles).toEqual(['SAP ERP'])
  })
})

describe('confirmInputsLost and the logout hook', () => {
  afterEach(() => setInputsConfirmer(undefined))

  it('goes ahead without a question when nothing asks, and follows the answer of the work area', async () => {
    await expect(confirmInputsLost()).resolves.toBe(true)
    setInputsConfirmer(async () => false)
    await expect(confirmInputsLost()).resolves.toBe(false)
  })

  it('calls the callbacks of a logout until they are removed', () => {
    const callback = vi.fn()
    const off = onLoggedOut(callback)
    announceLoggedOut()
    expect(callback).toHaveBeenCalledTimes(1)
    off()
    announceLoggedOut()
    expect(callback).toHaveBeenCalledTimes(1)
  })
})

describe('useIds (D7)', () => {
  it('gives two instances of a page in one document different IDs for the same name', () => {
    const ids: Record<string, string>[] = []
    const Page = defineComponent({ setup: () => (ids.push(useIds(['title'])), () => h('div')) })
    mount(defineComponent({ render: () => h('div', [h(Page), h(Page)]) }))
    expect(ids).toHaveLength(2)
    expect(ids[0]!.title).not.toBe(ids[1]!.title)
    expect(ids[0]!.title).toMatch(/-title$/)
  })
})
