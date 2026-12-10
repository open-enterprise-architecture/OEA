import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, ref } from 'vue'
import { setLanguage } from '../../../i18n'
import { session } from '../../../shared/state/session'
import type { RecordedRequest } from '../../../test/fetch'
import { renderingApi, renderingProblem, stubSpellMatches, type RenderingApiOptions } from '../../../test/rendering'
import { resetCapabilities } from '../state/rendering/capabilities'
import SpellTextarea from './SpellTextarea.vue'

// spec platform/spell-checking "Spell checking in text fields" (design D1, D4 and D6 of us-082-spell-checking-text-fields)
const mounted: VueWrapper[] = []

const ME = {
  principal: { principalType: 'person' as const, id: 1, displayName: 'Michael' },
  mfaSatisfied: true,
  spellChecking: { enabled: true, styleHints: true, language: null as string | null },
  roles: [],
  permissions: [{ permission: 'entity:write', grantedBy: [] }],
  csrfToken: 'csrf-1',
}

const checks = (recorded: RecordedRequest[]) => recorded.filter((request) => request.path === '/api/v1/documentation/spell-check').map((request) => JSON.parse(String(request.init?.body)) as { text: string; language: string })

interface Options extends RenderingApiOptions {
  value?: string
  maxlength?: number
  disabled?: boolean
}

async function mountField(options: Options = {}) {
  const recorded: RecordedRequest[] = []
  const fetchFn = renderingApi({ spellChecking: true, ...options, recorded })
  const value = ref(options.value ?? 'Das ist ein Fehlr hier')
  const updates: string[] = []
  const Host = defineComponent({
    setup: () => () =>
      h(SpellTextarea, {
        modelValue: value.value,
        'onUpdate:modelValue': (next: string | undefined) => {
          updates.push(next ?? '')
          value.value = next ?? ''
        },
        fetchFn,
        maxlength: options.maxlength,
        disabled: options.disabled,
        rows: 2,
        'data-testid': 'field',
      }),
  })
  const wrapper = mount(Host, { global: { plugins: [ui] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  return { wrapper, value, updates, recorded }
}

const field = () => document.querySelector<HTMLTextAreaElement>('textarea')!
const settle = async (ms = 600) => {
  await flushPromises()
  await vi.advanceTimersByTimeAsync(ms)
  await flushPromises()
}
const underlined = (category?: string) => [...document.querySelectorAll(`[data-testid="spell-mirror"] .oea-spell${category ? `-${category}` : ''}`)].map((element) => element.textContent)
const testId = (id: string) => document.querySelector<HTMLElement>(`[data-testid="${id}"]`)

/** Puts the caret at an index of the text, as a click does, and clicks. */
function clickAt(index: number) {
  field().focus()
  field().setSelectionRange(index, index)
  field().click()
}

beforeEach(() => {
  vi.useFakeTimers()
  resetCapabilities()
  setLanguage('en')
  session.me = JSON.parse(JSON.stringify(ME))
})

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
  session.me = undefined
  vi.useRealTimers()
})

describe('the idle pause and the underlines', () => {
  it('sends nothing after 499 ms and one request after 500 ms', async () => {
    const { recorded } = await mountField()
    await vi.advanceTimersByTimeAsync(499)
    expect(checks(recorded)).toEqual([])
    await vi.advanceTimersByTimeAsync(1)
    await flushPromises()
    expect(checks(recorded)).toEqual([{ text: 'Das ist ein Fehlr hier', language: 'en-US' }])
  })

  it('underlines by category at the right offsets, also after umlauts and an emoji', async () => {
    await mountField({ value: 'Äpfel \u{1F600} Fehlr, gehen und stilvoll' })
    await settle()
    expect(underlined('spelling')).toEqual(['Fehlr'])
    expect(underlined('grammar')).toEqual(['gehen'])
    expect(underlined('style')).toEqual(['stilvoll'])
  })

  it('checks the changed text 500 ms after the last input and drops the underline meanwhile', async () => {
    const { recorded } = await mountField()
    await settle()
    expect(underlined()).toEqual(['Fehlr'])
    field().value = 'Das ist ein Fehlr hier Fehlr'
    field().dispatchEvent(new Event('input', { bubbles: true }))
    await vi.advanceTimersByTimeAsync(499)
    expect(checks(recorded)).toHaveLength(1)
    expect(underlined()).toEqual([])
    await settle(1)
    expect(checks(recorded)).toHaveLength(2)
    expect(underlined()).toEqual(['Fehlr', 'Fehlr'])
  })

  it.each([
    ['empty', ''],
    ['whitespace only', ' \n\t '],
  ])('sends nothing for a text that is %s, and one character is sent', async (_name, value) => {
    const { recorded } = await mountField({ value })
    await settle()
    expect(checks(recorded)).toEqual([])
    field().value = 'a'
    field().dispatchEvent(new Event('input', { bubbles: true }))
    await settle()
    expect(checks(recorded)).toEqual([{ text: 'a', language: 'en-US' }])
  })

  it('drops a match that ends beyond the text', async () => {
    await mountField({ spellCheck: () => new Response(JSON.stringify({ matches: [{ offset: 20, length: 10, category: 'spelling', message: 'm', suggestions: [] }] }), { status: 200, headers: { 'Content-Type': 'application/json' } }) })
    await settle()
    expect(underlined()).toEqual([])
  })

  it('hides style matches without style hints and keeps spelling and grammar', async () => {
    session.me!.spellChecking.styleHints = false
    await mountField({ value: 'Fehlr gehen stilvoll' })
    await settle()
    expect(underlined('style')).toEqual([])
    expect(underlined()).toEqual(['Fehlr', 'gehen'])
  })
})

describe('when nothing is sent', () => {
  it.each([
    ['the field is disabled', { disabled: true }, 'true'],
    ['LanguageTool is not configured', { spellChecking: false }, 'true'],
  ])('sends nothing and draws nothing when %s, the browser check stays', async (_name, options, spellcheck) => {
    const { recorded } = await mountField(options)
    await settle()
    expect(checks(recorded)).toEqual([])
    expect(underlined()).toEqual([])
    expect(field().getAttribute('spellcheck')).toBe(spellcheck)
  })

  it('sends nothing and sets spellcheck to false when the person switched the check off', async () => {
    session.me!.spellChecking.enabled = false
    const { recorded } = await mountField()
    await settle()
    expect(checks(recorded)).toEqual([])
    expect(field().getAttribute('spellcheck')).toBe('false')
  })

  it('sets spellcheck to true when the check is on', async () => {
    await mountField()
    expect(field().getAttribute('spellcheck')).toBe('true')
  })

  it('follows the language override and the language of the interface in lang', async () => {
    session.me!.spellChecking.language = 'de-CH'
    const { recorded } = await mountField()
    await settle()
    expect(field().getAttribute('lang')).toBe('de-CH')
    expect(checks(recorded)[0]!.language).toBe('de-CH')
  })

  it('uses the language of the interface without an override', async () => {
    session.me!.uiLanguage = 'de'
    await mountField()
    expect(field().getAttribute('lang')).toBe('de-DE')
  })
})

describe('the suggestions', () => {
  it('opens at a click with the caret in a match, and not at a click outside one', async () => {
    await mountField()
    await settle()
    clickAt(1)
    await flushPromises()
    expect(testId('spell-popover')).toBeNull()
    clickAt(14)
    await flushPromises()
    expect(testId('spell-popover')).not.toBeNull()
    expect(testId('spell-message')!.textContent).toBe('Possible spelling mistake found.')
    expect(document.activeElement).toBe(testId('spell-suggestion'))
    clickAt(1)
    await flushPromises()
    expect(testId('spell-popover')).toBeNull()
  })

  it('opens with Mod-. when the caret is in a match, and not outside one', async () => {
    await mountField()
    await settle()
    field().focus()
    field().setSelectionRange(1, 1)
    field().dispatchEvent(new KeyboardEvent('keydown', { key: '.', ctrlKey: true, bubbles: true }))
    await flushPromises()
    expect(testId('spell-popover')).toBeNull()
    field().setSelectionRange(14, 14)
    field().dispatchEvent(new KeyboardEvent('keydown', { key: '.', ctrlKey: true, bubbles: true }))
    await flushPromises()
    expect(testId('spell-popover')).not.toBeNull()
  })

  it('replaces the text by a suggestion, emits one update and removes the underline', async () => {
    const { value, updates } = await mountField()
    await settle()
    clickAt(14)
    await flushPromises()
    testId('spell-suggestion')!.click()
    await flushPromises()
    expect(value.value).toBe('Das ist ein Fehler hier')
    expect(updates).toEqual(['Das ist ein Fehler hier'])
    expect(testId('spell-popover')).toBeNull()
    expect(underlined()).toEqual([])
  })

  it('replaces through the editing command of the browser, so that one undo reverts it, where it exists', async () => {
    const command = vi.fn(() => true)
    Object.defineProperty(document, 'execCommand', { value: command, configurable: true })
    try {
      await mountField()
      await settle()
      clickAt(14)
      await flushPromises()
      testId('spell-suggestion')!.click()
      await flushPromises()
      expect(command).toHaveBeenCalledWith('insertText', false, 'Fehler')
      expect(field().selectionStart).toBe(12)
      expect(field().selectionEnd).toBe(17)
    } finally {
      Reflect.deleteProperty(document, 'execCommand')
    }
  })

  it('replaces nothing when the text changed meanwhile', async () => {
    const { value, updates } = await mountField()
    await settle()
    clickAt(14)
    await flushPromises()
    // the text under the match changes without an input event the field has seen
    const button = testId('spell-suggestion')!
    value.value = 'Das ist ein Fehlx hier'
    await flushPromises()
    button.click()
    await flushPromises()
    expect(updates).toEqual([])
    expect(value.value).toBe('Das ist ein Fehlx hier')
  })

  it('applies a suggestion that gives exactly maxlength characters', async () => {
    // "Fehlr" (5) becomes "Fehler" (6): the text of 19 characters becomes 20
    const { value } = await mountField({ value: 'ab Fehlr cd ef gh i', maxlength: 20 })
    await settle()
    clickAt(4)
    await flushPromises()
    const button = testId('spell-suggestion') as HTMLButtonElement
    expect(button.disabled).toBe(false)
    button.click()
    await flushPromises()
    expect(value.value).toBe('ab Fehler cd ef gh i')
  })

  it('disables a suggestion that gives one character more than maxlength and keeps the text', async () => {
    const { value, updates } = await mountField({ value: 'ab Fehlr cd ef gh i', maxlength: 19 })
    await settle()
    clickAt(4)
    await flushPromises()
    const button = testId('spell-suggestion') as HTMLButtonElement
    expect(button.disabled).toBe(true)
    button.click()
    await flushPromises()
    expect(updates).toEqual([])
    expect(value.value).toBe('ab Fehlr cd ef gh i')
  })

  it('drops the underline for "Ignore" until the text changes', async () => {
    await mountField()
    await settle()
    clickAt(14)
    await flushPromises()
    testId('spell-ignore')!.click()
    await flushPromises()
    expect(underlined()).toEqual([])
    expect(testId('spell-popover')).toBeNull()
    field().value = 'Das ist ein Fehlr hier!'
    field().dispatchEvent(new Event('input', { bubbles: true }))
    await settle()
    expect(underlined()).toEqual(['Fehlr'])
  })

  it('closes with Escape, returns the focus to the textarea and keeps a surrounding dialog open', async () => {
    await mountField()
    await settle()
    const outer = vi.fn()
    window.addEventListener('keydown', outer)
    clickAt(14)
    await flushPromises()
    testId('spell-suggestion')!.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }))
    await flushPromises()
    window.removeEventListener('keydown', outer)
    expect(testId('spell-popover')).toBeNull()
    expect(document.activeElement).toBe(field())
    expect(field().selectionStart).toBe(14)
    expect(outer).not.toHaveBeenCalled()
  })

  it('shows field text, message and suggestion with HTML as text and creates no element', async () => {
    const html = '<img src=x onerror=alert(1)>'
    await mountField({
      value: `Das ist ${html} Fehlr`,
      spellCheck: (text) => new Response(JSON.stringify({ matches: [{ offset: text.indexOf('Fehlr'), length: 5, category: 'spelling', message: '<b>m</b>', suggestions: ['<i>s</i>'] }] }), { status: 200, headers: { 'Content-Type': 'application/json' } }),
    })
    await settle()
    clickAt(text('Fehlr'))
    await flushPromises()
    expect(testId('spell-message')!.textContent).toBe('<b>m</b>')
    expect(testId('spell-suggestion')!.textContent).toBe('<i>s</i>')
    expect(document.querySelector('[data-testid="spell-textarea"] img, [data-testid="spell-textarea"] b, [data-testid="spell-textarea"] i')).toBeNull()
  })
})

function text(word: string): number {
  return field().value.indexOf(word) + 1
}

describe('the failures', () => {
  it.each([
    ['a 502', { spellCheck: () => renderingProblem(502, 'spell-checking-failed') }],
    ['a network error', { spellCheck: () => Promise.reject(new TypeError('network')) }],
  ])('shows the icon after %s and keeps spellcheck', async (_name, options) => {
    await mountField(options)
    await settle()
    expect(testId('spell-unavailable')).not.toBeNull()
    expect(field().getAttribute('spellcheck')).toBe('true')
    expect(underlined()).toEqual([])
  })

  it('shows no icon while checking works', async () => {
    await mountField()
    await settle()
    expect(testId('spell-unavailable')).toBeNull()
  })

  it('writes neither the text nor the answer to the console', async () => {
    const calls = (['log', 'info', 'warn', 'error', 'debug'] as const).map((method) => vi.spyOn(console, method).mockImplementation(() => undefined))
    await mountField({ spellCheck: () => renderingProblem(502, 'spell-checking-failed') })
    await settle()
    expect(calls.flatMap((spy) => spy.mock.calls.flat().map(String)).some((line) => line.includes('Fehlr'))).toBe(false)
    calls.forEach((spy) => spy.mockRestore())
  })
})

describe('the matches of the stub', () => {
  it('finds the three words', () => {
    expect(stubSpellMatches('Fehlr gehen stilvoll').map((match) => match.category)).toEqual(['spelling', 'grammar', 'style'])
  })
})
