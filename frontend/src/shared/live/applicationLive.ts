// The stream of the application (design D6 and D7 of us-167-live-views): started when a person or the admin account is
// signed in, closed on logout. It handles the events that concern no single view: the end of the session, changed
// access and changed labels.
import { watch } from 'vue'
import { labels, reloadLabelsInBackground } from '../../i18n/labels'
import { refreshSession, session } from '../state/session'
import { backgroundFetch } from './backgroundFetch'
import { onLive, startLive, stopLive } from './live'
import type { ContractLocale } from '../api/client'

/** The key that names lock and channel: the type and ID of the principal, so another person never shares events. */
export function principalKey(me: NonNullable<typeof session.me>): string {
  return `${me.principal.principalType}:${me.principal.id ?? 'admin'}`
}

/** Connects the stream to the session of the application; call once in the root component. */
export function useApplicationLive(fetchFn?: typeof fetch) {
  const off = onLive((event) => {
    if (event.type === 'access_changed') {
      void refreshSession(backgroundFetch(fetchFn))
    } else if (event.type === 'i18n_invalidated' && labels.locale && event.locale === labels.locale) {
      void reloadLabelsInBackground(event.locale as ContractLocale, fetchFn)
    } else if (event.type === 'metamodel_updated' && labels.locale) {
      // an added or removed value of an enumeration and an imported package change the label bundle (US-172, design D9): one conditional read
      void reloadLabelsInBackground(labels.locale as ContractLocale, fetchFn)
    }
  })
  watch(
    () => (session.me ? principalKey(session.me) : undefined),
    (key) => {
      if (key) {
        startLive({
          principalKey: key,
          fetchFn,
          onEnd(reason) {
            if (reason === 'session-ended' || reason === 'unauthorized') {
              // the session is over: the next read of the identity shows the login
              void refreshSession(fetchFn)
            }
          },
        })
      } else {
        stopLive()
      }
    },
    { immediate: true },
  )
  return off
}
