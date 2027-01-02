import { describe, expect, it } from 'vitest'

// design D7, D6 and D8 of us-173-work-area-tabs: rules for the sources of the features, which the browser cannot show in a unit test
// (two pages of a kind in one document, listeners of a page in the background). Each rule has a violating example.

const sources = import.meta.glob(['../../features/**/*.{vue,ts}', '!../../features/**/*.spec.ts', '!../../features/**/*.stories.ts'], { query: '?raw', import: 'default', eager: true }) as Record<string, string>
const specs = import.meta.glob('../../features/**/*.spec.ts', { query: '?raw', import: 'default', eager: true }) as Record<string, string>
const router = (import.meta.glob('../../router/index.ts', { query: '?raw', import: 'default', eager: true }) as Record<string, string>)['../../router/index.ts']!
const files = Object.entries(sources).map(([path, text]) => [path.replace('../../', ''), text] as const)

/** Fixed `id` attributes in a template: two pages of a kind in the document would repeat them. Bound ones (`:id`) and the handles of Vue Flow are fine. */
export function fixedIds(text: string): string[] {
  const template = text.includes('<template>') ? text.slice(text.indexOf('<template>')) : text
  return [...template.matchAll(/(?<![:\w-])id="([^"]+)"/g)].map((match) => match[1]!).filter((id) => !['left', 'right', 'top', 'bottom'].includes(id))
}
export const routeGuards = (text: string) => [...text.matchAll(/\b(onBeforeRouteLeave|onBeforeRouteUpdate)\b/g)].map((match) => match[1]!)
export const documentLookups = (text: string) => [...text.matchAll(/document\.(getElementById|querySelector|querySelectorAll)(?:<[^>]*>)?\(([^)]*)\)/g)].map((match) => match[0])
export const globalListeners = (text: string) => [...text.matchAll(/\b(document|window)\.addEventListener\('([a-z]+)'/g)].map((match) => `${match[1]}:${match[2]}`)

/** The listeners on `document` and `window` that pages are allowed to keep, each with the reason it is no problem in the background. */
const ALLOWED_LISTENERS: Record<string, string> = {
  'features/dashboard/components/DashboardGrid.vue': 'pointer events only between a press inside the grid and its release',
  'features/diagram/components/ConnectionEdges.vue': 'pointer events only between a press on a bend and its release',
  'features/diagram/components/DiagramCanvas.vue': 'click closes the menu; keydown and blur check "in view" (design D7)',
  'features/catalog/components/CatalogCellEditor.vue': 'pointerdown and focusin outside the open cell save it, also from the panels (US-190), removed when the cell closes',
  'features/documentation/components/DrawioEditorModal.vue': 'message of the editor frame while its modal is open',
  'features/documentation/components/DrawioBlock.vue': 'message of its own frame, checked by source',
  'features/documentation/state/drawio/connectionTest.ts': 'message of a frame it created, removed at the end',
  'features/solution/offline/host.ts': 'online event of the browser starts the merge of kept changes (US-169), added and removed with the main window',
  'features/documentation/offline/documentHost.ts': 'online event and visibilitychange of the browser start the transfer of kept chapters (US-179), added and removed with the main window',
  'features/documentation/offline/chapterKeeping.ts': 'visibilitychange, pagehide and pageshow of the browser: the open chapter is written when the tab is hidden or goes into the back-forward cache (US-179), removed with the page',
  'features/documentation/state/useDocumentCollaboration.ts': 'visibilitychange of the browser: a document in a hidden tab leaves after 60 s and joins again (US-178), removed with the page',
  'features/notification/components/NotificationBell.vue': 'visibilitychange of the browser, in the menu bar, no page',
}
/** Lookups on the whole document that pages are allowed to keep. */
const ALLOWED_LOOKUPS: Record<string, string> = {
  'features/documentation/state/mermaid.ts': 'removes the temporary element mermaid renders into, by a counter ID',
  'features/continuum/components/TrmTree.vue': 'focuses a row of the tree by a test ID after it was rendered, within the single tree of the page in use',
  'features/diagram/components/DiagramCanvas.vue': 'looks in the page of the canvas first (design D7)',
}

describe('fixed IDs (D7)', () => {
  it('finds a fixed id and ignores bound ones and handles', () => {
    expect(fixedIds('<template><h2 id="a" class="b"/><h2 :id="ids.a"/><Handle id="left"/></template>')).toEqual(['a'])
  })
  it.each(files.map(([path, text]) => [path, text]))('%s has none', (_path, text) => {
    expect(fixedIds(text)).toEqual([])
  })
})

describe('route guards in pages (D6)', () => {
  it('finds them', () => {
    expect(routeGuards("import { onBeforeRouteLeave } from 'vue-router'\nonBeforeRouteLeave(() => true)")).toEqual(['onBeforeRouteLeave', 'onBeforeRouteLeave'])
  })
  it('no feature uses them: they register nothing in a tab; the page uses useUnsavedInputs', () => {
    expect(files.flatMap(([path, text]) => routeGuards(text).map((guard) => `${path}: ${guard}`))).toEqual([])
  })
})

describe('lookups on the document (D7)', () => {
  it('finds them', () => {
    expect(documentLookups("const a = document.getElementById('x'); document.querySelector('.y')")).toHaveLength(2)
  })
  it('only the listed ones remain', () => {
    const found = files.filter(([, text]) => documentLookups(text).length > 0).map(([path]) => path)
    expect(found.filter((path) => !(path in ALLOWED_LOOKUPS))).toEqual([])
    expect(Object.keys(ALLOWED_LOOKUPS).filter((path) => !found.includes(path))).toEqual([])
  })
})

describe('listeners on document and window (D7)', () => {
  it('finds them', () => {
    expect(globalListeners("document.addEventListener('keydown', f); window.addEventListener('blur', g)")).toEqual(['document:keydown', 'window:blur'])
  })
  it('only the listed ones remain, and a list entry that no longer applies is removed', () => {
    const found = files.filter(([, text]) => globalListeners(text).length > 0).map(([path]) => path)
    expect(found.filter((path) => !(path in ALLOWED_LISTENERS))).toEqual([])
    expect(Object.keys(ALLOWED_LISTENERS).filter((path) => !found.includes(path))).toEqual([])
  })
  it('names a reason for every entry', () => {
    expect(Object.values(ALLOWED_LISTENERS).every((reason) => reason.length > 10)).toBe(true)
  })
})

describe('a page with no frame (the landmark)', () => {
  it('has no `main` element: the work area is the one landmark', () => {
    expect(files.filter(([path, text]) => path.includes('/pages/') && /<main[\s>]/.test(text)).map(([path]) => path)).toEqual([])
  })
})

describe('the forms that ask before they are lost (D6)', () => {
  /** The inventory of task 2.3: every form of a page outside a dialog that has a notion of "changed". */
  const REGISTERED = [
    'features/system/pages/SystemSettingsPage.vue',
    'features/system/components/SpellCheckingSection.vue',
    'features/system/components/CollaborationVersionsSection.vue',
    'features/system/components/FourEyesApprovalSection.vue',
    'features/system/components/PortalReleaseSection.vue',
    'features/access/components/HistoryVisibilitySection.vue',
    'features/access/components/PersonLinkMappingSection.vue',
    'features/access/pages/OverrideRolesPage.vue',
    'features/metamodel/components/TranslationsSection.vue',
    'features/metamodel/components/LineageModelSection.vue',
    'features/metamodel/components/ContinuumModelSection.vue',
    'features/metamodel/components/OrganizationModelSection.vue',
    'features/documentation/pages/EntityDocumentationPage.vue',
    'features/diagram/pages/DiagramPage.vue',
  ]
  it.each(REGISTERED)('%s registers its inputs', (path) => {
    const text = sources[`../../${path}`]!
    expect(text).toContain('useUnsavedInputs(')
    expect(text).toMatch(/useUnsavedInputs\(\{ dirty: /)
  })
})

describe('refresh when shown (D8)', () => {
  /** Pages that read once on mount and have neither a live view nor `useRefreshWhenShown`, with the reason (design D8); the rest are tasks left open. */
  const EXCEPTIONS: Record<string, string> = {
    'DiagramPage.vue': 'its session reads on `resume`',
    'ProfilePage.vue': 'a form only',
    'ContinuumImportPage.vue': 'the results of an import',
    'LoginPage.vue': 'without the frame',
    'SetupPage.vue': 'without the frame',
    'SecondFactorPage.vue': 'without the frame',
    'ChangePasswordPage.vue': 'without the frame',
  }
  const pages = files.filter(([path]) => /\/pages\/[A-Za-z]+Page\.vue$/.test(path))

  it('knows every page', () => {
    expect(pages.length).toBe(42)
  })
  it('names every page that neither reads again when shown nor has a reason', () => {
    const missing = pages.filter(([, text]) => !/useLiveView|useRefreshWhenShown/.test(text)).map(([path]) => path.split('/').pop()!).filter((name) => !(name in EXCEPTIONS))
    expect(missing.sort()).toEqual([])
  })
  it('has no exception that is no longer needed', () => {
    for (const name of Object.keys(EXCEPTIONS)) {
      const text = pages.find(([path]) => path.endsWith(`/${name}`))?.[1] ?? ''
      expect(/useLiveView|useRefreshWhenShown/.test(text) && name !== 'DiagramPage.vue', name).toBe(false)
    }
  })
})

// design D3: the tab of a page of one object is named after the object, so that two catalogs can be told apart. A route with a
// parameter names its tab in the page; each page has a behavior test in its own spec, which this table points to.
describe('the title of the tab of every route with a parameter (design D3)', () => {
  /** route name -> [spec of the page, text of the test that checks the name] */
  const TITLE_TESTS: Record<string, [string, string]> = {
    catalog: ['features/catalog/pages/CatalogPage.spec.ts', 'CatalogPage names its tab'],
    dashboard: ['features/dashboard/pages/DashboardPage.spec.ts', 'DashboardPage names its tab'],
    diagram: ['features/diagram/pages/DiagramPage.spec.ts', 'names its tab after the diagram'],
    'portal-catalog': ['features/portal/pages/PortalCatalogPage.spec.ts', 'PortalCatalogPage names its tab'],
    'portal-dashboard': ['features/portal/pages/PortalDashboardPage.spec.ts', 'PortalDashboardPage names its tab'],
    'portal-diagram': ['features/portal/pages/PortalDiagramPage.spec.ts', 'PortalDiagramPage names its tab'],
    'portal-entity': ['features/portal/pages/PortalEntityPage.spec.ts', 'PortalEntityPage names its tab'],
    solution: ['features/solution/pages/SolutionPage.spec.ts', 'SolutionPage names its tab'],
    'solution-diff': ['features/solution/pages/SolutionDiffPage.spec.ts', 'SolutionDiffPage names its tab'],
    'entity-history': ['features/entity/pages/EntityHistoryPage.spec.ts', 'EntityHistoryPage names its tab'],
    'delta-history': ['features/entity/pages/ProposedEntityHistoryPage.spec.ts', 'ProposedEntityHistoryPage names its tab'],
    'entity-documentation': ['features/documentation/pages/EntityDocumentationPage.spec.ts', 'names its tab "<collection>: <entity>"'],
    'solution-entity-documentation': ['features/documentation/pages/EntityDocumentationPage.solution.spec.ts', 'names its tab'],
    'solution-delta-documentation': ['features/documentation/pages/EntityDocumentationPage.solution.spec.ts', 'a proposed entity'],
    'solution-document': ['features/documentation/pages/EntityDocumentationPage.plateau.spec.ts', 'the tab of a document by its ID'],
    'documentation-conflicts': ['features/documentation/pages/DocumentationConflictsPage.spec.ts', 'DocumentationConflictsPage names its tab'],
    person: ['features/access/pages/PersonPage.spec.ts', 'PersonPage names its tab'],
    'kept-texts': ['features/documentation/pages/KeptTextsPage.spec.ts', 'KeptTextsPage names its tab'],
  }
  /** Routes with a parameter that keep the name of the menu entry, each with its reason. */
  const MENU_NAME: Record<string, string> = {
    metamodel: 'one page for every section of the metamodel; the menu entry names it (design D3)',
  }

  const parameterized = [...router.matchAll(/path:\s*'([^']*:[^']*)',\s*name:\s*'([^']+)'/g)].map((match) => match[2]!)
  const multiline = [...router.matchAll(/path:\s*'([^']*:[^']*)',\s*name:\s*'([^']+)'/g)].length
  const specText = (file: string) => Object.entries(specs).find(([path]) => path.endsWith(file.replace('features/', '')))?.[1]

  it('finds the routes with a parameter', () => {
    expect(multiline).toBeGreaterThan(10)
    expect(parameterized).toContain('catalog')
  })

  it.each(Object.entries(TITLE_TESTS))('the page of the route %s has a test that it names its tab', (_route, [file, text]) => {
    expect(specText(file), file).toBeDefined()
    expect(specText(file)).toContain(text)
  })

  it('names every route with a parameter in the table, or gives the reason it keeps the menu name', () => {
    const known = new Set([...Object.keys(TITLE_TESTS), ...Object.keys(MENU_NAME)])
    expect(parameterized.filter((name) => !known.has(name))).toEqual([])
  })
})
