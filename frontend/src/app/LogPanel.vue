<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import PanelResizer, { type EdgeSpec } from '../shared/layout/PanelResizer.vue'
import {
  bodyHeight,
  closeOverlay,
  layout,
  LOG_LIMITS,
  limitedLogHeight,
  logHeightLimit,
  overlay,
  setLogCollapsed,
  setLogHeight,
  shownLog,
  wide,
} from '../shared/layout/panelLayout'
import RecentChangesList from '../features/messagelog/components/RecentChangesList.vue'
import ValidationList from '../features/messagelog/components/ValidationList.vue'

// The message log (US-172, design D5 of us-172-message-log): under the work area, between explorer and properties panel, collapsed until
// the person opens it. Below 1,024 px it lies over the work area at the bottom and shares the one overlay with the side panels. A
// collapsed or closed log reads nothing: its lists are mounted only while it is open.
const props = defineProps<{ fetchFn?: typeof fetch }>()
const { t } = useI18n()

const collapsed = computed(() => wide.value && layout.log.collapsed)
const open = computed(() => (wide.value ? !layout.log.collapsed : overlay.value === 'log'))
const tab = ref<'validation' | 'recent'>('validation')
const toggle = ref<{ $el: HTMLElement }>()

const edge = computed<EdgeSpec>(() => ({
  now: shownLog.value,
  min: LOG_LIMITS.min,
  max: logHeightLimit(bodyHeight.value),
  default: LOG_LIMITS.default,
  set: (value: number) => setLogHeight(limitedLogHeight(value, bodyHeight.value)),
  valueText: (value: number) => t('messageLog.resizer.value', { height: value }),
}))

async function expand() {
  setLogCollapsed(false)
  await nextTick()
  toggle.value?.$el.focus()
}

async function collapse() {
  setLogCollapsed(true)
  await nextTick()
  toggle.value?.$el.focus()
}

/** Escape closes the log that lies over the work area and returns the focus to the button that opened it. */
function escape() {
  if (wide.value || overlay.value !== 'log') return
  closeOverlay()
  void nextTick(() => document.querySelector<HTMLElement>('[data-testid="header-log"]')?.focus())
}

watch(
  () => overlay.value === 'log' && !wide.value,
  async (visible) => {
    if (!visible) return
    await nextTick()
    toggle.value?.$el.focus()
  },
)

const tabs = ['validation', 'recent'] as const
function onTabKey(event: KeyboardEvent) {
  const index = tabs.indexOf(tab.value)
  const next = event.key === 'ArrowRight' ? tabs[(index + 1) % tabs.length] : event.key === 'ArrowLeft' ? tabs[(index + tabs.length - 1) % tabs.length] : undefined
  if (!next) return
  event.preventDefault()
  tab.value = next
  void nextTick(() => document.getElementById(`log-tab-${next}`)?.focus())
}
</script>

<template>
  <div
    v-show="wide || open"
    class="flex shrink-0 flex-col"
    :class="wide ? '' : 'fixed inset-x-0 bottom-0 z-40 h-[60dvh] shadow-xl'"
    data-testid="log-frame"
  >
    <PanelResizer v-if="wide && !collapsed" orientation="horizontal" :edge="edge" controls="panel-log" :label="t('messageLog.resizer.label')" test-id="resizer-log" />
    <section
      id="panel-log"
      :aria-label="t('messageLog.title')"
      data-testid="panel-log"
      :data-state="collapsed ? 'collapsed' : open ? 'open' : 'closed'"
      :data-mode="wide ? 'docked' : 'overlay'"
      :style="wide ? { height: `${shownLog}px` } : undefined"
      class="flex min-h-0 flex-col overflow-hidden border-t border-default bg-default"
      :class="wide ? 'shrink-0' : 'flex-1'"
      @keydown.esc="escape"
    >
      <div class="flex h-9 shrink-0 items-center gap-2 px-2">
        <UButton
          ref="toggle"
          :data-testid="wide ? (collapsed ? 'expand-log' : 'collapse-log') : 'close-log'"
          size="xs"
          color="neutral"
          variant="ghost"
          :icon="wide ? (collapsed ? 'i-lucide-chevron-up' : 'i-lucide-chevron-down') : 'i-lucide-x'"
          :aria-label="wide ? (collapsed ? t('mainWindow.expand', { name: t('messageLog.title') }) : t('mainWindow.collapse', { name: t('messageLog.title') })) : t('mainWindow.close', { name: t('messageLog.title') })"
          :aria-expanded="wide ? String(!collapsed) : undefined"
          aria-controls="panel-log-content"
          @click="wide ? (collapsed ? expand() : collapse()) : closeOverlay()"
        />
        <h2 class="text-sm font-semibold text-highlighted">{{ t('messageLog.title') }}</h2>
        <div v-if="open" role="tablist" :aria-label="t('messageLog.tabs.label')" class="ms-2 flex gap-1" @keydown="onTabKey">
          <button
            v-for="name in tabs"
            :id="`log-tab-${name}`"
            :key="name"
            type="button"
            role="tab"
            :aria-selected="tab === name"
            aria-controls="panel-log-content"
            :tabindex="tab === name ? 0 : -1"
            :data-testid="`log-tab-${name}`"
            class="rounded-md px-2 py-1 text-xs font-medium outline-none focus-visible:outline-2 focus-visible:outline-primary"
            :class="tab === name ? 'bg-elevated text-highlighted' : 'text-muted hover:text-highlighted'"
            @click="tab = name"
          >
            {{ t(`messageLog.tabs.${name}`) }}
          </button>
        </div>
      </div>
      <div v-if="open" id="panel-log-content" role="tabpanel" :aria-labelledby="`log-tab-${tab}`" class="flex min-h-0 flex-1 flex-col px-3 pb-2" data-testid="panel-log-body">
        <ValidationList v-if="tab === 'validation'" :fetch-fn="props.fetchFn" />
        <RecentChangesList v-else :fetch-fn="props.fetchFn" />
      </div>
    </section>
  </div>
</template>
