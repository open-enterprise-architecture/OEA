import { reactive } from 'vue'

// Whether the browser reports a connection (`online` and `offline` events of the window), for pages that disable what needs one (US-179: "Resolve"
// of the list of kept texts). The state of the live stream (`live.interrupted`) is the app's own view; this is the browser's.

export const connection = reactive({ online: typeof navigator === 'undefined' || navigator.onLine !== false })

if (typeof window !== 'undefined') {
  window.addEventListener('online', () => (connection.online = true))
  window.addEventListener('offline', () => (connection.online = false))
}
