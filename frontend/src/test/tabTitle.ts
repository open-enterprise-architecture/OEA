import { config } from '@vue/test-utils'
import { TAB_CONTEXT, type TabContext } from '../shared/workspace/tabContext'

/**
 * A tab around every page mounted until `restore()`: it records the titles the page gives its tab (US-173, design D3 of
 * us-173-work-area-tabs). The page is mounted by the helper of its own spec, which needs no change for it.
 */
export function fakeTab() {
  const titles: string[] = []
  const context: TabContext = { register: () => () => undefined, setTitle: (title) => titles.push(title) }
  const before = config.global.provide
  config.global.provide = { ...before, [TAB_CONTEXT as symbol]: context }
  return {
    titles,
    /** the title the tab has now */
    get title() {
      return titles[titles.length - 1]
    },
    restore() {
      config.global.provide = before
    },
  }
}
