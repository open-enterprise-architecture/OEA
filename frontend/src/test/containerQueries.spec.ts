import { describe, expect, it } from 'vitest'

// design D1 of us-170-main-window: content shown in the work area follows the width of the work area, not of the window. It uses
// container queries (`@3xl:`), never the breakpoints of the window (`sm:`, `md:`, `lg:`, `xl:`, `2xl:`) and never `min-h-screen`.
// The exceptions are named with their reason; a file not listed here that uses one fails.

const WINDOW_UTILITY = /(?<![@\w-])((?:2xl|xl|lg|md|sm):[\w[\]\-./:]+|min-h-screen|h-screen)/g

/** Files that may use a window breakpoint, with the reason. */
const EXCEPTIONS: Record<string, string> = {
  // dialogs, modals and slideovers are placed over the window, not in the work area: their width is a window width
  'features/catalog/pages/CatalogPage.vue': 'UModal dialogs',
  'features/metamodel/components/PropertyDialog.vue': 'UModal dialog',
  'features/metamodel/components/MetatypeDialog.vue': 'UModal dialog',
  'features/metamodel/components/DocumentCollectionsSection.vue': 'class of a UModal',
  'features/metamodel/components/DocumentCollectionDialog.vue': 'UModal dialog',
  'features/entity/components/RestoreEntityModal.vue': 'UModal dialog',
  'features/entity/components/PartialRestoreWizard.vue': 'UModal dialog',
  'features/entity/components/EntityDetailsModal.vue': 'UModal dialog',
  'features/documentation/components/DrawioEditorModal.vue': 'full-screen modal',
  // pages outside the frame (no panels, no work area): they fill the window
  'features/identity/pages/LoginPage.vue': 'outside the frame',
  'features/identity/pages/SetupPage.vue': 'outside the frame',
  'features/identity/pages/ChangePasswordPage.vue': 'outside the frame',
}

const sources = import.meta.glob('../**/*.vue', { query: '?raw', import: 'default', eager: true }) as Record<string, string>

function used(source: string): string[] {
  return [...source.matchAll(WINDOW_UTILITY)].map((match) => match[1]!)
}

describe('breakpoints of the window in content of the work area', () => {
  const files = Object.entries(sources)
    .map(([path, source]) => [path.replace('../', ''), source] as const)
    .filter(([path]) => !path.startsWith('screens/'))

  it('finds the sources', () => {
    expect(files.length).toBeGreaterThan(100)
  })

  it.each(files.filter(([path]) => !(path in EXCEPTIONS)))('uses no window breakpoint and no min-h-screen: %s', (_path, source) => {
    expect(used(source)).toEqual([])
  })

  it.each(Object.keys(EXCEPTIONS))('lists %s only while it still uses one', (path) => {
    const entry = files.find(([candidate]) => candidate === path)
    expect(entry, `${path} exists`).toBeDefined()
    expect(used(entry![1]).length, `${path} uses a window breakpoint, else remove it from the list`).toBeGreaterThan(0)
  })

  it('recognizes the classes it forbids and leaves the container queries alone', () => {
    expect(used('<div class="p-2 md:flex-row lg:w-80 min-h-screen">')).toEqual(['md:flex-row', 'lg:w-80', 'min-h-screen'])
    expect(used('<div class="@3xl:flex-row @xl:p-8 hover:bg-x sm-thing">')).toEqual([])
  })
})
