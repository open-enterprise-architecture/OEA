import { editorEvent, originOf, pluginEvent, testUrl } from './bridge'

// The connection test of the Draw.io editor URL (design D9 of us-078-plantuml-drawio): the browser loads the editor, so the
// browser tests it. The editor is loaded in a hidden frame (sandboxed as the editor modal is) and the test waits for its
// `init` message, checked by origin and window as the bridge does. `unreachable` and `not-https` cannot be told apart in a
// browser and are not produced.

/** The time the editor has to send `init`, in milliseconds. */
export const DRAWIO_TEST_TIMEOUT_MS = 10_000

export type DrawioTestResult = { ok: true } | { ok: false; reason: 'timeout' | 'invalid-response' | 'plugin-missing' }

/**
 * Loads the editor at `url` in a hidden frame and reports whether it says `init`. With the entity search on, the editor
 * loads the OEA plugin as well, and the test also waits for the plugin to announce itself: `init` without it reports
 * `plugin-missing` (design D5 of us-077-drawio-entity-search).
 */
export function testDrawioEditor(url: string, entitySearch = false, timeoutMs = DRAWIO_TEST_TIMEOUT_MS): Promise<DrawioTestResult> {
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
    let initSeen = false
    let pluginSeen = false
    const finish = (result: DrawioTestResult) => {
      clearTimeout(timer)
      window.removeEventListener('message', onMessage)
      frame.remove()
      resolve(result)
    }
    function onMessage(event: MessageEvent) {
      if (event.origin !== origin || event.source !== frame.contentWindow) return
      if (entitySearch) {
        // the plugin announces itself before the editor says `init`; both have to be there by the end of the time
        if (pluginEvent(event.data)?.kind === 'ready') pluginSeen = true
        else if (editorEvent(event.data)?.event === 'init') initSeen = true
        else return finish({ ok: false, reason: 'invalid-response' })
        if (initSeen && pluginSeen) finish({ ok: true })
        return
      }
      finish(editorEvent(event.data)?.event === 'init' ? { ok: true } : { ok: false, reason: 'invalid-response' })
    }
    window.addEventListener('message', onMessage)
    timer = setTimeout(() => finish({ ok: false, reason: initSeen && !pluginSeen ? 'plugin-missing' : 'timeout' }), timeoutMs)
    frame.src = testUrl(origin, entitySearch ? window.location.origin : undefined)
    document.body.append(frame)
  })
}
