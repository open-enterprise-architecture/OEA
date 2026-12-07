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
