import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { defineComponent, h } from 'vue'
import { createMemoryHistory, createRouter, RouterView } from 'vue-router'
import { session } from '../../../shared/state/session'
import { chapterId, crmChapters, DOC_COLLECTION, DOC_ENTITY, documentationApi, ME_DOC_READER, type DocumentationApiOptions } from '../../../test/documentation'
import { SOLUTION_ID, solutionDocumentationApi } from '../../../test/solutionDocumentation'
import EntityDocumentationPage from './EntityDocumentationPage.vue'

// spec repository/documentation-rendering "Chapter cross-references" and solution/solution-documentation "Chapter
// references in solution copies" (design D3 and D4 of us-131-chapter-cross-references; US-131 AC2 to AC4)
const mounted: VueWrapper[] = []
const reference = (name: string, id: string) => `{{${name}#chapter:${id}}}`

async function mountPage(api: { fetch: typeof fetch }, target: string) {
  const placeholder = { template: '<div />' }
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/catalogs', component: placeholder },
      { path: '/entities/:id/documentation/:collectionId', component: EntityDocumentationPage, props: (route) => ({ id: route.params.id, collectionId: route.params.collectionId, fetchFn: api.fetch }) },
      {
        path: '/solutions/:solutionId/entities/:id/documentation/:collectionId',
        component: EntityDocumentationPage,
        props: (route) => ({ solutionId: route.params.solutionId, id: route.params.id, collectionId: route.params.collectionId, fetchFn: api.fetch }),
      },
    ],
  })
  await router.push(target)
  const wrapper = mount(defineComponent({ render: () => h(RouterView) }), { global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  return { wrapper, router }
}

const repositoryPage = async (options: DocumentationApiOptions = {}) => {
  const api = documentationApi({ me: ME_DOC_READER, ...options })
  return { api, ...(await mountPage(api, `/entities/${DOC_ENTITY}/documentation/${DOC_COLLECTION}`)) }
}

const testId = (id: string) => document.querySelector<HTMLElement>(`[data-testid="${id}"]`)
const references = () => [...document.querySelectorAll<HTMLElement>('[data-testid="markdown-view"] [data-testid="chapter-reference"]')]
const click = async (id: string) => {
  testId(id)!.click()
  await flushPromises()
}

/** Chapter 1 refers to chapter 4 ("Building Block View"). */
function withReference(text: string) {
  const chapters = crmChapters()
  chapters[0]!.content = text
  chapters[0]!.versions[0]!.content = text
  return chapters
}

beforeEach(() => {
  session.me = undefined
  session.loaded = false
})

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
})

describe('chapter references on SCR-069', () => {
  it('shows the current title of the target as a link that selects the chapter', async () => {
    await repositoryPage({ chapters: withReference(`See ${reference('Old name', chapterId(4))} now.`) })
    expect(references().map((link) => link.textContent)).toEqual(['Building Block View'])
    expect(references()[0]!.getAttribute('href')).toContain(`chapter=${chapterId(4)}`)
    references()[0]!.click()
    await flushPromises()
    expect(testId('chapter-heading')!.textContent).toBe('Building Block View')
    expect(testId(`chapter-${chapterId(4)}`)!.getAttribute('aria-selected')).toBe('true')
  })

  it('shows the new title after the target was renamed', async () => {
    const chapters = withReference(reference('Building Block View', chapterId(4)))
    chapters[3]!.title = 'Components'
    await repositoryPage({ chapters })
    expect(references().map((link) => link.textContent)).toEqual(['Components'])
  })

  it.each([
    ['a deleted chapter', '0b9f1a52-6d2e-4c1e-9a53-5b6f3c2d7e81'],
    ['a chapter of another document', 'f2000000-0000-4000-8000-000000000004'],
  ])('shows "[deleted chapter]" in red without a link for %s', async (_label, id) => {
    await repositoryPage({ chapters: withReference(reference('Gone', id)) })
    const deleted = testId('chapter-reference-deleted')!
    expect(deleted.textContent).toBe('[deleted chapter]')
    expect(deleted.classList.contains('text-error')).toBe(true)
    expect(document.querySelector('[data-testid="markdown-view"] a')).toBeNull()
  })

  it('asks before the chapter is left with unsaved changes, and stays or discards', async () => {
    const api = documentationApi({ chapters: withReference(reference('A', chapterId(4))) })
    await mountPage(api, `/entities/${DOC_ENTITY}/documentation/${DOC_COLLECTION}`)
    const editor = (document.querySelector('[data-testid="chapter-editor"]') as HTMLElement | null)
    expect(editor).not.toBeNull()
    // an unsaved change, then the preview with the reference
    const input = testId('chapter-title') as HTMLInputElement
    input.value = 'Goals'
    input.dispatchEvent(new Event('input', { bubbles: true }))
    await flushPromises()
    await click('editor-preview-toggle')
    references()[0]!.click()
    await flushPromises()
    expect(testId('leave-dialog')).not.toBeNull()
    await click('leave-stay')
    expect((testId('chapter-title') as HTMLInputElement).value).toBe('Goals')
    references()[0]!.click()
    await flushPromises()
    await click('leave-discard')
    expect((testId('chapter-title') as HTMLInputElement).value).toBe('Building Block View')
  })

  it('renders and follows a reference in the text of a version', async () => {
    const chapters = withReference(reference('A', chapterId(4)))
    await repositoryPage({ chapters })
    await click('chapter-versions')
    await click('version-1')
    const link = testId('version-shown')!.querySelector<HTMLElement>('[data-testid="chapter-reference"]')!
    expect(link.textContent).toBe('Building Block View')
    link.click()
    await flushPromises()
    expect(testId('versions-panel')).toBeNull()
    expect(testId('chapter-heading')!.textContent).toBe('Building Block View')
  })
})

describe('chapter references in a solution document', () => {
  const COPY_REFERENCE = 'a0b9f1a5-26d2-4c1e-9a53-5b6f3c2d7e81'

  it('resolves the reference ID of a copied chapter to the solution chapter', async () => {
    const api = solutionDocumentationApi({ chapters: withReference(reference('Building Block View', COPY_REFERENCE)), referenceIds: { [chapterId(4)]: COPY_REFERENCE }, me: ME_DOC_READER })
    await mountPage(api, `/solutions/${SOLUTION_ID}/entities/${DOC_ENTITY}/documentation/${DOC_COLLECTION}`)
    expect(references().map((link) => link.textContent)).toEqual(['Building Block View'])
    expect(references()[0]!.getAttribute('href')).toContain(`chapter=${chapterId(4)}`)
  })

  it('shows "[deleted chapter]" for a reference ID no chapter of the solution document has', async () => {
    const api = solutionDocumentationApi({ chapters: withReference(reference('Gone', chapterId(4))), referenceIds: { [chapterId(4)]: COPY_REFERENCE }, me: ME_DOC_READER })
    await mountPage(api, `/solutions/${SOLUTION_ID}/entities/${DOC_ENTITY}/documentation/${DOC_COLLECTION}`)
    expect(testId('chapter-reference-deleted')!.textContent).toBe('[deleted chapter]')
  })
})
