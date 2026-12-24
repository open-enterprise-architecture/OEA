import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { defineComponent, h } from 'vue'
import { createMemoryHistory, createRouter, RouterView } from 'vue-router'
import { session } from '../../../shared/state/session'
import {
  chapterId,
  crmChapters,
  DOC_COLLECTION,
  DOC_ENTITY,
  documentationApi,
  ME_DOC_READER,
  type DocumentationApiOptions,
  type FakeChapter,
} from '../../../test/documentation'
import { TAB_CONTEXT, type UnsavedHandle } from '../../../shared/workspace/tabContext'
import EntityDocumentationPage from './EntityDocumentationPage.vue'

// spec repository/entity-documentation "Entity documentation page", "Chapters", "Nesting and moving", "Guiding
// questions and templates", "Chapter versions", "Read-only documents" and "Concurrency and audit" (design D8 of
// us-071-entity-documentation; US-071 AC3, US-129 AC1 to AC3, US-130 AC1 to AC4)
const mounted: VueWrapper[] = []

async function mountPage(options: DocumentationApiOptions = {}, query = '') {
  const api = documentationApi(options)
  // the page runs in a router view, as in the application (its guard for unsaved changes needs the route)
  const placeholder = { template: '<div />' }
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/catalogs', component: placeholder },
      { path: '/entities/:id/documentation/:collectionId', component: EntityDocumentationPage, props: (route) => ({ id: route.params.id, collectionId: route.params.collectionId, fetchFn: api.fetch }) },
    ],
  })
  await router.push(`/entities/${DOC_ENTITY}/documentation/${DOC_COLLECTION}${query}`)
  // a tab as in the work area: it keeps what the page registers as unsaved (design D6 of us-173-work-area-tabs)
  const handles: UnsavedHandle[] = []
  const titles: string[] = []
  const tab = { register: (handle: UnsavedHandle) => (handles.push(handle), () => handles.splice(handles.indexOf(handle), 1)), setTitle: (title: string) => titles.push(title) }
  const wrapper = mount(defineComponent({ render: () => h(RouterView) }), { global: { plugins: [ui, router], provide: { [TAB_CONTEXT as symbol]: tab } }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  return { wrapper, api, router, handles, titles }
}

const testId = (id: string) => document.querySelector<HTMLElement>(`[data-testid="${id}"]`)
const input = (id: string) => testId(id) as HTMLInputElement | null
const titles = () => [...document.querySelectorAll('[data-testid="tree-title"]')].map((element) => element.textContent)
const click = async (id: string) => {
  testId(id)!.click()
  await flushPromises()
}
const rowOf = (n: number) => document.querySelector<HTMLElement>(`[data-chapter="${chapterId(n)}"]`)!

async function type(id: string, value: string) {
  const element = input(id)!
  element.value = value
  element.dispatchEvent(new Event('input', { bubbles: true }))
  await flushPromises()
}

/** Types into the editor of the chapter as a person does: a change of the document. */
async function write(wrapper: VueWrapper, text: string) {
  const editor = (wrapper.findComponent({ name: 'ChapterEditor' }).vm as unknown as { editor: () => { commands: { insertContent: (text: string) => void } } }).editor()
  editor.commands.insertContent(text)
  await flushPromises()
}

beforeEach(() => {
  session.me = undefined
  session.loaded = false
})

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
})

describe('EntityDocumentationPage', () => {
  it('shows the header, the progress and the chapters in order with the first one selected', async () => {
    await mountPage()
    expect(testId('documentation-title')!.textContent?.trim()).toBe('Documentation: CRM – Arc42 Architecture')
    expect(testId('documentation-progress')!.textContent).toContain('2 / 5 written')
    expect(titles()).toEqual(['Introduction and Goals', 'Constraints', 'Context and Scope', 'Building Block View', 'Whitebox Overall System'])
    expect(testId(`chapter-${chapterId(1)}`)!.getAttribute('aria-selected')).toBe('true')
    expect(testId(`chapter-${chapterId(5)}`)!.getAttribute('data-level')).toBe('2')
    expect(document.querySelectorAll('[data-testid="chapter-open"]')).toHaveLength(3)
    expect(input('chapter-title')!.value).toBe('Introduction and Goals')
  })

  it('selects the chapter named by the query', async () => {
    await mountPage({}, `?chapter=${chapterId(3)}`)
    expect(input('chapter-title')!.value).toBe('Context and Scope')
  })

  it('shows the guiding question of a chapter seeded from a template, and none for a free chapter', async () => {
    await mountPage()
    expect(testId('guiding-question')!.textContent).toContain('What is the goal, and who are the stakeholders?')
    rowOf(5).click()
    await flushPromises()
    expect(testId('guiding-question')).toBeNull()
  })

  describe('with entity:write', () => {
    it('saves the changed content and clears "Unsaved changes"', async () => {
      const { wrapper, api } = await mountPage()
      expect(testId('chapter-unsaved')).toBeNull()
      expect(input('chapter-save') ?? testId('chapter-save')).not.toBeNull()
      expect(testId('chapter-save')!.hasAttribute('disabled')).toBe(true)
      await write(wrapper, ' More text.')
      expect(testId('chapter-unsaved')).not.toBeNull()
      await click('chapter-save')
      expect(testId('chapter-unsaved')).toBeNull()
      expect(testId('chapter-saved')).not.toBeNull()
      expect(api.chapters[0]!.content).toContain('More text.')
      expect(api.chapters[0]!.version).toBe(2)
    })

    it('saves a changed title and alias and shows the alias taken', async () => {
      const { api } = await mountPage()
      await type('chapter-title', 'Goals')
      await type('chapter-alias', 'goals')
      await click('chapter-save')
      expect(api.chapters[0]!.title).toBe('Goals')
      expect(api.chapters[0]!.alias).toBe('goals')
      expect(titles()[0]).toBe('Goals')
      rowOf(2).click()
      await flushPromises()
      await type('chapter-alias', 'goals')
      await click('chapter-save')
      expect(document.body.textContent).toContain('Another chapter of the document has this alias.')
      expect(api.chapters[1]!.alias).toBeNull()
    })

    it.each([
      ['an empty title', '', true],
      ['a blank title', '   ', true],
      ['a title of 1 character', 'a', false],
      ['a title of 200 characters', 'a'.repeat(200), false],
    ])('%s: the save is disabled=%s', async (_name, title, disabled) => {
      await mountPage()
      await type('chapter-title', title)
      expect(testId('chapter-save')!.hasAttribute('disabled')).toBe(disabled)
    })

    it('cuts the title at 200 characters and the alias at 60', async () => {
      await mountPage()
      expect(input('chapter-title')!.maxLength).toBe(200)
      expect(input('chapter-alias')!.maxLength).toBe(60)
    })

    it.each([
      ['Context', true],
      ['a_b', true],
      ['-a', true],
      ['a--b', true],
      ['a-b-1', false],
      ['a', false],
      ['a'.repeat(60), false],
    ])('the alias %s is invalid: %s', async (alias, invalid) => {
      await mountPage()
      await type('chapter-alias', alias)
      expect(testId('chapter-save')!.hasAttribute('disabled')).toBe(invalid)
    })

    it('asks before another chapter is opened with unsaved changes, and stays or discards', async () => {
      const { wrapper } = await mountPage()
      await write(wrapper, ' Unsaved.')
      rowOf(2).click()
      await flushPromises()
      expect(testId('leave-dialog')).not.toBeNull()
      expect(input('chapter-title')!.value).toBe('Introduction and Goals')
      await click('leave-stay')
      expect(testId('leave-dialog')).toBeNull()
      expect(input('chapter-title')!.value).toBe('Introduction and Goals')
      expect(testId('chapter-unsaved')).not.toBeNull()
      rowOf(2).click()
      await flushPromises()
      await click('leave-discard')
      expect(input('chapter-title')!.value).toBe('Constraints')
    })

    it('registers the unsaved chapter with its tab, and saves it on request', async () => {
      const { wrapper, handles } = await mountPage()
      expect(handles).toHaveLength(1)
      expect(handles[0]!.dirty()).toBe(false)
      await write(wrapper, ' Unsaved.')
      expect(handles[0]!.dirty()).toBe(true)
      expect(handles[0]!.names().length).toBeGreaterThan(0)
      expect(await handles[0]!.save!()).toBe(true)
      await flushPromises()
      expect(handles[0]!.dirty()).toBe(false)
    })

    it('is clean again when the title is set back to the stored one', async () => {
      const { handles } = await mountPage()
      const stored = input('chapter-title')!.value
      await type('chapter-title', 'Another title')
      expect(handles[0]!.dirty()).toBe(true)
      await type('chapter-title', stored)
      expect(handles[0]!.dirty()).toBe(false)
    })

    it('names its tab "<collection>: <entity>"', async () => {
      const { titles } = await mountPage()
      expect(titles[titles.length - 1]).toBe('Arc42 Architecture: CRM')
    })

    it('registers a page without changes as clean, so that its tab closes at once', async () => {
      const { handles } = await mountPage()
      expect(handles[0]!.dirty()).toBe(false)
    })

    it('offers "Reload" when the chapter was saved by someone else, and shows the current text after it', async () => {
      const { wrapper, api } = await mountPage()
      await write(wrapper, ' Mine.')
      api.chapters[0]!.content = 'Anna was here.'
      api.chapters[0]!.version = 2
      await click('chapter-save')
      expect(testId('stale-dialog')).not.toBeNull()
      expect(api.chapters[0]!.content).toBe('Anna was here.')
      await click('stale-reload')
      expect(testId('stale-dialog')).toBeNull()
      expect(testId('chapter-unsaved')).toBeNull()
      expect(document.body.textContent).toContain('Anna was here.')
    })

    it('shows a document that became read-only in a rejected save', async () => {
      const { wrapper, api } = await mountPage()
      await write(wrapper, ' Mine.')
      api.state.readOnlyReason = 'archived'
      api.reject(409, ['readOnlyReason'])
      await click('chapter-save')
      expect(testId('documentation-message')!.textContent).toContain('read-only')
      expect(testId('documentation-readonly')!.textContent).toContain('archived')
      expect(testId('tree-new-chapter')).toBeNull()
    })
  })

  describe('the tree', () => {
    it('adds an empty chapter at the end of the root chapters', async () => {
      const { api } = await mountPage()
      await click('tree-new-chapter')
      const empty = [...document.querySelectorAll('[role="menuitem"]')].find((item) => item.textContent?.includes('Empty chapter')) as HTMLElement
      empty.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true, button: 0 }))
      empty.click()
      await flushPromises()
      await type('new-chapter-title', 'Risks')
      await click('new-chapter-submit')
      expect(titles().at(-1)).toBe('Risks')
      expect(api.chapters.find((chapter) => chapter.title === 'Risks')!.parentId).toBeNull()
      expect(api.state.version).toBe(2)
      // the new chapter is selected
      expect(input('chapter-title')!.value).toBe('Risks')
    })

    it('offers the templates without a chapter in "New chapter" and adds the chosen one', async () => {
      const { api } = await mountPage({ templates: [{ id: 't9', title: 'Glossary', prompt: 'Which terms?' }] })
      await click('tree-new-chapter')
      const items = [...document.querySelectorAll('[role="menuitem"]')].map((item) => item.textContent?.trim())
      expect(items).toEqual(['Empty chapter', 'Glossary'])
      const glossary = [...document.querySelectorAll('[role="menuitem"]')].find((item) => item.textContent?.trim() === 'Glossary') as HTMLElement
      glossary.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true, button: 0 }))
      glossary.click()
      await flushPromises()
      expect(titles().at(-1)).toBe('Glossary')
      expect(api.chapters.at(-1)!.templateId).toBe('t9')
    })

    it('adds a subchapter under the selected chapter, indented', async () => {
      const { api } = await mountPage()
      rowOf(4).click()
      await flushPromises()
      await click('tree-new-subchapter')
      expect(document.body.textContent).toContain('New subchapter under "Building Block View"')
      await type('new-chapter-title', 'Level 2 chapter')
      await click('new-chapter-submit')
      const created = api.chapters.find((chapter) => chapter.title === 'Level 2 chapter')!
      expect(created.parentId).toBe(chapterId(4))
      expect(testId(`chapter-${created.id}`)!.getAttribute('data-level')).toBe('2')
    })

    it('shows an alias taken in the dialog and keeps it open', async () => {
      const { api } = await mountPage()
      api.chapters[1]!.alias = 'limits'
      await click('tree-new-chapter')
      const empty = [...document.querySelectorAll('[role="menuitem"]')].find((item) => item.textContent?.includes('Empty chapter')) as HTMLElement
      empty.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true, button: 0 }))
      empty.click()
      await flushPromises()
      await type('new-chapter-title', 'Again')
      await type('new-chapter-alias', 'limits')
      await click('new-chapter-submit')
      expect(testId('new-chapter-form')!.textContent).toContain('Another chapter of the document has this alias.')
      expect(api.chapters.some((chapter) => chapter.title === 'Again')).toBe(false)
    })

    it.each([
      [1, false],
      [4, false],
      [5, true],
    ])('"New subchapter" under a chapter at level %s is disabled=%s', async (level, disabled) => {
      const chapters: FakeChapter[] = crmChapters().slice(0, 1)
      for (let n = 2; n <= level; n++) {
        chapters.push({ ...crmChapters()[1]!, id: chapterId(n), parentId: chapterId(n - 1), position: 0, title: `Level ${n}`, templateId: null, prompt: null })
      }
      await mountPage({ chapters }, `?chapter=${chapterId(level)}`)
      const button = testId('tree-new-subchapter')!
      expect(button.hasAttribute('disabled')).toBe(disabled)
      if (disabled) expect(button.getAttribute('title')).toBe('Maximum depth (5) reached')
    })

    it('names the number of subchapters in the delete confirmation and deletes them with the chapter', async () => {
      const { api } = await mountPage()
      rowOf(4).click()
      await flushPromises()
      await click('tree-delete')
      expect(testId('delete-chapter-dialog')!.textContent).toContain('"Building Block View"')
      expect(testId('delete-subchapters')!.textContent).toContain('1 subchapters')
      await click('delete-chapter-confirm')
      expect(titles()).toEqual(['Introduction and Goals', 'Constraints', 'Context and Scope'])
      expect(api.chapters).toHaveLength(3)
    })

    it('names no subchapters for a chapter without any', async () => {
      await mountPage()
      rowOf(2).click()
      await flushPromises()
      await click('tree-delete')
      expect(testId('delete-subchapters')).toBeNull()
    })

    it('"Rename" focuses the title of the chapter', async () => {
      await mountPage()
      await click('tree-rename')
      expect(document.activeElement).toBe(input('chapter-title'))
    })

    it('moves a chapter by Alt+ArrowDown and shows the new order at once', async () => {
      const { api } = await mountPage()
      rowOf(1).dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', altKey: true, bubbles: true }))
      await flushPromises()
      expect(titles()).toEqual(['Constraints', 'Introduction and Goals', 'Context and Scope', 'Building Block View', 'Whitebox Overall System'])
      expect(api.chapters[0]!.position).toBe(1)
      expect(api.state.version).toBe(2)
    })

    it('moves a chapter into another one by Alt+ArrowRight', async () => {
      const { api } = await mountPage()
      rowOf(3).dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', altKey: true, bubbles: true }))
      await flushPromises()
      expect(api.chapters[2]!.parentId).toBe(chapterId(2))
      expect(testId(`chapter-${chapterId(3)}`)!.getAttribute('data-level')).toBe('2')
    })

    it('asks to reload when a move is rejected as stale', async () => {
      const { api } = await mountPage()
      api.state.version = 3
      rowOf(1).dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', altKey: true, bubbles: true }))
      await flushPromises()
      expect(testId('stale-dialog')).not.toBeNull()
      await click('stale-reload')
      expect(testId('stale-dialog')).toBeNull()
      expect(titles()[0]).toBe('Introduction and Goals')
    })

    it('shows the rejection of a move that the server refuses', async () => {
      const { api } = await mountPage()
      api.reject(422, ['parentId'])
      rowOf(1).dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', altKey: true, bubbles: true }))
      await flushPromises()
      expect(testId('documentation-message')!.textContent).toContain('maximum depth (5) or a cycle')
      expect(titles()[0]).toBe('Introduction and Goals')
    })
  })

  describe('versions', () => {
    it('lists the versions newest first and shows one rendered', async () => {
      const chapters = crmChapters()
      chapters[0]!.content = 'Second **text**'
      chapters[0]!.version = 2
      chapters[0]!.versions.push({ version: 2, title: 'Introduction and Goals', alias: null, content: 'Second **text**', savedAt: '2026-12-02T10:00:00Z', savedBy: { id: 12, name: 'Michael' } })
      await mountPage({ chapters })
      await click('chapter-versions')
      const panel = testId('versions-panel')!
      const entries = [...panel.querySelectorAll('[data-testid^="version-"]')].filter((element) => /^version-\d+$/.test(element.getAttribute('data-testid')!))
      expect(entries.map((element) => element.getAttribute('data-testid'))).toEqual(['version-2', 'version-1'])
      expect(entries[0]!.textContent).toContain('Current')
      expect(entries[0]!.textContent).toContain('by Michael')
      await click('version-1')
      expect(testId('version-shown-title')!.textContent).toBe('Introduction and Goals')
      expect(testId('version-shown')!.textContent).toContain('The CRM serves all sales teams.')
    })

    it('restores a version with "Restore this version" and writes a new one', async () => {
      const { api } = await mountPage()
      await type('chapter-title', 'Goals')
      await click('chapter-save')
      await click('chapter-versions')
      await click('version-1')
      await click('version-restore')
      expect(api.chapters[0]!.title).toBe('Introduction and Goals')
      expect(api.chapters[0]!.version).toBe(3)
      expect(input('chapter-title')!.value).toBe('Introduction and Goals')
      expect(testId('version-3')).not.toBeNull()
    })

    it('does not offer to restore the current version', async () => {
      await mountPage()
      await click('chapter-versions')
      await click('version-1')
      expect(testId('version-shown')).not.toBeNull()
      expect(testId('version-restore')).toBeNull()
    })

    it('shows that the alias of the restored version is taken', async () => {
      const chapters = crmChapters()
      chapters[0]!.versions[0]!.alias = 'taken'
      chapters[0]!.title = 'Changed'
      chapters[0]!.version = 2
      chapters[0]!.versions.push({ version: 2, title: 'Changed', alias: null, content: '', savedAt: '2026-12-02T10:00:00Z', savedBy: { id: 12, name: 'Michael' } })
      chapters[1]!.alias = 'taken'
      await mountPage({ chapters })
      await click('chapter-versions')
      await click('version-1')
      await click('version-restore')
      expect(testId('versions-message')!.textContent).toContain('Another chapter of the document has this alias.')
    })
  })

  describe('read-only', () => {
    it('renders the content of a reader without any action', async () => {
      await mountPage({ me: ME_DOC_READER })
      expect(testId('tree-new-chapter')).toBeNull()
      expect(testId('chapter-save')).toBeNull()
      expect(testId('chapter-editor')).toBeNull()
      expect(testId('chapter-heading')!.textContent).toBe('Introduction and Goals')
      expect(testId('markdown-view')!.innerHTML).toContain('<strong>all</strong>')
      expect(testId('documentation-reader')).not.toBeNull()
      expect(testId('chapter-versions')).not.toBeNull()
      expect(rowOf(1).getAttribute('draggable')).toBe('false')
    })

    it.each([
      ['archived', 'Read-only: the collection is archived'],
      ['not-assigned', 'Read-only: the collection is no longer assigned to this type'],
    ] as const)('marks a document that is read-only because it is %s', async (reason, text) => {
      await mountPage({ readOnlyReason: reason })
      expect(testId('documentation-readonly')!.textContent).toContain(text)
      expect(testId('tree-new-chapter')).toBeNull()
      expect(testId('chapter-save')).toBeNull()
      expect(testId('chapter-editor')).toBeNull()
      expect(testId('markdown-view')).not.toBeNull()
      // a writer sees no restore either
      await click('chapter-versions')
      await click('version-1')
      expect(testId('version-restore')).toBeNull()
    })
  })

  describe('without a document', () => {
    it('offers "Start" to a writer and opens the document after it', async () => {
      const { api } = await mountPage({ document: false })
      expect(testId('documentation-none')!.textContent).toContain('Not documented yet')
      await click('documentation-start')
      expect(api.state.document).toBe(true)
      expect(testId('documentation-none')).toBeNull()
      expect(titles()).toHaveLength(5)
    })

    it('shows "Not documented yet" to a reader without "Start"', async () => {
      await mountPage({ document: false, me: ME_DOC_READER })
      expect(testId('documentation-none')!.textContent).toContain('Not documented yet')
      expect(testId('documentation-start')).toBeNull()
    })
  })

  it('shows that the entity does not exist', async () => {
    await mountPage({ unknownEntity: true })
    expect(testId('documentation-gone')).not.toBeNull()
  })

  it('shows the details of the entity from the header', async () => {
    await mountPage()
    await click('documentation-details')
    const { detailsState } = await import('../../../shared/state/entityDetails')
    expect(detailsState.stack.at(-1)?.entityId).toBe(DOC_ENTITY)
    detailsState.stack = []
  })
})
