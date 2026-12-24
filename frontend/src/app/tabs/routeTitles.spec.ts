import { describe, expect, it } from 'vitest'
import de from '../../i18n/de.json'
import en from '../../i18n/en.json'
import { router } from '../../router'

// design D3 of us-173-work-area-tabs: every route has a title in both languages, which names its tab until the page knows its own name

function text(bundle: unknown, key: string): unknown {
  return key.split('.').reduce<unknown>((value, part) => (typeof value === 'object' && value !== null ? (value as Record<string, unknown>)[part] : undefined), bundle)
}

describe('titles of the routes', () => {
  const routes = router.getRoutes().filter((route) => route.name)

  it('has routes to check', () => {
    expect(routes.length).toBeGreaterThanOrEqual(36)
  })

  it.each(routes.map((route) => [String(route.name), route.meta.title as string | undefined]))('the route %s has a title in English and German', (_name, title) => {
    expect(title).toBeTruthy()
    expect(typeof text(en, title!)).toBe('string')
    expect(typeof text(de, title!)).toBe('string')
    expect(text(en, title!)).not.toBe('')
    expect(text(de, title!)).not.toBe('')
  })
})
