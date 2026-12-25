import { computed } from 'vue'
import { useRoute } from 'vue-router'
import { session } from '../shared/state/session'

// Where the frame with explorer, properties panel and log shows (US-170, design D1 of us-170-main-window; design D3 of us-175-portal-frame):
// on every route of a session with `entity:read` or `portal:read` and without a required action, except the pages for login, setup,
// password and second factor. The properties panel shows on every page with the frame, portal pages included; the log needs
// `entity:read`. A session with `portal:read` only gets the portal's own explorer and panel (`isPortalSession`).

const FRAMELESS = new Set(['/login', '/setup', '/me/password', '/me/second-factor'])

/** Whether the path shows without panels. */
export function isFramelessPath(path: string): boolean {
  return FRAMELESS.has(path.length > 1 ? path.replace(/\/+$/, '') : path)
}

export function useFrame() {
  const route = useRoute()
  const permissions = computed(() => new Set((session.me?.permissions ?? []).map((entry) => entry.permission)))
  const framed = computed(
    () =>
      session.me !== undefined &&
      (permissions.value.has('entity:read') || permissions.value.has('portal:read')) &&
      !session.me.requiredAction &&
      !isFramelessPath(route?.path ?? '/'),
  )
  const hasProperties = framed
  const hasLog = computed(() => framed.value && permissions.value.has('entity:read'))
  return { framed, hasProperties, hasLog }
}
