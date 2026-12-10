import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { DRAWIO_TEST_TIMEOUT_MS, testDrawioEditor } from './connectionTest'

// spec platform/diagram-rendering-settings "Connection tests" (design D9 of us-078-plantuml-drawio)
const ORIGIN = 'https://drawio.example.org'

function frame(): HTMLIFrameElement {
  return document.querySelector('iframe')!
}

function say(data: unknown, origin = ORIGIN, source: Window | null = frame().contentWindow) {
  window.dispatchEvent(new MessageEvent('message', { data, origin, source }))
}

beforeEach(() => {
  vi.useFakeTimers()
})

afterEach(() => {
  vi.useRealTimers()
  document.body.innerHTML = ''
})

describe('testDrawioEditor', () => {
  it('loads the editor in a hidden sandboxed frame', () => {
    void testDrawioEditor(ORIGIN)
    expect(frame().getAttribute('src')).toBe(`${ORIGIN}/?embed=1&proto=json&stealth=1&offline=1`)
    expect(frame().getAttribute('sandbox')).toBe('allow-scripts allow-same-origin')
    expect(frame().getAttribute('aria-hidden')).toBe('true')
  })

  it('succeeds with init at 9.9 s and removes the frame', async () => {
    const result = testDrawioEditor(ORIGIN)
    await vi.advanceTimersByTimeAsync(9_900)
    say('{"event":"init"}')
    await expect(result).resolves.toEqual({ ok: true })
    expect(document.querySelector('iframe')).toBeNull()
  })

  it('times out when nothing comes by 10 s', async () => {
    const result = testDrawioEditor(ORIGIN)
    await vi.advanceTimersByTimeAsync(DRAWIO_TEST_TIMEOUT_MS - 1)
    expect(document.querySelector('iframe')).not.toBeNull()
    await vi.advanceTimersByTimeAsync(1)
    await expect(result).resolves.toEqual({ ok: false, reason: 'timeout' })
    expect(document.querySelector('iframe')).toBeNull()
  })

  it.each(['<html>no editor</html>', '{"event":"configure"}', 'null'])('reports a message of the origin that is no init (%s)', async (data) => {
    const result = testDrawioEditor(ORIGIN)
    say(data)
    await expect(result).resolves.toEqual({ ok: false, reason: 'invalid-response' })
  })

  it('ignores a message of another origin or another window', async () => {
    const result = testDrawioEditor(ORIGIN)
    say('{"event":"init"}', 'https://evil.example.org')
    say('{"event":"init"}', ORIGIN, window)
    await vi.advanceTimersByTimeAsync(DRAWIO_TEST_TIMEOUT_MS)
    await expect(result).resolves.toEqual({ ok: false, reason: 'timeout' })
  })

  it('reports an URL that is no origin', async () => {
    await expect(testDrawioEditor('not a url')).resolves.toEqual({ ok: false, reason: 'invalid-response' })
  })

  describe('with the entity search on', () => {
    const ready = '{"event":"oea-entity-search-ready","protocol":1}'

    it('loads the plugin and no offline mode', () => {
      void testDrawioEditor(ORIGIN, true)
      const url = new URL(frame().getAttribute('src')!)
      expect(url.searchParams.get('p')).toBe('rnd')
      expect(url.searchParams.get('oeaOrigin')).toBe(window.location.origin)
      expect(url.searchParams.has('offline')).toBe(false)
    })

    it.each([
      ['ready before init', [ready, '{"event":"init"}']],
      ['init before ready', ['{"event":"init"}', ready]],
    ])('succeeds with %s', async (_name, messages) => {
      const result = testDrawioEditor(ORIGIN, true)
      messages.forEach((message) => say(message))
      await expect(result).resolves.toEqual({ ok: true })
      expect(document.querySelector('iframe')).toBeNull()
    })

    it('reports plugin-missing when init comes and the plugin does not announce itself by 10 s', async () => {
      const result = testDrawioEditor(ORIGIN, true)
      say('{"event":"init"}')
      await vi.advanceTimersByTimeAsync(DRAWIO_TEST_TIMEOUT_MS - 1)
      expect(document.querySelector('iframe')).not.toBeNull()
      await vi.advanceTimersByTimeAsync(1)
      await expect(result).resolves.toEqual({ ok: false, reason: 'plugin-missing' })
    })

    it('reports a timeout when nothing comes, and ready alone is no success', async () => {
      const result = testDrawioEditor(ORIGIN, true)
      say(ready)
      await vi.advanceTimersByTimeAsync(DRAWIO_TEST_TIMEOUT_MS)
      await expect(result).resolves.toEqual({ ok: false, reason: 'timeout' })
    })

    it('ignores messages of another origin or window and reports another message of the editor', async () => {
      const result = testDrawioEditor(ORIGIN, true)
      say(ready, 'https://evil.example.org')
      say(ready, ORIGIN, window)
      say('{"event":"init"}')
      await vi.advanceTimersByTimeAsync(DRAWIO_TEST_TIMEOUT_MS)
      await expect(result).resolves.toEqual({ ok: false, reason: 'plugin-missing' })
      const other = testDrawioEditor(ORIGIN, true)
      say('<html>no editor</html>')
      await expect(other).resolves.toEqual({ ok: false, reason: 'invalid-response' })
    })
  })
})
