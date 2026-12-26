import { computed, onBeforeUnmount, ref, shallowRef, watch } from 'vue'
import { usePageInView } from '../../../shared/workspace/inView'
import { persons } from '../../../shared/presence/presenceClient'
import { DocumentConnection, HIDDEN_LEAVE_MS, type ConnectionOptions } from '../collab/connection'

// The connection of the open document for the page (design D1, D8 and D9 of us-178-document-co-editing): opens when the page
// has a document and the instance offers the collaboration, leaves after 60 s in a hidden tab unless own changes are not
// saved, and always leaves with the page.

export interface UseDocumentCollaborationOptions {
  /** the path of the document's socket, or `undefined` while there is none or the page edits with "Save" */
  path: () => string | undefined
  createSocket?: ConnectionOptions['createSocket']
  location?: ConnectionOptions['location']
  /** the wait before a hidden tab leaves; tests shorten it */
  hiddenMs?: number
}

export function useDocumentCollaboration(options: UseDocumentCollaborationOptions) {
  const connection = shallowRef<DocumentConnection>()
  /** raised whenever the connection or one of its sessions changed, so that computed values follow the plain objects */
  const tick = ref(0)
  let hiddenTimer: ReturnType<typeof setTimeout> | undefined
  let left = false
  const inView = usePageInView()
  const away = () => !inView.value || (typeof document !== 'undefined' && document.visibilityState === 'hidden')
  const hiddenMs = options.hiddenMs ?? HIDDEN_LEAVE_MS

  function open(path: string | undefined) {
    connection.value?.close()
    connection.value = undefined
    left = false
    clearTimeout(hiddenTimer)
    if (!path) return
    const next = new DocumentConnection({ path, location: options.location, createSocket: options.createSocket, onChange: () => tick.value++ })
    connection.value = next
    next.open()
    if (away()) leaveLater()
  }

  function leaveLater() {
    clearTimeout(hiddenTimer)
    hiddenTimer = setTimeout(() => {
      const current = connection.value
      // own changes that are not saved keep the connection: it is the only way to save them
      if (current?.unsaved()) return leaveLater()
      current?.leave()
      left = true
      tick.value++
    }, hiddenMs)
  }

  function onVisibility() {
    if (away()) {
      if (!left) leaveLater()
      return
    }
    clearTimeout(hiddenTimer)
    hiddenTimer = undefined
    if (left) {
      left = false
      connection.value?.open()
      tick.value++
    }
  }

  watch(options.path, open, { immediate: true })
  watch(inView, onVisibility)
  if (typeof document !== 'undefined') document.addEventListener('visibilitychange', onVisibility)
  onBeforeUnmount(() => {
    clearTimeout(hiddenTimer)
    if (typeof document !== 'undefined') document.removeEventListener('visibilitychange', onVisibility)
    connection.value?.close()
    connection.value = undefined
  })

  /** One entry per person; empty without a live connection. */
  const people = computed(() => {
    void tick.value
    const state = connection.value?.state
    return state && state.status === 'live' ? persons(state.participants.map((participant) => ({ ...participant, focus: null })), state.selfId) : []
  })

  return { connection, tick, people }
}
