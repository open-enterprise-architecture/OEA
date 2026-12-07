import { editorEvent, originOf, testUrl } from './bridge'

// The connection test of the Draw.io editor URL (design D9 of us-078-plantuml-drawio): the browser loads the editor, so the
// browser tests it. The editor is loaded in a hidden frame (sandboxed as the editor modal is) and the test waits for its
// `init` message, checked by origin and window as the bridge does. `unreachable` and `not-https` cannot be told apart in a
// browser and are not produced.

/** The time the editor has to send `init`, in milliseconds. */
export const DRAWIO_TEST_TIMEOUT_MS = 10_000

export type DrawioTestResult = { ok: true } | { ok: false; reason: 'timeout' | 'invalid-response' }

/** Loads the editor at `url` in a hidden frame and reports whether it says `init`. */
export function testDrawioEditor(url: string, timeoutMs = DRAWIO_TEST_TIMEOUT_MS): Promise<DrawioTestResult> {
  const origin = originOf(url)
  return new Promise((resolve) => {
    if (!origin) {
      resolve({ ok: false, reason: 'invalid-response' })
      return
    }
    const frame = document.createElement('iframe')
    frame.setAttribute('sandbox', 'allow-scripts allow-same-origin')
    frame.setAttribute('referrerpolicy', 'no-referrer')
    frame.setAttribute('aria-hidden', 'true')
    frame.tabIndex = -1
    frame.style.cssText = 'position:absolute;width:0;height:0;border:0;visibility:hidden'
    let timer: ReturnType<typeof setTimeout> | undefined
    const finish = (result: DrawioTestResult) => {
      clearTimeout(timer)
      window.removeEventListener('message', onMessage)
      frame.remove()
      resolve(result)
    }
    function onMessage(event: MessageEvent) {
      if (event.origin !== origin || event.source !== frame.contentWindow) return
      finish(editorEvent(event.data)?.event === 'init' ? { ok: true } : { ok: false, reason: 'invalid-response' })
    }
    window.addEventListener('message', onMessage)
    timer = setTimeout(() => finish({ ok: false, reason: 'timeout' }), timeoutMs)
    frame.src = testUrl(origin)
    document.body.append(frame)
  })
}
