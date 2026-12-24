import ui from '@nuxt/ui/vue-plugin'
import { useToast } from '@nuxt/ui/composables/useToast'
import type { Editor } from '@tiptap/core'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, ref } from 'vue'
import { session } from '../../../shared/state/session'
import { setLanguage } from '../../../i18n'
import { PAGE_IN_VIEW } from '../../../shared/workspace/tabContext'
import { testRouter } from '../../../test/router'
import type { RecordedRequest } from '../../../test/fetch'
import { resetCapabilities } from '../state/rendering/capabilities'
import ChapterEditor from './ChapterEditor.vue'

// spec platform/spell-checking "Spell checking in the chapter editor" and "Spell checking preferences" (design D6 to D8 of
// us-082-spell-checking): the suggestions, the toolbar button and menu, the language, the saving and the indicator
const mounted: VueWrapper[] = []

const ME = {
  principal: { principalType: 'person' as const, id: 1, displayName: 'Michael' },
  mfaSatisfied: true,
  spellChecking: { enabled: true, styleHints: true, language: null as string | null },
  roles: [],
  permissions: [{ permission: 'entity:write', grantedBy: [] }],
  csrfToken: 'csrf-1',
}

interface Api {
  fetch: typeof fetch
  recorded: RecordedRequest[]
  checks: () => { text: string; language: string }[]
  preferences: () => unknown[]
}

/** The backend of the editor: the capabilities, the check (every "Fehlr" is a spelling match) and the preferences. */
function api(options: { spellChecking?: boolean; checkStatus?: number; saveStatus?: number; match?: object } = {}): Api {
  const recorded: RecordedRequest[] = []
  const json = (body: unknown, status = 200) => new Response(status === 204 ? null : JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
  const handler = async (input: RequestInfo | URL, init?: RequestInit) => {
    const path = typeof input === 'string' ? input : input instanceof URL ? input.pathname : input.url
    recorded.push({ path, init })
    if (path === '/api/v1/rendering/capabilities') return json({ plantuml: false, drawioEditorUrl: null, drawioEntitySearch: false, spellChecking: options.spellChecking ?? true })
    if (path === '/api/v1/documentation/spell-check') {
      if (options.checkStatus) return json({ type: 'urn:oea:problem:spell-checking-failed', title: 'x', status: options.checkStatus }, options.checkStatus)
      const body = JSON.parse(String(init!.body)) as { text: string }
      const matches = [...body.text.matchAll(/Fehlr|stilvoll/g)].map((found) => ({
        offset: found.index,
        length: found[0].length,
        category: found[0] === 'stilvoll' ? 'style' : 'spelling',
        message: 'Möglicher Tippfehler',
        suggestions: ['Fehler'],
        ...options.match,
      }))
      return json({ matches })
    }
    if (path === '/api/v1/me/preferences/spell-checking') return json(null, options.saveStatus ?? 204)
    return json({ type: 'urn:oea:problem:not-found', title: 'x', status: 404 }, 404)
  }
  const sent = (path: string) => recorded.filter((request) => request.path === path).map((request) => JSON.parse(String(request.init?.body ?? 'null')))
  return {
    fetch: handler as typeof fetch,
    recorded,
    checks: () => sent('/api/v1/documentation/spell-check'),
    preferences: () => sent('/api/v1/me/preferences/spell-checking'),
  }
}

async function mountEditor(backend: Api, initial = 'Das ist ein Fehlr hier', editable = true) {
  const inView = ref(true)
  const content = ref(initial)
  const router = testRouter()
  await router.push('/')
  const Host = defineComponent({
    setup: () => () => h(ChapterEditor, { modelValue: content.value, 'onUpdate:modelValue': (value: string) => (content.value = value), editable, fetchFn: backend.fetch }),
  })
  const wrapper = mount(Host, { global: { plugins: [ui, router], provide: { [PAGE_IN_VIEW as symbol]: inView } }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  await vi.advanceTimersByTimeAsync(600)
  await flushPromises()
  const editor = () => (wrapper.findComponent(ChapterEditor).vm as unknown as { editor: () => Editor }).editor()
  return { wrapper, content, editor, inView }
}

const testId = (id: string) => document.querySelector<HTMLElement>(`[data-testid="${id}"]`)
const root = () => document.querySelector<HTMLElement>('.ProseMirror')!
const underlined = (category?: string) => [...document.querySelectorAll(`.oea-spell${category ? `-${category}` : ''}`)].map((element) => element.textContent)
const settle = async (ms = 600) => {
  await flushPromises()
  await vi.advanceTimersByTimeAsync(ms)
  await flushPromises()
}

/** Opens the popover of the first underline as a click does. */
async function openPopover(_editor: () => Editor) {
  document.querySelector<HTMLElement>('.oea-spell')!.click()
  await flushPromises()
}

// the toasts live in a state shared by every `useToast()` of a component tree: a probe component gives the test access
let toasts: ReturnType<typeof useToast>
const Probe = defineComponent({
  setup() {
    toasts = useToast()
    return () => null
  },
})

beforeEach(() => {
  vi.useFakeTimers()
  resetCapabilities()
  setLanguage('en')
  session.me = JSON.parse(JSON.stringify(ME))
  mounted.push(mount(Probe, { global: { plugins: [ui] } }))
  toasts.clear()
})

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
  session.me = undefined
  vi.useRealTimers()
})

describe('the spell checking of the chapter editor', () => {
  it('sets spellcheck and lang on the root and underlines what the server finds', async () => {
    await mountEditor(api())
    expect(root().getAttribute('spellcheck')).toBe('true')
    expect(root().getAttribute('lang')).toBe('en-US')
    expect(underlined('spelling')).toEqual(['Fehlr'])
  })

  it('keeps the browser check and sends nothing without LanguageTool (spellChecking false)', async () => {
    const backend = api({ spellChecking: false })
    await mountEditor(backend)
    expect(root().getAttribute('spellcheck')).toBe('true')
    expect(backend.checks()).toEqual([])
    expect(underlined()).toEqual([])
  })

  it('sends nothing from a read-only editor', async () => {
    const backend = api()
    await mountEditor(backend, 'Das ist ein Fehlr hier', false)
    expect(backend.checks()).toEqual([])
    expect(root().getAttribute('contenteditable')).toBe('false')
  })

  it('sends nothing in the preview and checks again when editing resumes', async () => {
    const backend = api()
    await mountEditor(backend)
    expect(backend.checks()).toHaveLength(1)
    testId('editor-preview-toggle')!.click()
    await settle()
    expect(backend.checks()).toHaveLength(1)
    expect(testId('spell-toggle')).toBeNull()
  })

  // spec platform/work-area-tabs (US-173, design D7): the popover lies in the body, not in the page
  it('closes the popover when the page leaves the view, and it stays closed when the page is shown again', async () => {
    const { editor, inView } = await mountEditor(api())
    await openPopover(editor)
    expect(testId('spell-suggestion')).not.toBeNull()
    inView.value = false
    await flushPromises()
    expect(testId('spell-suggestion')).toBeNull()
    inView.value = true
    await flushPromises()
    expect(testId('spell-suggestion')).toBeNull()
  })

  it('opens the popover at a click and shows the category and the message as text', async () => {
    const { editor } = await mountEditor(api({ match: { message: '<img src=x onerror=alert(1)>', suggestions: ['<b>Fehler</b>'] } }))
    await openPopover(editor)
    expect(testId('spell-category')!.textContent).toBe('Spelling')
    expect(testId('spell-message')!.textContent).toBe('<img src=x onerror=alert(1)>')
    expect(testId('spell-message')!.querySelector('img')).toBeNull()
    expect(testId('spell-suggestion')!.textContent).toBe('<b>Fehler</b>')
    expect(testId('spell-suggestion')!.querySelector('b')).toBeNull()
  })

  it('opens the popover with Mod-. at the caret', async () => {
    const { editor } = await mountEditor(api())
    editor().commands.setTextSelection(editor().state.doc.textContent.indexOf('Fehlr') + 3)
    root().dispatchEvent(new KeyboardEvent('keydown', { key: '.', ctrlKey: true, bubbles: true, cancelable: true }))
    await flushPromises()
    expect(testId('spell-popover')).not.toBeNull()
    editor().commands.setTextSelection(2)
    expect(testId('spell-popover')).not.toBeNull()
  })

  it('replaces the text with a suggestion in one step, which one undo reverts', async () => {
    const { editor, content } = await mountEditor(api())
    await openPopover(editor)
    testId('spell-suggestion')!.click()
    await flushPromises()
    expect(content.value).toBe('Das ist ein Fehler hier')
    expect(testId('spell-popover')).toBeNull()
    expect(underlined()).toEqual([])
    editor().commands.undo()
    await flushPromises()
    expect(content.value).toBe('Das ist ein Fehlr hier')
  })

  it('applies no suggestion when the text changed meanwhile', async () => {
    const { editor, content } = await mountEditor(api())
    await openPopover(editor)
    const from = editor().state.doc.textContent.indexOf('Fehlr') + 1
    editor().view.dispatch(editor().state.tr.insertText('Fehlt', from, from + 5))
    testId('spell-suggestion')?.click()
    await flushPromises()
    expect(content.value).toBe('Das ist ein Fehlt hier')
  })

  it('drops the underline for "Ignore"', async () => {
    const { editor } = await mountEditor(api())
    await openPopover(editor)
    testId('spell-ignore')!.click()
    await flushPromises()
    expect(underlined()).toEqual([])
    expect(testId('spell-popover')).toBeNull()
  })

  it('closes with Escape and returns the focus to the editor', async () => {
    const { editor } = await mountEditor(api())
    await openPopover(editor)
    await vi.advanceTimersByTimeAsync(10)
    // jsdom cannot focus an editable element: the call is what is checked
    const focus = vi.spyOn(root(), 'focus')
    testId('spell-popover')!.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true }))
    await settle(50)
    expect(testId('spell-popover')).toBeNull()
    expect(focus).toHaveBeenCalled()
  })

  it('shows no error and only the indicator when the server is unreachable (502)', async () => {
    const { editor } = await mountEditor(api({ checkStatus: 502 }))
    expect(testId('spell-unavailable')).not.toBeNull()
    expect(testId('spell-unavailable')!.getAttribute('aria-label')).toBe('Extended spell checking is unavailable')
    expect(root().getAttribute('spellcheck')).toBe('true')
    expect(document.querySelector('[role="alert"]')).toBeNull()
    expect(editor().isEditable).toBe(true)
  })

  it('shows no indicator while the server answers', async () => {
    await mountEditor(api())
    expect(testId('spell-unavailable')).toBeNull()
  })
})

describe('the preferences of the toolbar', () => {
  it('switches the check off and on: aria-pressed, spellcheck, no request and no underline', async () => {
    const backend = api()
    await mountEditor(backend)
    expect(testId('spell-toggle')!.getAttribute('aria-pressed')).toBe('true')
    testId('spell-toggle')!.click()
    await settle()
    expect(testId('spell-toggle')!.getAttribute('aria-pressed')).toBe('false')
    expect(root().getAttribute('spellcheck')).toBe('false')
    expect(underlined()).toEqual([])
    expect(backend.preferences()).toEqual([{ enabled: false, styleHints: true, language: null }])
    const checks = backend.checks().length
    await settle(2000)
    expect(backend.checks()).toHaveLength(checks)
    testId('spell-toggle')!.click()
    await settle()
    expect(testId('spell-toggle')!.getAttribute('aria-pressed')).toBe('true')
    expect(root().getAttribute('spellcheck')).toBe('true')
    expect(underlined()).toEqual(['Fehlr'])
    expect(backend.preferences().at(-1)).toEqual({ enabled: true, styleHints: true, language: null })
  })

  it('starts switched off for a person who switched it off before', async () => {
    session.me = { ...JSON.parse(JSON.stringify(ME)), spellChecking: { enabled: false, styleHints: true, language: null } }
    const backend = api()
    await mountEditor(backend)
    expect(root().getAttribute('spellcheck')).toBe('false')
    expect(testId('spell-toggle')!.getAttribute('aria-pressed')).toBe('false')
    expect(backend.checks()).toEqual([])
  })

  it('hides the style hints and keeps spelling and grammar', async () => {
    const backend = api()
    await mountEditor(backend, 'Fehlr und stilvoll')
    expect(underlined('style')).toEqual(['stilvoll'])
    session.me!.spellChecking.styleHints = false
    await settle()
    expect(underlined('style')).toEqual([])
    expect(underlined('spelling')).toEqual(['Fehlr'])
  })

  it('sends the language override de-CH and sets lang', async () => {
    session.me!.spellChecking.language = 'de-CH'
    const backend = api()
    await mountEditor(backend)
    expect(backend.checks()[0]).toEqual({ text: 'Das ist ein Fehlr hier', language: 'de-CH' })
    expect(root().getAttribute('lang')).toBe('de-CH')
  })

  it('chooses a language in the menu: the check is sent again with it and the choice is saved', async () => {
    const backend = api()
    await mountEditor(backend)
    testId('spell-menu')!.click()
    await settle(50)
    const item = [...document.querySelectorAll<HTMLElement>('[role="menuitemcheckbox"]')].find((entry) => entry.textContent?.includes('German (Switzerland)'))
    expect(item).toBeDefined()
    item!.click()
    await settle()
    expect(backend.preferences()).toEqual([{ enabled: true, styleHints: true, language: 'de-CH' }])
    expect(backend.checks().at(-1)).toEqual({ text: 'Das ist ein Fehlr hier', language: 'de-CH' })
    expect(root().getAttribute('lang')).toBe('de-CH')
  })

  it.each([
    ['en', 'en-US'],
    ['de', 'de-DE'],
    ['fr', 'fr'],
    ['it', 'it'],
  ])('follows the user interface language %s with the check language %s', async (uiLanguage, language) => {
    session.me!.uiLanguage = uiLanguage as 'en'
    const backend = api()
    await mountEditor(backend)
    expect(backend.checks()[0]!.language).toBe(language)
    expect(root().getAttribute('lang')).toBe(language)
  })

  it('without a chosen interface language, the language of the browser decides, else English', async () => {
    const languages = vi.spyOn(globalThis.navigator, 'languages', 'get')
    languages.mockReturnValue(['de-AT', 'en'])
    const german = api()
    await mountEditor(german)
    expect(german.checks()[0]!.language).toBe('de-DE')
    mounted.splice(0).forEach((wrapper) => wrapper.unmount())
    resetCapabilities()
    languages.mockReturnValue(['ja', 'zh'])
    const other = api()
    await mountEditor(other)
    expect(other.checks()[0]!.language).toBe('en-US')
    languages.mockRestore()
  })

  it('saves nothing for the system admin account but applies the change for the session', async () => {
    session.me = { ...JSON.parse(JSON.stringify(ME)), principal: { principalType: 'system-admin-account', displayName: 'admin' } }
    const backend = api()
    await mountEditor(backend)
    testId('spell-toggle')!.click()
    await settle()
    expect(backend.preferences()).toEqual([])
    expect(testId('spell-toggle')!.getAttribute('aria-pressed')).toBe('false')
    expect(toasts.toasts.value).toHaveLength(0)
  })

  it('shows the error toast for a failed save and keeps the change for the session', async () => {
    const backend = api({ saveStatus: 500 })
    await mountEditor(backend)
    testId('spell-toggle')!.click()
    await settle()
    expect(toasts.toasts.value.map((toast) => toast.title)).toEqual(['The spell checking setting could not be saved. It applies until you reload the page.'])
    expect(testId('spell-toggle')!.getAttribute('aria-pressed')).toBe('false')
    expect(root().getAttribute('spellcheck')).toBe('false')
  })
})
