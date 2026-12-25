import { nextTick, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { announceJump, endField, focusField, jumpState, type FieldRequest } from './jump'

// What a panel does for the request of the log (US-172, design D8 of us-172-message-log): once it shows the entity of the request and
// has read it, it puts the cursor in the field, or says why it could not. The request ends with the answer.
export interface FieldRequestHost {
  /** the element of the panel; its heading is the target when the field is gone */
  root: () => HTMLElement | undefined
  /** whether the panel shows the entity of the request */
  matches: (request: FieldRequest) => boolean
  /** `loading` until the panel has read the entity; `gone` for an entity that no longer exists */
  state: () => 'loading' | 'ready' | 'failed' | 'gone'
  /** whether the entity is deleted */
  deleted: () => boolean
  /** the reason a field cannot be changed, where there is one */
  readOnlyReason: () => string | undefined
  /** the elements a panel has once its form is drawn, so that the watch runs again */
  tick: () => unknown
}

export function useFieldRequest(host: FieldRequestHost): void {
  const { t } = useI18n()
  watch(
    () => [jumpState.field, host.state(), host.tick()] as const,
    async ([request]) => {
      if (!request || !host.matches(request)) return
      const state = host.state()
      if (state === 'loading') return
      await nextTick()
      const root = host.root()
      if (!root || jumpState.field?.token !== request.token) return
      if (state === 'gone' || host.deleted()) {
        announceJump(t('messageLog.jump.notAvailable'))
        root.focus()
      } else if (state === 'failed') {
        root.focus()
      } else {
        const outcome = focusField(root, request.field)
        if (outcome === 'missing') {
          announceJump(t('messageLog.jump.fieldGone'))
          root.focus()
        } else if (outcome === 'read-only') {
          announceJump(host.readOnlyReason() ?? t('messageLog.jump.readOnly'))
        } else {
          announceJump('')
        }
      }
      endField(request.token)
    },
    { immediate: true, flush: 'post' },
  )
}
