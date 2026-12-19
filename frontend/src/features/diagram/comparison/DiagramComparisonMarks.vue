<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { PX_PER_PT } from '../state/canvasModel'
import { MARK_ICONS, type Box, type Item } from './comparisonModel'

// The marks of a comparison on the canvas (US-166, design D6 of us-166-diagram-checkpoints; SCR-021): a removed element as a faded dashed
// outline at its old place, an added one with a solid outline, a moved or resized one with its old outline dashed. Each mark carries an
// icon and a text and is named for assistive technology (REQ-130); colour never carries the meaning alone. Positions are in pt and follow
// pan and zoom; the layer takes no pointer events (the list of the differences is the way to act).
const props = defineProps<{ items: Item[]; viewport: { x: number; y: number; zoom: number }; selected?: string }>()
const { t } = useI18n()

function screen(pt: number, offset: number): number {
  return pt * PX_PER_PT * props.viewport.zoom + offset
}

function style(box: Box) {
  return {
    left: `${screen(box.x, props.viewport.x)}px`,
    top: `${screen(box.y, props.viewport.y)}px`,
    width: `${box.width * PX_PER_PT * props.viewport.zoom}px`,
    height: `${box.height * PX_PER_PT * props.viewport.zoom}px`,
  }
}

const marks = computed(() => props.items.filter((item) => item.box !== undefined))
</script>

<template>
  <div class="pointer-events-none absolute inset-0 overflow-hidden" data-testid="comparison-marks">
    <template v-for="item in marks" :key="item.key">
      <div
        v-if="item.oldBox"
        class="absolute rounded-sm border-2 border-dashed border-muted opacity-70"
        :style="style(item.oldBox)"
        aria-hidden="true"
        :data-testid="`comparison-old-${item.key}`"
      />
      <div
        role="img"
        class="absolute rounded-sm border-2"
        :class="[
          item.mark === 'removed' || item.mark === 'deleted' ? 'border-dashed border-error opacity-60' : item.mark === 'added' || item.mark === 'created' ? 'border-solid border-success' : 'border-solid border-warning',
          selected === item.key ? 'ring-4 ring-primary' : '',
        ]"
        :style="style(item.box!)"
        :aria-label="t(`comparison.markNamed.${item.mark}`, { name: item.label || t('comparison.element') })"
        :data-testid="`comparison-mark-${item.key}`"
      >
        <span class="absolute -top-6 left-0 inline-flex items-center gap-1 whitespace-nowrap rounded bg-default px-1 text-xs font-medium text-highlighted shadow">
          <UIcon :name="MARK_ICONS[item.mark]" class="size-3" aria-hidden="true" />
          {{ t(`comparison.mark.${item.mark}`) }}
        </span>
      </div>
    </template>
  </div>
</template>
