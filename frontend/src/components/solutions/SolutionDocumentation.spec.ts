import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import { testRouter } from '../../test/router'
import { areaDocument, DELTA_ID, OTHER_SOLUTION } from '../../test/solutionDocumentation'
import { solutionApi, SOLUTIONS } from '../../test/solutions'
import SolutionDocumentation from './SolutionDocumentation.vue'

// spec solution/solution-documentation "Area Documentation on the page Solution" (design D8 of us-071-solution-documentation;
// US-158)
const SOLUTION = SOLUTIONS[0]!.id

async function mountArea(documents: ReturnType<typeof areaDocument>[], canWrite = true) {
  const router = testRouter()
  await router.push(`/solutions/${SOLUTION}`)
  const api = solutionApi({ documents })
  const wrapper = mount(SolutionDocumentation, { props: { solutionId: SOLUTION, canWrite, fetchFn: api.fetch }, global: { plugins: [ui, router] }, attachTo: document.body })
  await flushPromises()
  return Object.assign(wrapper, { api })
}

const testId = (id: string) => document.querySelector<HTMLElement>(`[data-testid="${id}"]`)
const many = (count: number) =>
  Array.from({ length: count }, (_, index) =>
    areaDocument({ documentId: `5a000000-0000-4000-8000-${String(index + 1000).padStart(12, '0')}`, subject: { entityId: index + 1, deltaId: null, name: `Entity ${String(index).padStart(2, '0')}` } }),
  )

afterEach(() => {
  document.body.innerHTML = ''
})

describe('SolutionDocumentation', () => {
  it('lists the documents with the entity, the collection, the changed chapters, the conflicts and the warnings', async () => {
    const wrapper = await mountArea([
      areaDocument({ conflictCount: 1, warnings: [{ solutionId: OTHER_SOLUTION, name: 'Cloud Move' }] }),
      areaDocument({ documentId: '5a000000-0000-4000-8000-0000000000d2', subject: { entityId: null, deltaId: DELTA_ID, name: 'Salesforce' }, changedChapters: 0 }),
    ])
    const rows = document.querySelectorAll('[data-testid^="solution-document-5a"]')
    expect(rows).toHaveLength(2)
    expect(rows[0]!.textContent).toContain('CRM')
    expect(rows[0]!.textContent).toContain('Arc42 Architecture')
    expect(rows[0]!.textContent).toContain('2 chapters changed')
    expect(rows[0]!.textContent).toContain('1 conflicts')
    expect(rows[0]!.textContent).toContain('Also revised in Cloud Move')
    expect(rows[1]!.textContent).toContain('proposed')
    expect(rows[1]!.textContent).not.toContain('conflicts')
    wrapper.unmount()
  })

  it('opens the page of the entity and of the proposed entity in the state of the solution', async () => {
    const wrapper = await mountArea([areaDocument(), areaDocument({ documentId: '5a000000-0000-4000-8000-0000000000d2', subject: { entityId: null, deltaId: DELTA_ID, name: 'Salesforce' } })])
    const links = [...document.querySelectorAll<HTMLAnchorElement>('[data-testid="solution-document-open"]')].map((link) => link.getAttribute('href'))
    expect(links[0]).toMatch(new RegExp(`^/solutions/${SOLUTION}/entities/103/documentation/`))
    expect(links[1]).toMatch(new RegExp(`^/solutions/${SOLUTION}/deltas/${DELTA_ID}/documentation/`))
    wrapper.unmount()
  })

  it('says that no document is revised', async () => {
    const wrapper = await mountArea([])
    expect(testId('solution-documentation-empty')).not.toBeNull()
    expect(document.querySelectorAll('[data-testid^="solution-document-5a"]')).toHaveLength(0)
    wrapper.unmount()
  })

  it.each([
    [50, 50, false],
    [51, 50, true],
    [60, 50, true],
  ])('shows %i documents as %i with "Load more"=%s', async (count, shown, more) => {
    const wrapper = await mountArea(many(count))
    expect(document.querySelectorAll('[data-testid^="solution-document-5a"]')).toHaveLength(shown)
    expect(testId('solution-documentation-more') !== null).toBe(more)
    if (more) {
      testId('solution-documentation-more')!.click()
      await flushPromises()
      expect(document.querySelectorAll('[data-testid^="solution-document-5a"]')).toHaveLength(count)
      expect(testId('solution-documentation-more')).toBeNull()
    }
    wrapper.unmount()
  })

  it('discards the changes only after the confirmation', async () => {
    const wrapper = await mountArea([areaDocument()])
    testId('solution-document-discard')!.click()
    await flushPromises()
    expect(testId('solution-document-discard-dialog')).not.toBeNull()
    expect(wrapper.api.documentDiscards).toHaveLength(0)
    testId('solution-document-discard-confirm')!.click()
    await flushPromises()
    expect(wrapper.api.documentDiscards).toEqual([areaDocument().documentId])
    expect(testId('solution-documentation-empty')).not.toBeNull()
    wrapper.unmount()
  })

  it('cancels the discard', async () => {
    const wrapper = await mountArea([areaDocument()])
    testId('solution-document-discard')!.click()
    await flushPromises()
    ;(document.querySelector('[data-testid="solution-document-discard-dialog"] button') as HTMLElement).click()
    await flushPromises()
    expect(wrapper.api.documentDiscards).toHaveLength(0)
    expect(document.querySelectorAll('[data-testid^="solution-document-5a"]')).toHaveLength(1)
    wrapper.unmount()
  })

  it('offers no "Discard changes" without solution:write or for a read-only document', async () => {
    const reader = await mountArea([areaDocument()], false)
    expect(testId('solution-document-discard')).toBeNull()
    expect(testId('solution-document-open')).not.toBeNull()
    reader.unmount()
    document.body.innerHTML = ''
    const readOnly = await mountArea([areaDocument({ readOnly: true, readOnlyReason: 'retiring' })])
    expect(testId('solution-document-discard')).toBeNull()
    readOnly.unmount()
  })
})
