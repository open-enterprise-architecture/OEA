<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { closeOverlay, layout, overlay, setCollapsed, shown, wide, type PanelName } from '../shared/layout/panelLayout'

// One side panel of the main window (US-170 AC3, AC6, design D2 of us-170-main-window). Beside the work area it collapses to
// a strip with the button to expand it; below 1,024 px it lies over the work area, closed at first. The content stays
// mounted in every state, hidden and inert while it cannot be seen, because the panels of a diagram canvas live in it (D7).
const props = defineProps<{ panel: PanelName; label: string; tag: 'nav' | 'aside' }>()
const { t } = useI18n()

const id = computed(() => `panel-${props.panel}`)
const collapsed = computed(() => wide.value && layout[props.panel].collapsed)
const open = computed(() => (wide.value ? !collapsed.value : overlay.value === props.panel))
const style = computed(() => (wide.value ? { width: `${shown.value[props.panel]}px` } : undefined))
const end = props.panel === 'properties'
const expandButton = ref<{ $el: HTMLElement }>()
const collapseButton = ref<{ $el: HTMLElement }>()

async function collapse() {
  setCollapsed(props.panel, true)
  await nextTick()
  expandButton.value?.$el.focus()
}

async function expand() {
  setCollapsed(props.panel, false)
  await nextTick()
  collapseButton.value?.$el.focus()
}

/** Escape closes the panel that lies over the work area and returns the focus to the button that opened it. */
function escape() {
  if (wide.value || overlay.value !== props.panel) return
  closeOverlay()
  void nextTick(() => document.querySelector<HTMLElement>(`[data-testid="${props.panel === 'explorer' ? 'header-navigation' : 'header-properties'}"]`)?.focus())
}

watch(
  () => overlay.value === props.panel && !wide.value,
  async (visible) => {
    if (!visible) return
    await nextTick()
    collapseButton.value?.$el.focus()
  },
)
</script>

<template>
  <component
    :is="tag"
    v-show="wide || open"
    :id="id"
    :aria-label="label"
    :data-testid="`panel-${panel}`"
    :data-state="collapsed ? 'collapsed' : open ? 'open' : 'closed'"
    :data-mode="wide ? 'docked' : 'overlay'"
    :style="style"
    class="flex min-h-0 flex-col bg-default"
    :class="
      wide
        ? ['relative shrink-0', end ? 'border-s border-default' : 'border-e border-default']
        : ['fixed inset-y-0 z-40 w-[22rem] max-w-[90vw] shadow-xl', end ? 'end-0 border-s border-default' : 'start-0 border-e border-default']
    "
    @keydown.esc="escape"
  >
    <div v-if="collapsed" class="flex flex-col items-center gap-2 py-2" :data-testid="`strip-${panel}`">
      <UButton
        ref="expandButton"
        :data-testid="`expand-${panel}`"
        size="sm"
        color="neutral"
        variant="ghost"
        :icon="end ? 'i-lucide-panel-right-open' : 'i-lucide-panel-left-open'"
        :aria-label="t('mainWindow.expand', { name: label })"
        aria-expanded="false"
        :aria-controls="`${id}-content`"
        @click="expand"
      />
    </div>
    <div :id="`${id}-content`" v-show="!collapsed"  v-bind="collapsed ? ({ inert: '' } as Record<string, unknown>) : {}" class="flex min-h-0 flex-1 flex-col">
      <div class="flex shrink-0 items-center justify-between gap-2 border-b border-default px-3 py-1.5">
        <h2 class="text-sm font-semibold text-highlighted">{{ label }}</h2>
        <UButton
          ref="collapseButton"
          :data-testid="wide ? `collapse-${panel}` : `close-${panel}`"
          size="xs"
          color="neutral"
          variant="ghost"
          :icon="wide ? (end ? 'i-lucide-panel-right-close' : 'i-lucide-panel-left-close') : 'i-lucide-x'"
          :aria-label="wide ? t('mainWindow.collapse', { name: label }) : t('mainWindow.close', { name: label })"
          :aria-expanded="wide ? 'true' : undefined"
          :aria-controls="wide ? `${id}-content` : undefined"
          @click="wide ? collapse() : closeOverlay()"
        />
      </div>
      <div class="min-h-0 flex-1 overflow-y-auto p-3" :data-testid="`panel-${panel}-body`">
        <slot />
      </div>
    </div>
  </component>
</template>
