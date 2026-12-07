import { flushPromises } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { i18n } from '../../../i18n'
import { session } from '../../../shared/state/session'
import { IDS, ME_METAMODEL_ADMIN, ME_READER } from '../../../test/metamodel'
import { mountWithMetamodel } from '../../../test/metamodelMount'
import DocumentCollectionsSection from './DocumentCollectionsSection.vue'
import { chapterIdFromTitle } from '../state/documentChapterId'

// spec metamodel/document-collections (change us-070-document-collections): the section "Document collections" of SCR-030

const COLLECTIONS = '/api/v1/metamodel/document-collections'

function el<T extends HTMLElement = HTMLElement>(testId: string) {
  return document.querySelector<T>(`[data-testid="${testId}"]`)
}

function all<T extends HTMLElement = HTMLElement>(testId: string) {
  return [...document.querySelectorAll<T>(`[data-testid="${testId}"]`)]
}

async function type(target: HTMLInputElement | HTMLTextAreaElement | null, value: string) {
  target!.value = value
  target!.dispatchEvent(new Event('input'))
  await flushPromises()
}

async function submit() {
  el<HTMLButtonElement>('collection-submit')!.click()
  await flushPromises()
}

function names() {
  return all('collection-name-shown').map((cell) => cell.textContent)
}

function keydown(row: HTMLElement, key: string, altKey = true) {
  row.dispatchEvent(new KeyboardEvent('keydown', { key, altKey, bubbles: true }))
}

async function open(wrapper: Awaited<ReturnType<typeof mountWithMetamodel>>['wrapper'], name = 'Arc42 Standard') {
  const row = wrapper.findAll('[data-testid="collection-row"]').find((candidate) => candidate.text().includes(name))!
  await row.get('[data-testid="collection-edit"]').trigger('click')
  await flushPromises()
}

function titles() {
  return all<HTMLInputElement>('chapter-title').map((input) => input.value)
}

async function mount(canWrite = true, options = {}) {
  return mountWithMetamodel(DocumentCollectionsSection, { canWrite }, options)
}

describe('DocumentCollectionsSection', () => {
  beforeEach(() => {
    session.me = undefined
    document.body.innerHTML = ''
  })

  afterEach(() => {
    ;(i18n.global.locale as { value: string }).value = 'en'
  })

  it('lists the active collections by name with chapters and the types they are offered for', async () => {
    const { wrapper, api } = await mount()
    expect(wrapper.get('h2').text()).toBe('Document collections (2)')
    expect(names()).toEqual(['Arc42 Standard', 'Operations manual'])
    expect(all('collection-chapter-count').map((cell) => cell.textContent)).toEqual(['3 chapters', '1 chapter'])
    expect(all('collection-types-shown').map((cell) => cell.textContent!.trim())).toEqual(['Offered for: Application Component', 'Offered for no entity type'])
    expect(all('collection-archived')).toHaveLength(0)
    // the texts are read in the language of the screen, archived collections only on request
    expect(api.requests.find((request) => request.path.startsWith(COLLECTIONS))!.path).toBe(`${COLLECTIONS}?locale=en`)
  })

  it('shows archived collections with the filter and offers Unarchive instead of Edit and Archive', async () => {
    const { wrapper, api } = await mount()
    await wrapper.get('[data-testid="collections-show-archived"]').trigger('click')
    await flushPromises()
    expect(api.requests.at(-1)!.path).toBe(`${COLLECTIONS}?locale=en&includeArchived=true`)
    expect(names()).toEqual(['Arc42 Standard', 'Legacy documentation', 'Operations manual'])
    const archived = wrapper.findAll('[data-testid="collection-row"]')[1]!
    expect(archived.find('[data-testid="collection-archived"]').exists()).toBe(true)
    expect(archived.find('[data-testid="collection-edit"]').exists()).toBe(false)
    expect(archived.find('[data-testid="collection-archive"]').exists()).toBe(false)
    expect(archived.find('[data-testid="collection-unarchive"]').exists()).toBe(true)
  })

  it('archives a collection with the version read and drops it from the list', async () => {
    const { wrapper, api } = await mount()
    await wrapper.findAll('[data-testid="collection-archive"]')[0]!.trigger('click')
    await flushPromises()
    const post = api.requests.find((request) => request.method === 'POST')!
    expect(post.path).toBe(`${COLLECTIONS}/${IDS.collectionArc42}/archive`)
    expect(post.ifMatch).toBe('"1"')
    expect(post.csrf).toBe('csrf-metamodel')
    expect(names()).toEqual(['Operations manual'])
    expect(api.state.collections.find((collection) => collection.id === IDS.collectionArc42)!.archived).toBe(true)
  })

  it('unarchives a collection with the version read', async () => {
    const { wrapper, api } = await mount()
    await wrapper.get('[data-testid="collections-show-archived"]').trigger('click')
    await flushPromises()
    await wrapper.get('[data-testid="collection-unarchive"]').trigger('click')
    await flushPromises()
    const post = api.requests.find((request) => request.method === 'POST')!
    expect(post.path).toBe(`${COLLECTIONS}/${IDS.collectionLegacy}/unarchive`)
    expect(post.ifMatch).toBe('"3"')
    expect(wrapper.findAll('[data-testid="collection-archived"]')).toHaveLength(0)
    expect(wrapper.findAll('[data-testid="collection-edit"]')).toHaveLength(3)
  })

  it('reloads and says so when archiving meets a parallel change', async () => {
    const { wrapper, api } = await mount()
    api.state.collections.find((collection) => collection.id === IDS.collectionArc42)!.version = 2
    await wrapper.findAll('[data-testid="collection-archive"]')[0]!.trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-testid="collections-failure"]').text()).toContain('Someone else changed this element meanwhile')
    expect(names()).toEqual(['Arc42 Standard', 'Operations manual'])
  })

  it('enables Delete for a collection without documentation and disables it with documentation', async () => {
    const { wrapper } = await mount()
    const rows = wrapper.findAll('[data-testid="collection-row"]')
    expect(rows[0]!.get('[data-testid="collection-delete"]').attributes('disabled')).toBeUndefined()
    expect(rows[0]!.find('[data-testid="collection-delete-hint"]').exists()).toBe(false)
    expect(rows[1]!.get('[data-testid="collection-delete"]').attributes('disabled')).toBeDefined()
    expect(rows[1]!.get('[data-testid="collection-delete-hint"]').text()).toBe('3 entities have documentation – archive the collection instead.')
  })

  it('names one entity in the hint of a collection with documentation of one entity', async () => {
    const { wrapper, api } = await mount()
    api.state.collections.find((collection) => collection.id === IDS.collectionOperations)!.documentedEntityCount = 1
    await wrapper.get('[data-testid="collections-show-archived"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-testid="collection-delete-hint"]').text()).toBe('1 entity has documentation – archive the collection instead.')
  })

  it('deletes a collection without documentation with the version read', async () => {
    const { wrapper, api } = await mount()
    await wrapper.get('[data-testid="collection-delete"]').trigger('click')
    await flushPromises()
    el<HTMLButtonElement>('delete-confirm')!.click()
    await flushPromises()
    const request = api.requests.find((candidate) => candidate.method === 'DELETE')!
    expect(request.path).toBe(`${COLLECTIONS}/${IDS.collectionArc42}`)
    expect(request.ifMatch).toBe('"1"')
    expect(names()).toEqual(['Operations manual'])
  })

  it('is read-only for a reader and in a locked metamodel', async () => {
    const { wrapper } = await mount(false, { me: ME_READER })
    expect(wrapper.findAll('[data-testid="collection-row"]')).toHaveLength(2)
    for (const testId of ['collection-new', 'collection-import', 'collection-edit', 'collection-archive', 'collection-unarchive', 'collection-delete']) {
      expect(wrapper.find(`[data-testid="${testId}"]`).exists()).toBe(false)
    }
    // the filter stays for every reader
    expect(wrapper.find('[data-testid="collections-show-archived"]').exists()).toBe(true)
  })

  it('imports the standard Arc42 structure in the language of the screen', async () => {
    const { wrapper, api } = await mount()
    await wrapper.get('[data-testid="collection-import"]').trigger('click')
    await flushPromises()
    const post = api.requests.find((request) => request.method === 'POST')!
    expect(post.path).toBe('/api/v1/metamodel/document-collection-templates/arc42/import')
    expect(post.body).toEqual({ locale: 'en' })
    expect(names()).toContain('Arc42 Architecture')
    await wrapper.get('[data-testid="collection-import"]').trigger('click')
    await flushPromises()
    expect(names()).toContain('Arc42 Architecture (2)')
    expect(all('collection-chapter-count').map((cell) => cell.textContent)).toContain('12 chapters')
  })

  it('says so when the import meets the limit of 50 collections', async () => {
    const { wrapper, api } = await mount()
    while (api.state.collections.length < 50) {
      api.state.collections.push({ ...api.state.collections[0]!, id: `d9000000-0000-4000-8000-${String(api.state.collections.length).padStart(12, '0')}`, name: `Filler ${api.state.collections.length}`, chapters: [] })
    }
    await wrapper.get('[data-testid="collection-import"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-testid="collections-failure"]').text()).toContain('limit of 50 document collections')
  })

  it('creates a collection with the language of the screen, the entity types and the chapters in order', async () => {
    const { wrapper, api } = await mount()
    await wrapper.get('[data-testid="collection-new"]').trigger('click')
    await flushPromises()
    await type(el<HTMLInputElement>('collection-name'), '  Third-party management ')
    await type(el<HTMLTextAreaElement>('collection-description'), 'Vendors')
    el<HTMLButtonElement>('chapter-add')!.click()
    await flushPromises()
    await type(all<HTMLInputElement>('chapter-title')[0]!, 'Vendor Profile')
    el<HTMLButtonElement>('chapter-add')!.click()
    await flushPromises()
    await type(all<HTMLInputElement>('chapter-title')[1]!, 'Exit strategy')
    await type(all<HTMLTextAreaElement>('chapter-prompt')[1]!, 'How do we leave?')
    wrapper.findComponent({ name: 'SelectMenu' }).vm.$emit('update:modelValue', [IDS.component, IDS.service])
    await flushPromises()
    await submit()
    const post = api.requests.find((request) => request.method === 'POST' && request.path === COLLECTIONS)!
    expect(post.ifMatch).toBeUndefined()
    expect(post.body).toEqual({
      name: 'Third-party management',
      description: 'Vendors',
      metatypeIds: [IDS.component, IDS.service],
      chapters: [
        { chapterId: 'vendor-profile', title: 'Vendor Profile', prompt: '' },
        { chapterId: 'exit-strategy', title: 'Exit strategy', prompt: 'How do we leave?' },
      ],
      locale: 'en',
    })
    expect(names()).toContain('Third-party management')
    expect(el('collection-form')).toBeNull()
  })

  it('sends the German locale and hints at the translation of a collection created in English', async () => {
    const { wrapper, api } = await mount(true, { me: { ...ME_METAMODEL_ADMIN, uiLanguage: 'de' } })
    expect((i18n.global.locale as { value: string }).value).toBe('de')
    expect(api.requests.find((request) => request.path.startsWith(COLLECTIONS))!.path).toBe(`${COLLECTIONS}?locale=de`)
    await open(wrapper)
    expect(el('collection-translation-hint')!.textContent).toContain('English')
    await type(all<HTMLInputElement>('chapter-title')[1]!, 'Randbedingungen')
    await submit()
    const put = api.requests.find((request) => request.method === 'PUT')!
    expect((put.body as { locale: string }).locale).toBe('de')
    expect(put.ifMatch).toBe('"1"')
  })

  it('shows no translation hint in the language the collection was created in', async () => {
    const { wrapper } = await mount()
    await open(wrapper)
    expect(el('collection-translation-hint')).toBeNull()
  })

  it.each([
    [1, true],
    [200, true],
    [0, false],
    [201, false],
  ])('checks a name of %i characters: accepted %s', async (length, accepted) => {
    const { wrapper, api } = await mount()
    await wrapper.get('[data-testid="collection-new"]').trigger('click')
    await flushPromises()
    await type(el<HTMLInputElement>('collection-name'), 'n'.repeat(length))
    await submit()
    expect(api.requests.some((request) => request.method === 'POST')).toBe(accepted)
    if (!accepted) {
      expect(el('collection-form')!.textContent).toContain('Enter a name with 1 to 200 characters.')
    }
  })

  it('rejects a blank name', async () => {
    const { wrapper, api } = await mount()
    await wrapper.get('[data-testid="collection-new"]').trigger('click')
    await flushPromises()
    await type(el<HTMLInputElement>('collection-name'), '   ')
    await submit()
    expect(api.requests.some((request) => request.method === 'POST')).toBe(false)
  })

  it.each([
    [2000, true],
    [2001, false],
  ])('checks a description of %i characters: accepted %s', async (length, accepted) => {
    const { wrapper, api } = await mount()
    await wrapper.get('[data-testid="collection-new"]').trigger('click')
    await flushPromises()
    await type(el<HTMLInputElement>('collection-name'), 'Described')
    await type(el<HTMLTextAreaElement>('collection-description'), 'd'.repeat(length))
    await submit()
    expect(api.requests.some((request) => request.method === 'POST')).toBe(accepted)
  })

  async function withChapter(wrapper: Awaited<ReturnType<typeof mount>>['wrapper'], id: string, title: string, prompt = '') {
    await wrapper.get('[data-testid="collection-new"]').trigger('click')
    await flushPromises()
    await type(el<HTMLInputElement>('collection-name'), 'With chapter')
    el<HTMLButtonElement>('chapter-add')!.click()
    await flushPromises()
    await type(all<HTMLInputElement>('chapter-title')[0]!, title)
    await type(all<HTMLInputElement>('chapter-id')[0]!, id)
    await type(all<HTMLTextAreaElement>('chapter-prompt')[0]!, prompt)
    await submit()
  }

  it.each([
    ['a', true],
    ['c'.repeat(60), true],
    ['abc-def-1', true],
    ['c'.repeat(61), false],
    ['Glossary', false],
    ['a_b', false],
    ['-a', false],
    ['a-', false],
    ['a--b', false],
    ['', false],
  ])('checks the chapter ID %#: accepted %s', async (id, accepted) => {
    const { wrapper, api } = await mount()
    await withChapter(wrapper, id, 'Chapter')
    expect(api.requests.some((request) => request.method === 'POST')).toBe(accepted)
    if (!accepted) {
      expect(el('collection-form')!.textContent).toContain('Use lower case letters, digits and single hyphens, 1 to 60 characters.')
    }
  })

  it.each([
    [1, true],
    [200, true],
    [0, false],
    [201, false],
  ])('checks a chapter title of %i characters: accepted %s', async (length, accepted) => {
    const { wrapper, api } = await mount()
    await withChapter(wrapper, 'chapter', 't'.repeat(length))
    expect(api.requests.some((request) => request.method === 'POST')).toBe(accepted)
  })

  it.each([
    [2000, true],
    [2001, false],
  ])('checks a prompt of %i characters: accepted %s', async (length, accepted) => {
    const { wrapper, api } = await mount()
    await withChapter(wrapper, 'chapter', 'Chapter', 'p'.repeat(length))
    expect(api.requests.some((request) => request.method === 'POST')).toBe(accepted)
  })

  it('rejects a duplicate chapter ID at the second chapter', async () => {
    const { wrapper, api } = await mount()
    await open(wrapper)
    await type(all<HTMLInputElement>('chapter-id')[1]!, 'context-goals')
    await submit()
    expect(api.requests.some((request) => request.method === 'PUT')).toBe(false)
    expect(all('chapter-row')[1]!.textContent).toContain('This ID is used by another chapter.')
    expect(all('chapter-row')[0]!.textContent).not.toContain('This ID is used by another chapter.')
  })

  it.each([
    [99, true],
    [100, false],
  ])('with %i chapters another chapter can be added: %s', async (count, possible) => {
    const { wrapper, api } = await mount()
    const collection = api.state.collections.find((candidate) => candidate.id === IDS.collectionArc42)!
    collection.chapters = Array.from({ length: count }, (_, index) => ({ id: `d4000000-0000-4000-8000-${String(index).padStart(12, '0')}`, chapterId: `chapter-${index}`, title: `Chapter ${index}`, prompt: '' }))
    await wrapper.get('[data-testid="collections-show-archived"]').trigger('click')
    await flushPromises()
    await wrapper.get('[data-testid="collections-show-archived"]').trigger('click')
    await flushPromises()
    await open(wrapper)
    expect(all('chapter-row')).toHaveLength(count)
    expect(el<HTMLButtonElement>('chapter-add')!.disabled).toBe(!possible)
  }, 20000)

  it('moves a chapter up and down with Alt+ArrowUp and Alt+ArrowDown', async () => {
    const { wrapper, api } = await mount()
    await open(wrapper)
    expect(titles()).toEqual(['Introduction and Goals', 'Constraints', 'Context and Scope'])
    keydown(all('chapter-row')[1]!, 'ArrowUp')
    await flushPromises()
    expect(titles()).toEqual(['Constraints', 'Introduction and Goals', 'Context and Scope'])
    // the focus follows the chapter, so that the key can be pressed again
    expect(document.activeElement).toBe(all('chapter-row')[0])
    keydown(all('chapter-row')[0]!, 'ArrowDown')
    keydown(all('chapter-row')[1]!, 'ArrowDown')
    await flushPromises()
    expect(titles()).toEqual(['Introduction and Goals', 'Context and Scope', 'Constraints'])
    await submit()
    const put = api.requests.find((request) => request.method === 'PUT')!
    expect((put.body as { chapters: { chapterId: string }[] }).chapters.map((chapter) => chapter.chapterId)).toEqual(['context-goals', 'system-context', 'constraints'])
  })

  it('does not move the first chapter up, the last down, and ignores the arrow keys without Alt', async () => {
    const { wrapper } = await mount()
    await open(wrapper)
    keydown(all('chapter-row')[0]!, 'ArrowUp')
    keydown(all('chapter-row')[2]!, 'ArrowDown')
    keydown(all('chapter-row')[1]!, 'ArrowUp', false)
    await flushPromises()
    expect(titles()).toEqual(['Introduction and Goals', 'Constraints', 'Context and Scope'])
  })

  it('moves a chapter with the buttons', async () => {
    const { wrapper } = await mount()
    await open(wrapper)
    expect(all<HTMLButtonElement>('chapter-up')[0]!.disabled).toBe(true)
    expect(all<HTMLButtonElement>('chapter-down')[2]!.disabled).toBe(true)
    all<HTMLButtonElement>('chapter-down')[0]!.click()
    await flushPromises()
    expect(titles()).toEqual(['Constraints', 'Introduction and Goals', 'Context and Scope'])
  })

  it('moves a chapter by drag and drop', async () => {
    const { wrapper, api } = await mount()
    await open(wrapper)
    all('chapter-row')[2]!.dispatchEvent(new Event('dragstart'))
    all('chapter-row')[0]!.dispatchEvent(new Event('drop', { cancelable: true }))
    await flushPromises()
    expect(titles()).toEqual(['Context and Scope', 'Introduction and Goals', 'Constraints'])
    await submit()
    const put = api.requests.find((request) => request.method === 'PUT')!
    expect((put.body as { chapters: { chapterId: string }[] }).chapters.map((chapter) => chapter.chapterId)).toEqual(['system-context', 'context-goals', 'constraints'])
    expect(put.ifMatch).toBe('"1"')
  })

  it('removes a chapter and keeps the IDs of the others', async () => {
    const { wrapper, api } = await mount()
    await open(wrapper)
    all<HTMLButtonElement>('chapter-remove')[1]!.click()
    await flushPromises()
    await submit()
    const put = api.requests.find((request) => request.method === 'PUT')!
    expect((put.body as { chapters: { chapterId: string }[] }).chapters.map((chapter) => chapter.chapterId)).toEqual(['context-goals', 'system-context'])
  })

  it('keeps an ID that was edited while the title changes, and follows the title until then', async () => {
    const { wrapper } = await mount()
    await wrapper.get('[data-testid="collection-new"]').trigger('click')
    await flushPromises()
    el<HTMLButtonElement>('chapter-add')!.click()
    await flushPromises()
    await type(all<HTMLInputElement>('chapter-title')[0]!, 'Risks and Debt')
    expect(all<HTMLInputElement>('chapter-id')[0]!.value).toBe('risks-and-debt')
    await type(all<HTMLInputElement>('chapter-id')[0]!, 'risks')
    await type(all<HTMLInputElement>('chapter-title')[0]!, 'Risks and Technical Debt')
    expect(all<HTMLInputElement>('chapter-id')[0]!.value).toBe('risks')
  })

  it('shows a name that is taken regardless of case at its field', async () => {
    const { wrapper, api } = await mount()
    await wrapper.get('[data-testid="collection-new"]').trigger('click')
    await flushPromises()
    await type(el<HTMLInputElement>('collection-name'), 'arc42 standard')
    await submit()
    expect(el('collection-form')!.textContent).toContain('This name is already used')
    expect(api.state.collections).toHaveLength(3)
  })

  it('shows the collision warning when the collection changed meanwhile and overwrites with the current version', async () => {
    const { wrapper, api } = await mount()
    await open(wrapper)
    const stored = api.state.collections.find((collection) => collection.id === IDS.collectionArc42)!
    stored.version = 5
    stored.name = 'Arc42 renamed elsewhere'
    await type(el<HTMLInputElement>('collection-name'), 'Arc42 mine')
    await submit()
    expect(el('collision-warning')).toBeTruthy()
    expect(el('collision-current')!.textContent).toContain('Arc42 renamed elsewhere')
    expect(stored.name).toBe('Arc42 renamed elsewhere')
    expect(el('collection-submit')).toBeNull()
    el<HTMLButtonElement>('collision-overwrite')!.click()
    await flushPromises()
    expect(api.requests.filter((request) => request.method === 'PUT').at(-1)!.ifMatch).toBe('"5"')
    expect(stored.name).toBe('Arc42 mine')
  })

  it('discards the input after the collision warning', async () => {
    const { wrapper, api } = await mount()
    await open(wrapper)
    api.state.collections.find((collection) => collection.id === IDS.collectionArc42)!.version = 2
    await type(el<HTMLInputElement>('collection-name'), 'Arc42 mine')
    await submit()
    el<HTMLButtonElement>('collision-discard')!.click()
    await flushPromises()
    expect(el('collection-form')).toBeNull()
    expect(api.requests.filter((request) => request.method === 'PUT')).toHaveLength(1)
  })

  it('shows names and prompts with markup literally', async () => {
    const { wrapper, api } = await mount()
    api.state.collections[0]!.name = '<img src=x onerror=alert(1)>'
    await wrapper.get('[data-testid="collections-show-archived"]').trigger('click')
    await flushPromises()
    expect(names()).toContain('<img src=x onerror=alert(1)>')
    expect(wrapper.find('img').exists()).toBe(false)
  })

  it('says so when the collections cannot be loaded', async () => {
    const { wrapper } = await mount(true, { failListing: true })
    expect(wrapper.get('[data-testid="collections-load-failure"]').text()).toBe('The document collections could not be loaded.')
    expect(wrapper.find('[data-testid="collection-list"]').exists()).toBe(false)
  })
})

describe('chapterIdFromTitle', () => {
  it.each([
    ['Introduction and Goals', 'introduction-and-goals'],
    ['  Risks & Technical Debt! ', 'risks-technical-debt'],
    ['Qualitätsanforderungen', 'qualitatsanforderungen'],
    ['***', ''],
    ['a'.repeat(61), 'a'.repeat(60)],
    [`${'a'.repeat(59)} b`, 'a'.repeat(59)],
  ])('derives the ID of %j', (title, id) => {
    expect(chapterIdFromTitle(title)).toBe(id)
  })
})
