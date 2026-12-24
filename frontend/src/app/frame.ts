import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { session } from '../shared/state/session'
import { tabsController } from './tabs/tabController'
import { useTabLayout } from './tabs/tabLayout'

// Where the frame with explorer and properties panel shows (US-170, design D1 of us-170-main-window): on every route of a
// session with `entity:read` and without a required action, except the pages for login, setup, password and second factor.
// On `/portal` the explorer stays and the properties panel does not show (US-175). With tabs the panel shows unless every page in view
// is a portal page, so that it does not mount and unmount between two sides; the menu bar and the window read the same value.

const FRAMELESS = new Set(['/login', '/setup', '/me/password', '/me/second-factor'])

/** Whether the path shows without panels. */
export function isFramelessPath(path: string): boolean {
  return FRAMELESS.has(path.length > 1 ? path.replace(/\/+$/, '') : path)
}

/** Whether the path belongs to the web portal, which has no properties panel. */
export function isPortalPath(path: string): boolean {
  return path === '/portal' || path.startsWith('/portal/')
}

export function useFrame() {
  const route = useRoute()
  const canRead = computed(() => (session.me?.permissions ?? []).some((entry) => entry.permission === 'entity:read'))
  const framed = computed(() => session.me !== undefined && canRead.value && !session.me.requiredAction && !isFramelessPath(route?.path ?? '/'))
  const { shownKeys } = useTabLayout(tabsController(useRouter()))
  const hasProperties = computed(() => framed.value && !(shownKeys.value.length > 0 ? shownKeys.value.every(isPortalPath) : isPortalPath(route?.path ?? '/')))
  return { framed, hasProperties }
}
