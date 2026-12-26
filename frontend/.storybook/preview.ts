import UApp from '@nuxt/ui/components/App.vue'
import ui from '@nuxt/ui/vue-plugin'
import { setup, type Preview } from '@storybook/vue3-vite'
import { createMemoryHistory, createRouter } from 'vue-router'
import EntityDetailsModal from '../src/features/entity/components/EntityDetailsModal.vue'
import { detailsState } from '../src/shared/state/entityDetails'
import { i18n, setLanguage } from '../src/i18n'
import { clearLabels } from '../src/i18n/labels'
import { resetCapabilities } from '../src/features/documentation/state/rendering/capabilities'
import { resetSpellScheduler } from '../src/features/documentation/state/spellScheduler'
import { GRID_STORAGE_KEY, reloadGridPrefs } from '../src/features/diagram/state/gridPrefs'
import { createOfflineStore, useOfflineStore } from '../src/features/diagram/offline/offlineStore'
import '../src/style.css'

setup((app) => {
  // every path matches, so that links of the screens resolve without a route table
  app.use(createRouter({ history: createMemoryHistory(), routes: [{ path: '/:path(.*)*', component: { render: () => null } }] }))
  app.use(ui)
  // screen images stay in English (design D7 of us-140-dynamic-labels)
  setLanguage('en')
  app.use(i18n)
})

const preview: Preview = {
  parameters: {
    // Accessibility violations fail the story test run (ADR-031)
    a11y: { test: 'error' },
  },
  // UApp provides toasts, tooltips and overlays; runtime templates do not see auto-imported components
  decorators: [
    () => {
      // every story starts in English without metamodel labels; a story may switch the language
      setLanguage('en')
      clearLabels()
      // the capabilities and the spell checking scheduler are read again by every story (us-082-spell-checking-text-fields)
      resetCapabilities()
      resetSpellScheduler()
      // the grid of the canvas is shown at the start of every story: the choice of a story is kept on the device (US-121)
      localStorage.removeItem(GRID_STORAGE_KEY)
      reloadGridPrefs()
      // every story gets its own device store of offline changes, so that a record kept by one story is not read by another (US-164)
      const tab = crypto.randomUUID()
      useOfflineStore(createOfflineStore({ database: `oea-offline-story-${tab}`, storage: { getItem: () => tab, setItem: () => undefined } }))
      // the one details modal of the application (SCR-012), opened by "Show details" in every story
      detailsState.stack = []
      detailsState.fetchFn = undefined
      // the work area of the main window is the container of the container queries of the pages (design D1 of us-170-main-window)
      return { components: { UApp, EntityDetailsModal }, template: '<UApp><div class="@container"><story /></div><EntityDetailsModal /></UApp>' }
    },
  ],
}

export default preview
