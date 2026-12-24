<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { SEARCH_FROM, type Side, type Tab } from './tabs'

// The tab bar of one side (US-173, design D3 of us-173-work-area-tabs): `role="tablist"` with manual activation, because activating may
// read. Arrow keys, Home and End move the focus, Enter or Space activates, Delete closes, Shift+F10 or the menu key opens the menu of
// the tab. The close button is for the mouse only: a tablist holds nothing but tabs.
const props = defineProps<{
  tabs: Tab[]
  activeId: string | undefined
  label: string
  side: Side
  /** the tabs of the other bar are listed too while both show as one */
  merged: boolean
  titleOf: (tab: Tab) => string
  isDirty: (id: string) => boolean
  canMove: boolean
  /** the tabs of both sides: "Close others" closes those of the other bar too */
  total: number
  moveReason: string | undefined
  /** with two sides: this bar is the one of the active side */
  sideActive?: boolean
  canClose: (id: string) => boolean
  column: number
}>()
const emit = defineEmits<{
  activate: [id: string]
  close: [id: string]
  closeOthers: [id: string]
  move: [id: string]
  dropTab: [id: string, index: number]
  dragging: [value: boolean]
}>()
const { t } = useI18n()

const list = ref<HTMLElement>()
const focusId = ref<string>()
const query = ref('')
const overIndex = ref<number>()
const DRAG_TYPE = 'application/x-oea-tab'

const rovingId = computed(() => (focusId.value && props.tabs.some((tab) => tab.id === focusId.value) ? focusId.value : (props.activeId ?? props.tabs[0]?.id)))
const filtered = computed(() => props.tabs.filter((tab) => props.tabs.length < SEARCH_FROM || props.titleOf(tab).toLowerCase().includes(query.value.trim().toLowerCase())))

function items(tab: Tab) {
  return [
    [
      { label: t('tabs.moveToSide'), icon: 'i-lucide-columns-2', disabled: !props.canMove, description: props.canMove ? undefined : props.moveReason, onSelect: () => emit('move', tab.id) },
      { label: t('tabs.close'), icon: 'i-lucide-x', disabled: !props.canClose(tab.id), onSelect: () => emit('close', tab.id) },
      { label: t('tabs.closeOthers'), disabled: props.total < 2, onSelect: () => emit('closeOthers', tab.id) },
    ],
  ]
}

const listItems = computed(() => [
  filtered.value.map((tab) => ({ label: props.titleOf(tab), icon: tab.id === props.activeId ? 'i-lucide-check' : undefined, onSelect: () => emit('activate', tab.id) })),
  ...(props.activeId
    ? [
        [
          { label: t('tabs.moveToSide'), disabled: !props.canMove, description: props.canMove ? undefined : props.moveReason, onSelect: () => emit('move', props.activeId!) },
          { label: t('tabs.close'), disabled: !props.canClose(props.activeId), onSelect: () => emit('close', props.activeId!) },
          { label: t('tabs.closeOthers'), disabled: props.total < 2, onSelect: () => emit('closeOthers', props.activeId!) },
        ],
      ]
    : []),
])

async function focusTab(id: string | undefined) {
  if (!id) return
  focusId.value = id
  await nextTick()
  list.value?.querySelector<HTMLElement>(`[data-tab-id="${id}"]`)?.focus()
}

// a tab that closes while the focus is in the bar: the focus goes to the tab that becomes active, not to the page (design D3)
watch(
  () => props.tabs.map((tab) => tab.id).join(','),
  async (now, before) => {
    if (!before || now.split(',').length >= before.split(',').length) return
    if (!hadFocus) return
    await nextTick()
    void focusTab(props.activeId ?? props.tabs[0]?.id)
  },
  { flush: 'pre' },
)
// the active tab of a scrolling bar is brought into view (design D3)
watch(
  () => props.activeId,
  async (id) => {
    if (!id) return
    await nextTick()
    list.value?.querySelector<HTMLElement>(`[data-tab-id="${id}"]`)?.scrollIntoView?.({ block: 'nearest', inline: 'nearest' })
  },
  { immediate: true, flush: 'post' },
)
let hadFocus = false
function trackFocus() {
  hadFocus = !!list.value?.contains(document.activeElement)
}

function key(event: KeyboardEvent, tab: Tab) {
  const at = props.tabs.findIndex((other) => other.id === tab.id)
  const move = (index: number) => {
    event.preventDefault()
    void focusTab(props.tabs[(index + props.tabs.length) % props.tabs.length]?.id)
  }
  if (event.key === 'ArrowRight') move(at + 1)
  else if (event.key === 'ArrowLeft') move(at - 1)
  else if (event.key === 'Home') move(0)
  else if (event.key === 'End') move(props.tabs.length - 1)
  else if (event.key === 'Enter' || event.key === ' ') {
    event.preventDefault()
    emit('activate', tab.id)
  } else if (event.key === 'ContextMenu' || (event.shiftKey && event.key === 'F10')) {
    // the menu opens at the tab, as a right click would
    event.preventDefault()
    const box = (event.currentTarget as HTMLElement).getBoundingClientRect()
    ;(event.currentTarget as HTMLElement).dispatchEvent(new MouseEvent('contextmenu', { bubbles: true, cancelable: true, clientX: box.left, clientY: box.bottom }))
  } else if (event.key === 'Delete') {
    event.preventDefault()
    if (props.canClose(tab.id)) {
      hadFocus = true
      emit('close', tab.id)
    }
  }
}

function auxclick(event: MouseEvent, tab: Tab) {
  if (event.button === 1 && props.canClose(tab.id)) {
    event.preventDefault()
    emit('close', tab.id)
  }
}

function dragstart(event: DragEvent, tab: Tab) {
  event.dataTransfer?.setData(DRAG_TYPE, tab.id)
  if (event.dataTransfer) event.dataTransfer.effectAllowed = 'move'
  emit('dragging', true)
}

function dragover(event: DragEvent, index: number) {
  if (!event.dataTransfer?.types.includes(DRAG_TYPE)) return
  event.preventDefault()
  overIndex.value = index
}

function drop(event: DragEvent, index: number) {
  const id = event.dataTransfer?.getData(DRAG_TYPE)
  overIndex.value = undefined
  emit('dragging', false)
  if (!id) return
  event.preventDefault()
  event.stopPropagation()
  emit('dropTab', id, index)
}

function icon(tab: Tab): string {
  const path = tab.key
  if (path === '/') return 'i-lucide-house'
  if (path.startsWith('/diagrams')) return 'i-lucide-workflow'
  if (path.startsWith('/dashboards')) return 'i-lucide-layout-dashboard'
  if (path.startsWith('/catalogs') || path.startsWith('/portal')) return 'i-lucide-list'
  if (path.includes('/history')) return 'i-lucide-history'
  if (path.includes('/documentation')) return 'i-lucide-file-text'
  if (path.startsWith('/lineage')) return 'i-lucide-git-branch'
  if (path.startsWith('/solutions') || path.startsWith('/plateaus')) return 'i-lucide-lightbulb'
  if (path.startsWith('/admin') || path === '/me') return 'i-lucide-settings'
  return 'i-lucide-file'
}
</script>

<template>
  <div class="flex min-w-0 items-stretch border-b border-default bg-elevated/50 border-t-2" :class="sideActive ? 'border-t-primary' : 'border-t-transparent'" :style="{ gridColumn: column }" data-tab-bar :data-side="side" :data-side-active="sideActive ? 'true' : undefined" @dragend="emit('dragging', false)">
    <div ref="list" role="tablist" :aria-label="label" class="flex min-w-0 flex-1 overflow-x-auto" :data-testid="`tab-bar-${side}`" @focusin="trackFocus" @dragleave="overIndex = undefined" @dragover="dragover($event, tabs.length)" @drop="drop($event, tabs.length)">
      <UContextMenu v-for="(tab, index) in tabs" :key="tab.id" :items="items(tab)">
        <div
          :id="`tab-${tab.id}`"
          :data-tab-id="tab.id"
          :data-testid="`tab-${tab.id}`"
          role="tab"
          draggable="true"
          :aria-selected="tab.id === activeId"
          :aria-controls="`tabpanel-${tab.id}`"
          :tabindex="tab.id === rovingId ? 0 : -1"
          :title="titleOf(tab)"
          class="group flex max-w-60 shrink-0 cursor-default items-center gap-1.5 border-r border-default px-3 py-1.5 text-sm outline-none focus-visible:ring-2 focus-visible:ring-primary"
          :class="[tab.id === activeId ? ['bg-default font-medium text-highlighted', sideActive ? 'underline decoration-2 underline-offset-4' : ''] : 'text-muted hover:bg-default/60', overIndex === index ? 'border-l-2 border-l-primary' : '']"
          @click="emit('activate', tab.id)"
          @auxclick="auxclick($event, tab)"
          @keydown="key($event, tab)"
          @dragstart="dragstart($event, tab)"
          @dragover.stop="dragover($event, index)"
          @drop="drop($event, index)"
        >
          <UIcon :name="icon(tab)" class="size-4 shrink-0" aria-hidden="true" />
          <span class="max-w-48 truncate" style="max-width: 12rem">{{ titleOf(tab) }}</span>
          <span v-if="isDirty(tab.id)" class="size-2 shrink-0 rounded-full bg-warning" :data-testid="`tab-dirty-${tab.id}`" role="img" :aria-label="t('tabs.unsaved')" />
          <span
            v-if="canClose(tab.id)"
            aria-hidden="true"
            class="ml-1 inline-flex size-4 shrink-0 items-center justify-center rounded hover:bg-accented"
            :data-testid="`tab-close-${tab.id}`"
            @click.stop="emit('close', tab.id)"
          >
            <UIcon name="i-lucide-x" class="size-3" />
          </span>
        </div>
      </UContextMenu>
    </div>
    <UDropdownMenu :items="listItems" :content="{ align: 'end' }">
      <UButton data-testid="tab-list" size="sm" color="neutral" variant="ghost" icon="i-lucide-chevron-down" :aria-label="t('tabs.list', { count: tabs.length })" :title="t('tabs.list', { count: tabs.length })" />
      <template v-if="tabs.length >= SEARCH_FROM" #content-top>
        <div class="p-1"><UInput v-model="query" data-testid="tab-list-search" size="sm" :placeholder="t('tabs.search')" :aria-label="t('tabs.search')" @keydown.stop /></div>
      </template>
    </UDropdownMenu>
  </div>
</template>
