import { Editor } from '@tiptap/core'
import StarterKit from '@tiptap/starter-kit'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { chapterReferenceExtensions } from './chapterReference'
import { entityMentionExtensions } from './entityMention'
import { tableExtensions } from './editor'
import {
  MatchCache,
  SPELL_CACHE_MAX,
  SPELL_PAUSE_MS,
  SPELL_REQUEST_MAX,
  SPELL_REQUEST_TIMEOUT_MS,
  SPELL_RETRY_MS,
  batchesOf,
  collectBlocks,
  spellCheckExtension,
  unitsOf,
  type SpellCategory,
  type SpellCheckOptions,
  type SpellMatch,
  type SpellOutcome,
  type SpellSuggestionState,
} from './spellCheck'

// spec platform/spell-checking "Spell checking in the chapter editor" (design D6 and D7 of us-082-spell-checking): the idle
// pause, the blocks, the masks, the cache, the batches, the concurrency, the timeout, the failures and the underlines

/** The words the stub server finds, with their category. */
const WORDS: Record<string, SpellCategory> = { Fehlr: 'spelling', Krm: 'spelling', gehen: 'grammar', stilvoll: 'style', 'Straße': 'spelling' }

/** What a LanguageTool server would answer for the text: every listed word is a match. */
function find(text: string): SpellMatch[] {
  const matches: SpellMatch[] = []
  for (const [word, category] of Object.entries(WORDS)) {
    for (let at = text.indexOf(word); at >= 0; at = text.indexOf(word, at + 1)) {
      matches.push({ offset: at, length: word.length, category, message: `${word}?`, suggestions: [`${word}-ok`] })
    }
  }
  return matches.sort((a, b) => a.offset - b.offset)
}

const paragraph = (...content: object[]) => ({ type: 'paragraph', content })
const text = (value: string, marks?: object[]) => ({ type: 'text', text: value, ...(marks ? { marks } : {}) })
const doc = (...blocks: object[]) => ({ type: 'doc', content: blocks })

interface Setup {
  editor: Editor
  check: ReturnType<typeof vi.fn<SpellCheckOptions['check']>>
  state: { active: boolean; browser: boolean; language: string; styleHints: boolean }
  failures: boolean[]
  suggestions: (SpellSuggestionState | undefined)[]
  handle: ReturnType<typeof spellCheckExtension>['handle']
  underlined: () => string[]
}

const editors: Editor[] = []

function setup(content: object, implementation?: SpellCheckOptions['check']): Setup {
  const state = { active: true, browser: true, language: 'de-DE', styleHints: true }
  const failures: boolean[] = []
  const suggestions: (SpellSuggestionState | undefined)[] = []
  const check = vi.fn<SpellCheckOptions['check']>(implementation ?? (async (value): Promise<SpellOutcome> => ({ ok: true, matches: find(value) })))
  const { extension, handle } = spellCheckExtension({
    active: () => state.active,
    browser: () => state.browser,
    language: () => state.language,
    styleHints: () => state.styleHints,
    check,
    onFailure: (failed) => failures.push(failed),
    onSuggest: (next) => suggestions.push(next),
  })
  const mention = entityMentionExtensions({ deleted: () => 'deleted' }, () => undefined)
  const reference = chapterReferenceExtensions({ targets: () => [], deleted: () => 'deleted' }, () => undefined)
  const editor = new Editor({
    extensions: [StarterKit.configure({ link: { openOnClick: false } }), ...tableExtensions(), ...mention.extensions, ...reference.extensions, extension],
    content,
  })
  editors.push(editor)
  return { editor, check, state, failures, suggestions, handle, underlined: () => [...editor.view.dom.querySelectorAll('.oea-spell')].map((element) => element.textContent ?? '') }
}

/** Appends text to the end of the last paragraph, as typing does. */
function type(editor: Editor, value: string) {
  editor.chain().focus('end').insertContent(value).run()
}

const advance = (ms: number) => vi.advanceTimersByTimeAsync(ms)

beforeEach(() => vi.useFakeTimers())
afterEach(() => {
  editors.splice(0).forEach((editor) => editor.destroy())
  vi.useRealTimers()
})

describe('the idle pause', () => {
  it('sends nothing after 499 ms and one request after 500 ms', async () => {
    const { check } = setup(doc(paragraph(text('Das ist ein Fehlr.'))))
    await advance(SPELL_PAUSE_MS - 1)
    expect(check).not.toHaveBeenCalled()
    await advance(1)
    expect(check).toHaveBeenCalledTimes(1)
    expect(check.mock.calls[0]![0]).toBe('Das ist ein Fehlr.')
    expect(check.mock.calls[0]![1]).toBe('de-DE')
  })

  it('waits 500 ms after the last change, not after the first', async () => {
    const { editor, check } = setup(doc(paragraph(text('Eins'))))
    await advance(SPELL_PAUSE_MS)
    check.mockClear()
    type(editor, ' a')
    await advance(400)
    type(editor, 'b')
    await advance(SPELL_PAUSE_MS - 1)
    expect(check).not.toHaveBeenCalled()
    await advance(1)
    expect(check).toHaveBeenCalledTimes(1)
    expect(check.mock.calls[0]![0]).toBe('Eins ab')
  })

  it('underlines the matches by category with the classes of the three colours', async () => {
    const { underlined, editor } = setup(doc(paragraph(text('Fehlr gehen stilvoll'))))
    await advance(SPELL_PAUSE_MS)
    expect(underlined()).toEqual(['Fehlr', 'gehen', 'stilvoll'])
    const classes = [...editor.view.dom.querySelectorAll('.oea-spell')].map((element) => element.className)
    expect(classes).toEqual(['oea-spell oea-spell-spelling', 'oea-spell oea-spell-grammar', 'oea-spell oea-spell-style'])
  })

  it('hides the style matches without style hints and shows spelling and grammar', async () => {
    const { underlined, state, handle } = setup(doc(paragraph(text('Fehlr gehen stilvoll'))))
    await advance(SPELL_PAUSE_MS)
    state.styleHints = false
    handle.refresh()
    expect(underlined()).toEqual(['Fehlr', 'gehen'])
    state.styleHints = true
    handle.refresh()
    expect(underlined()).toEqual(['Fehlr', 'gehen', 'stilvoll'])
  })
})

describe('when nothing is sent', () => {
  it.each([
    ['the check is off, or the editor is read-only or the preview (not active)', { active: false }],
  ])('sends no request when %s', async (_name, change) => {
    const { check, state, underlined } = setup(doc(paragraph(text('Fehlr'))))
    Object.assign(state, change)
    await advance(SPELL_PAUSE_MS * 3)
    expect(check).not.toHaveBeenCalled()
    expect(underlined()).toEqual([])
  })

  it('sends nothing for code blocks and for whitespace-only blocks', async () => {
    const { check } = setup(
      doc(
        { type: 'codeBlock', attrs: { language: 'mermaid' }, content: [text('graph LR\n  Fehlr --> B')] },
        { type: 'codeBlock', attrs: { language: 'plantuml' }, content: [text('Fehlr')] },
        { type: 'codeBlock', attrs: { language: 'drawio' }, content: [text('<mxfile/>')] },
        paragraph(text('   ')),
        paragraph(text('\t')),
        paragraph(text('Echt Fehlr')),
      ),
    )
    await advance(SPELL_PAUSE_MS)
    expect(check).toHaveBeenCalledTimes(1)
    expect(check.mock.calls[0]![0]).toBe('Echt Fehlr')
  })

  it('sends the text blocks of headings, lists, quotes and table cells', async () => {
    const { check } = setup(
      doc(
        { type: 'heading', attrs: { level: 2 }, content: [text('Titel')] },
        { type: 'bulletList', content: [{ type: 'listItem', content: [paragraph(text('Punkt'))] }] },
        { type: 'blockquote', content: [paragraph(text('Zitat'))] },
      ),
    )
    await advance(SPELL_PAUSE_MS)
    expect(check.mock.calls[0]![0]).toBe('Titel\n\nPunkt\n\nZitat')
  })

  it('stops when the check is switched off and starts again when it is switched on', async () => {
    const { underlined, state, handle, check } = setup(doc(paragraph(text('Fehlr'))))
    await advance(SPELL_PAUSE_MS)
    expect(underlined()).toEqual(['Fehlr'])
    state.active = false
    handle.recheck()
    await advance(1)
    expect(underlined()).toEqual([])
    check.mockClear()
    state.active = true
    handle.recheck()
    await advance(1)
    // the answer is still cached: the underline returns without a request
    expect(check).not.toHaveBeenCalled()
    expect(underlined()).toEqual(['Fehlr'])
  })

  it('keeps spellcheck and lang on the root, and spellcheck off when the person switched the check off', async () => {
    const { editor, state, handle } = setup(doc(paragraph(text('Fehlr'))))
    expect(editor.view.dom.getAttribute('spellcheck')).toBe('true')
    expect(editor.view.dom.getAttribute('lang')).toBe('de-DE')
    state.browser = false
    state.language = 'de-CH'
    handle.refresh()
    expect(editor.view.dom.getAttribute('spellcheck')).toBe('false')
    expect(editor.view.dom.getAttribute('lang')).toBe('de-CH')
  })
})

describe('the cache', () => {
  it('sends unchanged blocks only once and only the changed block again', async () => {
    const { editor, check } = setup(doc(paragraph(text('Erster Fehlr')), paragraph(text('Zweiter Absatz'))))
    await advance(SPELL_PAUSE_MS)
    expect(check).toHaveBeenCalledTimes(1)
    expect(check.mock.calls[0]![0]).toBe('Erster Fehlr\n\nZweiter Absatz')
    check.mockClear()
    type(editor, ' neu')
    await advance(SPELL_PAUSE_MS)
    expect(check).toHaveBeenCalledTimes(1)
    expect(check.mock.calls[0]![0]).toBe('Zweiter Absatz neu')
    check.mockClear()
    // nothing changed: nothing is sent
    editor.commands.focus('start')
    await advance(SPELL_PAUSE_MS * 2)
    expect(check).not.toHaveBeenCalled()
  })

  it('keeps the matches of the language apart', async () => {
    const { state, handle, check } = setup(doc(paragraph(text('Fehlr'))))
    await advance(SPELL_PAUSE_MS)
    state.language = 'en-US'
    handle.recheck()
    await advance(1)
    expect(check).toHaveBeenCalledTimes(2)
    expect(check.mock.calls[1]![1]).toBe('en-US')
  })

  it('holds 500 entries and evicts the least recently used one for the 501st', () => {
    const cache = new MatchCache()
    for (let index = 0; index < SPELL_CACHE_MAX; index++) cache.set(`k${index}`, [])
    expect(cache.size).toBe(500)
    expect(cache.has('k0')).toBe(true)
    // k0 is used, so k1 is the least recently used one
    cache.get('k0')
    cache.set('k500', [])
    expect(cache.size).toBe(500)
    expect(cache.has('k1')).toBe(false)
    expect(cache.has('k0')).toBe(true)
    expect(cache.has('k500')).toBe(true)
  })

  it('holds the 500th block and evicts the first of 501 blocks of a document', async () => {
    const blocks = (count: number) => Array.from({ length: count }, (_, index) => paragraph(text(`Block ${index} Fehlr`)))
    const full = setup(doc(...blocks(500)), async (value) => ({ ok: true, matches: find(value) }))
    await advance(SPELL_PAUSE_MS * 2)
    const sent = full.check.mock.calls.map((call) => call[0]).join('\n\n').split('\n\n')
    expect(sent).toHaveLength(500)
    full.check.mockClear()
    // all 500 blocks fit: another pass sends nothing
    full.handle.recheck()
    await advance(SPELL_PAUSE_MS)
    expect(full.check).not.toHaveBeenCalled()
    full.editor.destroy()

    const over = setup(doc(...blocks(501)))
    await advance(SPELL_PAUSE_MS * 2)
    over.check.mockClear()
    over.handle.recheck()
    await advance(SPELL_PAUSE_MS)
    // the first block was evicted by the 501st and is sent again, the rest stays cached
    expect(over.check).toHaveBeenCalledTimes(1)
    expect(over.check.mock.calls[0]![0]).toBe('Block 0 Fehlr')
  })
})

describe('the batches', () => {
  const block = (length: number) => paragraph(text('a'.repeat(length)))

  it('joins 20000 characters into one request and 20001 into two', () => {
    const one = setup(doc(block(10_000), block(9998))).editor
    expect(batchesOf(unitsOf(collectBlocks(one.state.doc), 'de-DE')).map((batch) => batch.text.length)).toEqual([20_000])
    const two = setup(doc(block(10_000), block(9999))).editor
    expect(batchesOf(unitsOf(collectBlocks(two.state.doc), 'de-DE')).map((batch) => batch.text.length)).toEqual([10_000, 9999])
  })

  it('does not split a block of 20000 characters and splits one of 20001', () => {
    const exact = setup(doc(block(SPELL_REQUEST_MAX))).editor
    expect(unitsOf(collectBlocks(exact.state.doc), 'de-DE').map((unit) => unit.text.length)).toEqual([20_000])
    const over = setup(doc(block(SPELL_REQUEST_MAX + 1))).editor
    expect(unitsOf(collectBlocks(over.state.doc), 'de-DE').map((unit) => unit.text.length)).toEqual([20_000, 1])
  })

  it('splits a long block at the last whitespace before the limit', () => {
    const words = `${'wort '.repeat(4001)}Ende`
    const editor = setup(doc(paragraph(text(words)))).editor
    const units = unitsOf(collectBlocks(editor.state.doc), 'de-DE')
    expect(units.length).toBe(2)
    expect(units[0]!.text.length).toBeLessThanOrEqual(SPELL_REQUEST_MAX)
    expect(units[0]!.text.endsWith(' ')).toBe(true)
    expect(units.map((unit) => unit.text).join('')).toBe(words)
  })

  it('maps the matches of a split block back to the right characters', async () => {
    const words = `${'wort '.repeat(4000)}Fehlr ${'wort '.repeat(10)}`
    const { underlined } = setup(doc(paragraph(text(words))))
    await advance(SPELL_PAUSE_MS)
    expect(underlined()).toEqual(['Fehlr'])
  })

  it('runs two requests at the same time, the third waits for one of them, and sends all', async () => {
    const pending: { text: string; resolve: (outcome: SpellOutcome) => void; signal: AbortSignal }[] = []
    const { check } = setup(doc(block(15_000), block(15_001), block(15_002)), (value, _language, signal) => new Promise((resolve) => pending.push({ text: value, resolve, signal })))
    await advance(SPELL_PAUSE_MS)
    expect(check).toHaveBeenCalledTimes(2)
    pending[0]!.resolve({ ok: true, matches: [] })
    await advance(1)
    expect(check).toHaveBeenCalledTimes(3)
    pending[1]!.resolve({ ok: true, matches: [] })
    pending[2]!.resolve({ ok: true, matches: [] })
    await advance(1)
    expect(check).toHaveBeenCalledTimes(3)
    expect(pending.map((request) => request.text.length)).toEqual([15_000, 15_001, 15_002])
  })

  it('aborts the requests of an older pass when a newer one starts', async () => {
    const pending: { signal: AbortSignal; resolve: (outcome: SpellOutcome) => void }[] = []
    const { editor, check, failures } = setup(doc(block(15_000), block(15_001), block(15_002)), (_value, _language, signal) => new Promise((resolve) => pending.push({ signal, resolve })))
    await advance(SPELL_PAUSE_MS)
    expect(pending).toHaveLength(2)
    expect(pending.every((request) => !request.signal.aborted)).toBe(true)
    type(editor, 'x')
    await advance(SPELL_PAUSE_MS)
    expect(pending[0]!.signal.aborted).toBe(true)
    expect(pending[1]!.signal.aborted).toBe(true)
    // the abort is not a failure of the server
    expect(failures).toEqual([])
    expect(check.mock.calls.length).toBeGreaterThan(2)
  })
})

describe('the timeout and the failures', () => {
  it('keeps a request that is open at 14999 ms and aborts it at 15000 ms as a failure', async () => {
    let signal: AbortSignal | undefined
    const { failures } = setup(doc(paragraph(text('Fehlr'))), (_value, _language, requested) => {
      signal = requested
      return new Promise(() => undefined)
    })
    await advance(SPELL_PAUSE_MS)
    await advance(SPELL_REQUEST_TIMEOUT_MS - 1)
    expect(signal!.aborted).toBe(false)
    expect(failures).toEqual([])
    await advance(1)
    expect(signal!.aborted).toBe(true)
    expect(failures).toEqual([true])
  })

  it.each([
    ['an error answer (409, 429, 502)', async (): Promise<SpellOutcome> => ({ ok: false })],
    ['a network error', async (): Promise<SpellOutcome> => Promise.reject(new TypeError('network'))],
  ])('shows the indicator after %s and keeps the browser check', async (_name, implementation) => {
    const { failures, editor, underlined } = setup(doc(paragraph(text('Fehlr'))), implementation)
    await advance(SPELL_PAUSE_MS)
    expect(failures).toEqual([true])
    expect(editor.view.dom.getAttribute('spellcheck')).toBe('true')
    expect(underlined()).toEqual([])
  })

  it('clears the indicator after the next answer', async () => {
    let answer = false
    const { failures, editor } = setup(doc(paragraph(text('Fehlr'))), async (value) => (answer ? { ok: true, matches: find(value) } : { ok: false }))
    await advance(SPELL_PAUSE_MS)
    expect(failures).toEqual([true])
    answer = true
    await advance(SPELL_RETRY_MS)
    type(editor, ' noch')
    await advance(SPELL_PAUSE_MS)
    expect(failures.at(-1)).toBe(false)
  })

  it('tries again no earlier than 30 s after a failure: not at 29999 ms, at 30000 ms', async () => {
    const { editor, check } = setup(doc(paragraph(text('Fehlr'))), async () => ({ ok: false }))
    await advance(SPELL_PAUSE_MS)
    expect(check).toHaveBeenCalledTimes(1)
    // the failure happened now; a change 100 ms later is checked 30 s after the failure
    await advance(100)
    type(editor, ' a')
    await advance(SPELL_RETRY_MS - 100 - 1)
    expect(check).toHaveBeenCalledTimes(1)
    await advance(1)
    expect(check).toHaveBeenCalledTimes(2)
  })
})

describe('the masks', () => {
  it('drops a match on a mention, a reference, a reference not yet turned into a node and inline code', async () => {
    const { underlined } = setup(
      doc(
        paragraph(text('Das '), { type: 'entityMention', attrs: { entityId: 7, deltaId: null, name: 'Krm' } }, text(' ist Fehlr')),
        paragraph({ type: 'chapterReference', attrs: { referenceId: 'r1', name: 'Krm' } }, text(' und gehen')),
        paragraph(text('Wort [[Krm#entity:7]] und {{Krm#chapter:r}} danach Fehlr')),
        paragraph(text('Code '), text('Krm', [{ type: 'code' }]), text(' Ende gehen')),
        paragraph(text('offen [[Krm')),
      ),
    )
    await advance(SPELL_PAUSE_MS)
    expect(underlined()).toEqual(['Fehlr', 'gehen', 'Fehlr', 'gehen'])
  })

  it('drops a match on a link whose text is its URL and keeps one on other link text', async () => {
    const link = (href: string) => [{ type: 'link', attrs: { href } }]
    const { underlined } = setup(
      doc(paragraph(text('Krm', link('Krm')), text(' '), text('Fehlr', link('https://example.org')))),
    )
    await advance(SPELL_PAUSE_MS)
    expect(underlined()).toEqual(['Fehlr'])
  })

  it('sends the shown name of a mention as part of the text', async () => {
    const { check } = setup(doc(paragraph(text('Vor '), { type: 'entityMention', attrs: { entityId: 7, deltaId: null, name: 'Kunde' } }, text(' nach'))))
    await advance(SPELL_PAUSE_MS)
    expect(check.mock.calls[0]![0]).toBe('Vor Kunde nach')
  })
})

describe('the offsets', () => {
  it('land on the right characters with umlauts, an emoji (surrogate pair) and a hard break', async () => {
    const { underlined } = setup(
      doc(
        paragraph(text('Ärger über Straße Fehlr')),
        paragraph(text('😀 Fehlr 😀 gehen')),
        paragraph(text('Zeile Eins'), { type: 'hardBreak' }, text('Zeile Fehlr')),
      ),
    )
    await advance(SPELL_PAUSE_MS)
    expect(underlined()).toEqual(['Straße', 'Fehlr', 'Fehlr', 'gehen', 'Fehlr'])
  })

  it('underlines a word after a mention at the right place', async () => {
    const { underlined } = setup(doc(paragraph({ type: 'entityMention', attrs: { entityId: 1, deltaId: null, name: 'Ein sehr langer Name' } }, text(' gehen'))))
    await advance(SPELL_PAUSE_MS)
    expect(underlined()).toEqual(['gehen'])
  })

  it('drops the underline of a block whose text changed until its next check', async () => {
    const { editor, underlined } = setup(doc(paragraph(text('Fehlr eins')), paragraph(text('Fehlr zwei'))))
    await advance(SPELL_PAUSE_MS)
    expect(underlined()).toEqual(['Fehlr', 'Fehlr'])
    editor.chain().focus('end').insertContent('!').run()
    expect(underlined()).toEqual(['Fehlr'])
    await advance(SPELL_PAUSE_MS)
    expect(underlined()).toEqual(['Fehlr', 'Fehlr'])
  })
})

describe('the suggestions', () => {
  async function open() {
    const test = setup(doc(paragraph(text('Das ist ein Fehlr hier'))))
    await advance(SPELL_PAUSE_MS)
    test.editor.view.dom.querySelector<HTMLElement>('.oea-spell')!.click()
    const state = test.suggestions.at(-1)!
    return { ...test, state }
  }

  it('opens at a click on the underline with category, message and suggestions as text', async () => {
    const { state } = await open()
    expect(state.category).toBe('spelling')
    expect(state.message).toBe('Fehlr?')
    expect(state.suggestions).toEqual(['Fehlr-ok'])
  })

  it('opens with Mod-. when the caret is in a match, and not outside one', async () => {
    const test = setup(doc(paragraph(text('Das ist ein Fehlr hier'))))
    await advance(SPELL_PAUSE_MS)
    const inside = test.editor.state.doc.textContent.indexOf('Fehlr') + 1 + 2
    test.editor.commands.setTextSelection(inside)
    const key = (target: Editor) => target.view.dom.dispatchEvent(new KeyboardEvent('keydown', { key: '.', ctrlKey: true, bubbles: true }))
    key(test.editor)
    expect(test.suggestions.at(-1)?.message).toBe('Fehlr?')
    test.suggestions.length = 0
    test.editor.commands.setTextSelection(2)
    key(test.editor)
    expect(test.suggestions).toEqual([])
  })

  it('replaces the text of the match with a suggestion in one step, undone by one undo', async () => {
    const { state, editor, underlined } = await open()
    expect(state.apply('Fehler')).toBe(true)
    expect(editor.state.doc.textContent).toBe('Das ist ein Fehler hier')
    expect(underlined()).toEqual([])
    editor.commands.undo()
    expect(editor.state.doc.textContent).toBe('Das ist ein Fehlr hier')
  })

  it('replaces nothing when the text changed meanwhile', async () => {
    const { state, editor } = await open()
    // a transaction the pruning does not see as a change of the block: the text is replaced behind the popover
    editor.commands.insertContentAt({ from: 1, to: 4 }, 'Der')
    editor.chain().setTextSelection(1).run()
    const from = editor.state.doc.textContent.indexOf('Fehlr') + 1
    editor.view.dispatch(editor.state.tr.insertText('Fehlt', from, from + 5))
    expect(state.apply('Fehler')).toBe(false)
    expect(editor.state.doc.textContent).toContain('Fehlt')
  })

  it('drops the underline for "Ignore"', async () => {
    const { state, underlined } = await open()
    state.ignore()
    expect(underlined()).toEqual([])
  })

  it('closes when the document changes', async () => {
    const { editor, suggestions } = await open()
    suggestions.length = 0
    type(editor, 'x')
    expect(suggestions).toEqual([undefined])
  })

  it('shows a message with HTML as the plain text it is', async () => {
    const { state } = await (async () => {
      const test = setup(doc(paragraph(text('Fehlr'))), async () => ({
        ok: true,
        matches: [{ offset: 0, length: 5, category: 'grammar', message: '<img src=x onerror=alert(1)>', suggestions: ['<b>x</b>'] }],
      }))
      await advance(SPELL_PAUSE_MS)
      test.editor.view.dom.querySelector<HTMLElement>('.oea-spell')!.click()
      return { state: test.suggestions.at(-1)! }
    })()
    expect(state.message).toBe('<img src=x onerror=alert(1)>')
    expect(state.suggestions).toEqual(['<b>x</b>'])
  })
})
