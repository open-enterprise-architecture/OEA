<script lang="ts">
import type { InjectionKey } from 'vue'

/** Provided as `false` by the portal pages, which have no "Show details" (design D2 of us-066-lineage-view). */
export const ENTITY_DETAILS_ENABLED: InjectionKey<boolean> = Symbol('entity-details-enabled')

/**
 * Provided as `true` by the portal pages that link entity names to the portal view of the entity (SCR-051, design D3 of
 * us-071-portal-entity-view): the name is then a link to `/portal/entities/{id}` instead of the plain name. Without the
 * key the name behaves as before.
 */
export const PORTAL_ENTITY_LINK: InjectionKey<boolean> = Symbol('portal-entity-link')
</script>

<script setup lang="ts">
import { computed, inject, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { routerKey } from 'vue-router'
import { detailsState, useEntityDetails, type SolutionContext } from '../state/entityDetails'
import { isDeletionPending } from '../state/pendingDeletion'

// The name of an entity with its context menu (SCR-012, design D2 of us-066-lineage-view): a right click, Shift+F10
// or the context menu key on the focused name offers "Show details" and, for an element, "Show lineage"; callers add
// entries of their own. In a solution the details open in the state of the solution, a proposed entity by its delta.
// The portal turns the menu off, so that its pages show the plain name.

interface MenuEntry {
  label: string
  icon?: string
  onSelect: () => void
}

defineOptions({ inheritAttrs: false })

const props = withDefaults(
  defineProps<{
    entityId?: number
    /** the delta `new` of a proposed entity in a solution */
    deltaId?: string
    name: string
    /** a connection has no lineage */
    connection?: boolean
    /** `false` leaves "Show lineage" out, where the page offers its own entry */
    lineage?: boolean
    solution?: SolutionContext
    /** `false` shows the plain name */
    details?: boolean
    /** whether the name takes the focus itself; `false` where the slot holds a link or a button */
    focusable?: boolean
    extra?: MenuEntry[]
  }>(),
  { details: undefined, focusable: true, lineage: undefined },
)

const { t } = useI18n()
const router = inject(routerKey, undefined)
const { open, push } = useEntityDetails()
const injected = inject(ENTITY_DETAILS_ENABLED, true)
const portalLink = inject(PORTAL_ENTITY_LINK, false)
const link = computed(() => portalLink && props.entityId !== undefined && props.deltaId === undefined)
const enabled = computed(() => !link.value && (props.details ?? injected) && (props.entityId !== undefined || props.deltaId !== undefined))
const trigger = ref<HTMLElement>()
/** the deletion of the entity from the repository was chosen offline on this device and is not decided yet (US-164, design D10) */
const pending = computed(() => props.entityId !== undefined && props.deltaId === undefined && isDeletionPending(props.entityId))

const items = computed(() => {
  const entries: MenuEntry[] = [
    {
      label: t('entityDetails.show'),
      icon: 'i-lucide-info',
      onSelect: () => {
        const subject = { entityId: props.entityId, deltaId: props.deltaId, name: props.name, connection: props.connection }
        // a name inside the open modal opens its details there, with "Back"
        if (detailsState.stack.length > 0) push(subject)
        else open(subject, { opener: trigger.value ?? null, ...(props.solution ? { solution: props.solution } : {}) })
      },
    },
  ]
  if (props.lineage !== false && props.entityId !== undefined && !props.connection && props.deltaId === undefined) {
    entries.push({
      label: t('entityDetails.showLineage'),
      icon: 'i-lucide-workflow',
      onSelect: () => {
        detailsState.stack = []
        void router?.push({ path: '/lineage', query: { start: String(props.entityId) } })
      },
    })
  }
  return [...entries, ...(props.extra ?? [])]
})

/** Shift+F10 and the context menu key open the menu at the name, as a right click would. */
function keydown(event: KeyboardEvent) {
  if (!enabled.value || !(event.key === 'ContextMenu' || (event.shiftKey && event.key === 'F10'))) return
  event.preventDefault()
  const box = (event.currentTarget as HTMLElement).getBoundingClientRect()
  ;(event.currentTarget as HTMLElement).dispatchEvent(
    new MouseEvent('contextmenu', { bubbles: true, cancelable: true, clientX: box.left, clientY: box.bottom }),
  )
}
</script>

<template>
  <RouterLink v-if="link" v-bind="$attrs" :to="`/portal/entities/${entityId}`" class="underline-offset-2 hover:underline" data-testid="entity-name-link">
    <slot>{{ name }}</slot>
  </RouterLink>
  <UContextMenu v-else-if="enabled" :items="items" :ui="{ content: 'min-w-44' }">
    <span
      v-bind="$attrs"
      ref="trigger"
      data-testid="entity-name"
      :tabindex="focusable ? 0 : undefined"
      :aria-haspopup="'menu'"
      :class="pending ? 'text-muted opacity-60' : undefined"
      @keydown="keydown"
    >
      <slot>{{ name }}</slot>
      <span v-if="pending" class="ms-1 text-xs" data-testid="entity-name-pending">({{ t('diagrams.offline.deletionPending') }})</span>
    </span>
  </UContextMenu>
  <span v-else v-bind="$attrs" data-testid="entity-name-plain" :class="pending ? 'text-muted opacity-60' : undefined">
    <slot>{{ name }}</slot>
    <span v-if="pending" class="ms-1 text-xs" data-testid="entity-name-pending">({{ t('diagrams.offline.deletionPending') }})</span>
  </span>
</template>
