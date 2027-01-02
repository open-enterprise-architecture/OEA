<script lang="ts">
import type { InjectionKey } from 'vue'

/** Provided as `false` by the portal pages, which have no "Show details" (design D2 of us-066-lineage-view). */
export const ENTITY_DETAILS_ENABLED: InjectionKey<boolean> = Symbol('entity-details-enabled')

/**
 * Provided as `true` by the portal pages that open entity names in the portal view of the entity (SCR-051, design D3 of
 * us-071-portal-entity-view; design D5 of us-175-portal-frame): the name is then selected by a click and opens `/portal/entities/{id}`
 * by a double click or Enter, without a context menu. Without the key the name behaves as before.
 */
export const PORTAL_ENTITY_LINK: InjectionKey<boolean> = Symbol('portal-entity-link')

/**
 * Provided as `false` by the properties panel and the panels of the diagram canvas (US-170, design D4 of us-170-main-window):
 * a click on a name there does not select, which would replace what the panel shows. A double click or Enter opens the history.
 * The panels of the canvas provide it themselves, because they are teleported and `provide` follows the component tree.
 */
export const SELECT_ON_CLICK: InjectionKey<boolean> = Symbol('select-on-click')
</script>

<script setup lang="ts">
import { computed, inject, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { routerKey } from 'vue-router'
import { detailsState, useEntityDetails, type SolutionContext } from '../state/entityDetails'
import { isDeletionPending } from '../state/pendingDeletion'
import { historyTarget, select, selectionKey, selectionState, type EntitySelection } from '../state/selection'

// The name of an entity with its context menu (SCR-012, design D2 of us-066-lineage-view): a right click, Shift+F10
// or the context menu key on the focused name offers "Show details" and, for an element, "Show lineage"; callers add
// entries of their own. In a solution the details open in the state of the solution, a proposed entity by its delta.
// The portal turns the menu off (design D5 of us-175-portal-frame): its names are controls as well, a click or Space selects the entity,
// a double click or Enter opens its portal view with the overview, and a right click opens no menu.
// Selection (US-170, design D4 of us-170-main-window): where the name itself is the control (`focusable`), a click or Space
// selects the entity for the properties panel, a double click or Enter opens its change history in the work area. A right click,
// a click on a control inside the name and a drag do not select. Where the slot or the surrounding element is the control
// (`focusable` false), the name handles no click or key and the control decides.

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
const portal = computed(() => portalLink && props.entityId !== undefined && props.deltaId === undefined)
const enabled = computed(() => !portal.value && (props.details ?? injected) && (props.entityId !== undefined || props.deltaId !== undefined))
const trigger = ref<HTMLElement>()
const selectsOnClick = inject(SELECT_ON_CLICK, true)
const subject = computed<EntitySelection>(() => ({
  kind: 'entity',
  ...(props.entityId !== undefined ? { entityId: props.entityId } : {}),
  ...(props.deltaId !== undefined ? { deltaId: props.deltaId } : {}),
  name: props.name,
  ...(props.connection ? { connection: true } : {}),
  ...(props.solution ? { solution: props.solution } : {}),
}))
/** whether this name is the selected entity, in the state of the solution it was shown in */
const selected = computed(() => props.focusable && selectionKey(selectionState.current) === selectionKey(subject.value))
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

/** A click on a control inside the name (a button or a link of the slot) is the control's, not the name's. */
function insideControl(event: Event): boolean {
  const target = event.target
  return target instanceof Element && trigger.value !== undefined && target !== trigger.value && target.closest('button, a, input, select, textarea, [role=menuitem]') !== null && trigger.value.contains(target)
}

function click(event: MouseEvent) {
  if (!props.focusable || !selectsOnClick || event.button !== 0 || event.defaultPrevented || insideControl(event)) return
  select(subject.value)
}

/**
 * Opens the change history of the entity in the work area, with the current page for "Back"; it also selects. On a portal page it
 * opens the portal view with the overview instead, without a "Back" page: the page left stays in its own tab.
 */
function openHistory() {
  select(subject.value)
  if (portal.value) {
    void router?.push(`/portal/entities/${props.entityId}`)
    return
  }
  const target = historyTarget(subject.value, router?.currentRoute.value.fullPath ?? '/')
  if (target) void router?.push(target)
}

function dblclick(event: MouseEvent) {
  if (!props.focusable || event.button !== 0 || event.defaultPrevented || insideControl(event)) return
  openHistory()
}

/** Shift+F10 and the context menu key open the menu at the name, as a right click would; Space selects and Enter opens. */
function keydown(event: KeyboardEvent) {
  if (props.focusable && event.target === trigger.value && !event.altKey && !event.ctrlKey && !event.metaKey) {
    if (event.key === ' ' || event.key === 'Spacebar') {
      // no scrolling of the page
      event.preventDefault()
      if (selectsOnClick) select(subject.value)
      return
    }
    if (event.key === 'Enter') {
      event.preventDefault()
      openHistory()
      return
    }
  }
  if (!enabled.value || !(event.key === 'ContextMenu' || (event.shiftKey && event.key === 'F10'))) return
  event.preventDefault()
  const box = (event.currentTarget as HTMLElement).getBoundingClientRect()
  ;(event.currentTarget as HTMLElement).dispatchEvent(
    new MouseEvent('contextmenu', { bubbles: true, cancelable: true, clientX: box.left, clientY: box.bottom }),
  )
}
</script>

<template>
  <!-- on a portal page: the same control as in the client, without the context menu -->
  <span
    v-if="portal"
    v-bind="$attrs"
    ref="trigger"
    data-testid="entity-name"
    :tabindex="focusable ? 0 : undefined"
    :role="focusable ? 'button' : undefined"
    :aria-current="selected ? 'true' : undefined"
    :class="[selected ? 'rounded-sm bg-primary/10 text-highlighted ring-1 ring-primary/30' : undefined, focusable ? 'cursor-pointer underline-offset-2 hover:underline' : undefined]"
    @click="click"
    @dblclick="dblclick"
    @keydown="keydown"
  >
    <slot>{{ name }}</slot>
  </span>
  <UContextMenu v-else-if="enabled" :items="items" :ui="{ content: 'min-w-44' }">
    <span
      v-bind="$attrs"
      ref="trigger"
      data-testid="entity-name"
      :tabindex="focusable ? 0 : undefined"
      :role="focusable ? 'button' : undefined"
      :aria-haspopup="'menu'"
      :aria-current="selected ? 'true' : undefined"
      :class="[pending ? 'text-muted opacity-60' : undefined, selected ? 'rounded-sm bg-primary/10 text-highlighted ring-1 ring-primary/30' : undefined, focusable ? 'cursor-pointer' : undefined]"
      @click="click"
      @dblclick="dblclick"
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
