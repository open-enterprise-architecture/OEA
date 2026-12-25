<script setup lang="ts">
import { computed, inject, onBeforeUnmount, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import EntityProperties from '../features/entity/components/EntityProperties.vue'
import PortalProperties from '../features/portal/components/PortalProperties.vue'
import { PROPERTIES_HOST } from '../shared/layout/propertiesHost'
import { panelVisible } from '../shared/layout/panelLayout'
import { selectionKey, selectionState } from '../shared/state/selection'
import { isPortalSession, session } from '../shared/state/session'
import ObjectProperties from './ObjectProperties.vue'
import PanelQuestionDialog from './PanelQuestionDialog.vue'

// The content of the properties panel (US-170 AC2, design D5 and D7 of us-170-main-window): what was clicked last. For
// the subject of a diagram canvas the host element holds that canvas's own panels; they stay mounted in it while another
// object is selected. `shared/` knows no feature, so this component picks the view by the kind of the selection; a portal session
// (`portal:read` without `entity:read`) gets the read-only panel of the portal (US-175, design D6 of us-175-portal-frame).
const props = defineProps<{ fetchFn?: typeof fetch }>()
const { t } = useI18n()
const host = inject(PROPERTIES_HOST, undefined)
const element = ref<HTMLElement>()
onMounted(() => {
  if (host) host.value = element.value ?? null
})
onBeforeUnmount(() => {
  if (host && host.value === element.value) host.value = null
})

const visible = computed(() => panelVisible('properties'))
const current = computed(() => selectionState.current)
const portal = computed(() => isPortalSession(session.me))
// a canvas selected before the access changed shows by its fallback in a portal session, which has no canvas
const canvas = computed(() => !portal.value && current.value?.kind === 'canvas')
const shown = computed(() => (current.value?.kind === 'canvas' ? (portal.value ? current.value.fallback : undefined) : current.value))
</script>

<template>
  <!-- a container of its own, so that the panels of the canvas follow the width of this panel -->
  <div data-testid="properties-panel" class="@container flex min-h-full flex-col gap-3">
    <!-- the question about unsaved inputs when another object is selected (US-174, design D7) -->
    <PanelQuestionDialog />
    <!-- the panels of a diagram canvas are teleported here; the element exists while the panel is collapsed -->
    <div ref="element" v-show="canvas" data-testid="properties-host" class="flex flex-col gap-3" />
    <template v-if="!canvas">
      <PortalProperties v-if="portal && shown" :key="selectionKey(shown)" :subject="shown" :visible="visible" :fetch-fn="props.fetchFn" />
      <EntityProperties v-else-if="shown?.kind === 'entity'" :key="selectionKey(shown)" :subject="shown" :visible="visible" :fetch-fn="props.fetchFn" />
      <ObjectProperties v-else-if="shown" :key="selectionKey(shown)" :subject="shown" :visible="visible" :fetch-fn="props.fetchFn" />
      <div v-else class="flex flex-col gap-1 text-sm" data-testid="properties-nothing">
        <p class="font-medium text-highlighted">{{ t('mainWindow.properties.nothing') }}</p>
        <p class="text-muted">{{ portal ? t('portal.properties.nothingHint') : t('mainWindow.properties.nothingHint') }}</p>
      </div>
    </template>
  </div>
</template>
