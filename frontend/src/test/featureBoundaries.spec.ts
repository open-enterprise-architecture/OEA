import { readdirSync, readFileSync } from 'node:fs'
import { dirname, join, posix, relative } from 'node:path'
import { fileURLToPath } from 'node:url'
import { describe, expect, it } from 'vitest'

/** A relative import of a file under `shared/` that points into `features/` or `app/`. */
interface Violation {
  file: string
  specifier: string
}

/** `import … from`, bare `import 'x'`, `export … from`, dynamic `import()` and `vi.mock` / `vi.importActual` / `vi.doMock`. */
const SPECIFIER = /(?:\bfrom\s*|\bimport\s*\(?\s*|\bvi\.(?:mock|doMock|importActual)\s*\(\s*)(['"])(\.{1,2}\/[^'"]*)\1/g

/**
 * Lists the relative imports of the given files (paths relative to `src/`, posix) that resolve into `features/` or
 * `app/`. Only files under `shared/` are checked: `shared/` never imports a feature or the app shell (design D1 rule 3).
 */
export function sharedBoundaryViolations(files: { path: string; content: string }[]): Violation[] {
  const violations: Violation[] = []
  for (const { path, content } of files) {
    if (!path.startsWith('shared/')) continue
    for (const match of content.matchAll(SPECIFIER)) {
      const specifier = match[2]!
      const resolved = posix.normalize(posix.join(posix.dirname(path), specifier))
      if (resolved.startsWith('features/') || resolved.startsWith('app/')) violations.push({ file: path, specifier })
    }
  }
  return violations
}

/**
 * Lists the relative imports of files under `features/` that resolve into `app/`: the app shell puts the features together
 * and no feature imports it (design D8 of us-170-main-window). A feature hands its content to the frame through the injected
 * host of the properties panel or through the selection in `shared/state/selection.ts`.
 */
export function appImportViolations(files: { path: string; content: string }[]): Violation[] {
  const violations: Violation[] = []
  for (const { path, content } of files) {
    if (!path.startsWith('features/')) continue
    for (const match of content.matchAll(SPECIFIER)) {
      const specifier = match[2]!
      if (posix.normalize(posix.join(posix.dirname(path), specifier)).startsWith('app/')) violations.push({ file: path, specifier })
    }
  }
  return violations
}

function sourceFiles(directory: string): string[] {
  return readdirSync(directory, { withFileTypes: true }).flatMap((entry) => {
    const path = join(directory, entry.name)
    if (entry.isDirectory()) return sourceFiles(path)
    return /\.(ts|vue)$/.test(entry.name) ? [path] : []
  })
}

describe('shared/ never imports a feature or the app shell', () => {
  it('finds no such import in the real src/shared', () => {
    const src = join(dirname(fileURLToPath(import.meta.url)), '..')
    const files = sourceFiles(join(src, 'shared')).map((file) => ({
      path: relative(src, file).split('\\').join('/'),
      content: readFileSync(file, 'utf8'),
    }))
    expect(files.length).toBeGreaterThan(0)
    expect(sharedBoundaryViolations(files)).toEqual([])
  })

  it('accepts imports inside shared/', () => {
    expect(sharedBoundaryViolations([{ path: 'shared/api/x.ts', content: "import { session } from '../state/session'" }])).toEqual([])
  })

  it.each([
    ['a value import', "import { list } from '../../features/catalog/api/catalogs'", '../../features/catalog/api/catalogs'],
    ['a type import', "import type { Catalog } from '../../features/catalog/api/catalogs'", '../../features/catalog/api/catalogs'],
    ['a re-export', "export { list } from '../../features/catalog/api/catalogs'", '../../features/catalog/api/catalogs'],
    ['a dynamic import', "const App = () => import('../../app/App.vue')", '../../app/App.vue'],
    ['vi.mock', "vi.mock('../../features/catalog/api/catalogs', () => ({}))", '../../features/catalog/api/catalogs'],
    ['a bare import', "import '../../app/App.vue'", '../../app/App.vue'],
  ])('reports %s with file and specifier', (_name, content, specifier) => {
    expect(sharedBoundaryViolations([{ path: 'shared/api/x.ts', content }])).toEqual([{ file: 'shared/api/x.ts', specifier }])
  })

  it('does not report a sibling folder that only starts with "features", or test/', () => {
    const content = "import { a } from '../../features-legacy/x'\nimport { b } from '../../test/fetch'"
    expect(sharedBoundaryViolations([{ path: 'shared/api/x.ts', content }])).toEqual([])
  })

  it('does not check files outside shared/', () => {
    const content = "import App from '../../app/App.vue'"
    expect(sharedBoundaryViolations([{ path: 'features/system/pages/x.ts', content }])).toEqual([])
  })
})

function realFiles(folder: string) {
  const src = join(dirname(fileURLToPath(import.meta.url)), '..')
  return sourceFiles(join(src, folder)).map((file) => ({ path: relative(src, file).split('\\').join('/'), content: readFileSync(file, 'utf8') }))
}

// design D8 of us-170-main-window
describe('the layout and the selection of the frame import nothing from features or the app shell', () => {
  it('finds no such import in shared/layout and shared/state/selection.ts', () => {
    const files = realFiles('shared').filter((file) => file.path.startsWith('shared/layout/') || file.path === 'shared/state/selection.ts')
    expect(files.map((file) => file.path)).toEqual(expect.arrayContaining(['shared/layout/panelLayout.ts', 'shared/layout/PanelResizer.vue', 'shared/layout/propertiesHost.ts', 'shared/state/selection.ts']))
    expect(sharedBoundaryViolations(files)).toEqual([])
  })

  it.each([
    ['shared/layout/panelLayout.ts', "import { menu } from '../../app/menu'", '../../app/menu'],
    ['shared/layout/PanelResizer.vue', "import { x } from '../../features/diagram/api/diagrams'", '../../features/diagram/api/diagrams'],
    ['shared/state/selection.ts', "import type { Catalog } from '../../features/catalog/api/catalogs'", '../../features/catalog/api/catalogs'],
    ['shared/state/selection.ts', "import { frame } from '../../app/frame'", '../../app/frame'],
  ])('reports the violating example in %s', (path, content, specifier) => {
    expect(sharedBoundaryViolations([{ path, content }])).toEqual([{ file: path, specifier }])
  })
})

describe('no feature imports the app shell', () => {
  it('finds no such import in the real src/features', () => {
    const files = realFiles('features')
    expect(files.length).toBeGreaterThan(0)
    expect(appImportViolations(files)).toEqual([])
  })

  it.each([
    ['a value import', "import { MENU_GROUPS } from '../../../app/menu'", '../../../app/menu'],
    ['a type import', "import type { Frame } from '../../../app/frame'", '../../../app/frame'],
    ['a dynamic import', "const Frame = () => import('../../../app/MainWindow.vue')", '../../../app/MainWindow.vue'],
    ['vi.mock', "vi.mock('../../../app/frame', () => ({}))", '../../../app/frame'],
  ])('reports %s with file and specifier', (_name, content, specifier) => {
    expect(appImportViolations([{ path: 'features/catalog/pages/X.vue', content }])).toEqual([{ file: 'features/catalog/pages/X.vue', specifier }])
  })

  it('accepts imports of shared/ and of the own feature, and does not check other folders', () => {
    const content = "import { select } from '../../../shared/state/selection'\nimport x from '../state/y'"
    expect(appImportViolations([{ path: 'features/catalog/pages/X.vue', content }])).toEqual([])
    expect(appImportViolations([{ path: 'app/MainWindow.vue', content: "import { a } from './menu'" }])).toEqual([])
    expect(appImportViolations([{ path: 'features/a/x.ts', content: "import { b } from '../../app-legacy/z'" }])).toEqual([])
  })
})
