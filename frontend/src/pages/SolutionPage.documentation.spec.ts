import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { session } from '../session/store'
import { areaDocument, mergeConflict } from '../test/solutionDocumentation'
import { testRouter } from '../test/router'
import { ME_SOLUTION_ARCHITECT, ME_SOLUTION_VIEWER, MODIFIED_ERP, SOLUTIONS, solutionApi } from '../test/solutions'
import SolutionPage from './SolutionPage.vue'

// spec solution/solution-documentation "Area Documentation on the page Solution" and spec solution/solution-go-live
// "Documentation in the go-live", "Documentation conflicts" (design D8 of us-071-solution-documentation; US-158)
async function mountPage(options: Parameters<typeof solutionApi>[0] = {}, me: unknown = ME_SOLUTION_ARCHITECT) {
  const router = testRouter()
  await router.push(`/solutions/${SOLUTIONS[0]!.id}`)
  const api = solutionApi({ me, deltas: [MODIFIED_ERP], ...options })
  const wrapper = mount(SolutionPage, { props: { id: SOLUTIONS[0]!.id, fetchFn: api.fetch }, global: { plugins: [ui, router] }, attachTo: document.body })
  await flushPromises()
  return Object.assign(wrapper, { api })
}

const body = (id: string) => document.body.querySelector<HTMLElement>(`[data-testid="${id}"]`)

beforeEach(() => {
  session.me = undefined
  session.loaded = false
})

afterEach(() => {
  document.body.innerHTML = ''
})

describe('SolutionPage documentation', () => {
  it('shows the area "Documentation" with the documents of the solution', async () => {
    const wrapper = await mountPage({ documents: [areaDocument(), areaDocument({ documentId: '5a000000-0000-4000-8000-0000000000d2', changedChapters: 1 })] })
    expect(body('solution-documentation')!.textContent).toContain('Documentation')
    expect(document.querySelectorAll('[data-testid^="solution-document-5a"]')).toHaveLength(2)
    wrapper.unmount()
  })

  it('counts the documents taken over in the confirmation of the go-live', async () => {
    const wrapper = await mountPage({ documents: [areaDocument()] })
    await wrapper.get('[data-testid="solution-go-live"]').trigger('click')
    await flushPromises()
    expect(body('go-live-documents')!.textContent).toContain('1 document is taken over into the repository documentation.')
    expect(body('go-live-confirm-button')!.hasAttribute('disabled')).toBe(false)
    wrapper.unmount()
  })

  it('shows no count of documents without a changed document', async () => {
    const wrapper = await mountPage({ documents: [areaDocument({ changedChapters: 0 })] })
    await wrapper.get('[data-testid="solution-go-live"]').trigger('click')
    await flushPromises()
    expect(body('go-live-documents')).toBeNull()
    wrapper.unmount()
  })

  it('names the documentation conflicts with "Resolve" and blocks the go-live', async () => {
    const conflict = mergeConflict()
    const wrapper = await mountPage({
      documents: [areaDocument({ conflictCount: 1 })],
      documentationConflicts: [{ documentId: conflict.documentId, subject: conflict.subject, collectionId: conflict.collectionId, collectionName: conflict.collectionName, chapterId: conflict.chapterId, chapterTitle: conflict.chapterTitle, kind: conflict.kind }],
    })
    await wrapper.get('[data-testid="solution-go-live"]').trigger('click')
    await flushPromises()
    expect(body('go-live-documentation-conflicts')!.textContent).toContain('1 documentation conflict must be resolved before the go-live.')
    expect(body('go-live-resolve-documentation')!.getAttribute('href')).toBe(`/solutions/${SOLUTIONS[0]!.id}/documentation-conflicts`)
    expect(body('go-live-confirm-button')!.hasAttribute('disabled')).toBe(true)
    expect(body('solution-document-conflicts')!.textContent).toContain('1 conflicts')
    wrapper.unmount()
  })

  it('offers no "Discard changes" to a reader', async () => {
    const wrapper = await mountPage({ documents: [areaDocument()] }, ME_SOLUTION_VIEWER)
    expect(body('solution-document-discard')).toBeNull()
    expect(body('solution-document-open')).not.toBeNull()
    wrapper.unmount()
  })
})
