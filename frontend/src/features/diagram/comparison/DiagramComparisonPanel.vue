<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { GROUPS, MARK_ICONS, type Item } from './comparisonModel'

// The side list of a comparison (US-166, design D6 of us-166-diagram-checkpoints; SCR-021): the differences grouped by kind, including the
// entities and connections changed outside the diagram; choosing one selects and centres the element. "Close comparison" ends the mode.
const props = defineProps<{ title: string; count: number; items: Item[]; selected?: string; notice?: string }>()
const emit = defineEmits<{ choose: [item: Item]; close: [] }>()
const { t } = useI18n()

const grouped = computed(() => GROUPS.map((group) => ({ group, items: props.items.filter((item) => item.group === group) })).filter((entry) => entry.items.length > 0))

function valueText(value: unknown, attribute = ''): string {
  if (value === null || value === undefined) return '–'
  if (attribute === 'routing' && typeof value === 'string') return t(`diagrams.routing.${value}`)
  if (typeof value === 'object' && (value as { restricted?: boolean }).restricted) return t('diagramHistory.restricted')
  return typeof value === 'string' ? value : JSON.stringify(value)
}
</script>

<template>
  <aside class="flex w-full flex-col gap-3 rounded-lg border border-default bg-default p-4 @3xl:w-96" :aria-label="t('comparison.title')" data-testid="comparison-panel">
    <header class="flex flex-wrap items-center gap-2">
      <UIcon name="i-lucide-git-compare" class="size-5" aria-hidden="true" />
      <h2 class="text-base font-semibold text-highlighted">{{ t('comparison.heading', { name: title }) }}</h2>
      <UButton class="ms-auto" color="neutral" variant="outline" size="xs" icon="i-lucide-x" :label="t('comparison.close')" data-testid="comparison-close" @click="emit('close')" />
    </header>
    <p class="text-sm text-muted" data-testid="comparison-readonly">{{ t('comparison.readOnly') }}</p>
    <UAlert v-if="notice" color="warning" variant="subtle" :description="notice" data-testid="comparison-notice" />
    <p class="text-sm" role="status" data-testid="comparison-count">{{ t('comparison.count', { count }, count) }}</p>
    <p v-if="count === 0" class="text-sm text-toned" data-testid="comparison-none">{{ t('comparison.none') }}</p>
    <section v-for="entry in grouped" :key="entry.group" :aria-labelledby="`comparison-group-${entry.group}`" class="flex flex-col gap-1">
      <h3 :id="`comparison-group-${entry.group}`" class="text-sm font-semibold text-highlighted">{{ t(`comparison.group.${entry.group}`) }} ({{ entry.items.length }})</h3>
      <ul class="flex flex-col gap-1">
        <li v-for="item in entry.items" :key="item.key">
          <button
            type="button"
            class="flex w-full flex-col items-start gap-1 rounded-md border border-transparent p-2 text-left text-sm hover:bg-elevated focus-visible:outline-2"
            :class="selected === item.key ? 'border-primary bg-elevated' : ''"
            :aria-pressed="selected === item.key"
            :data-testid="`comparison-item-${item.key}`"
            @click="emit('choose', item)"
          >
            <span class="flex items-center gap-2">
              <UIcon :name="MARK_ICONS[item.mark]" class="size-4" aria-hidden="true" />
              <span class="font-medium">{{ t(`comparison.mark.${item.mark}`) }}</span>
              <span>{{ item.label }}</span>
              <UBadge v-if="!item.throughDiagram" color="neutral" variant="subtle" :label="t('comparison.elsewhere')" />
            </span>
            <span v-for="attribute in item.attributes" :key="attribute.attribute" class="ps-6 text-muted">
              {{ attribute.attribute.startsWith('value:') ? t('diagramHistory.value') : attribute.attribute === 'routing' ? t('comparison.course') : attribute.attribute }}: {{ valueText(attribute.oldValue, attribute.attribute) }} → {{ valueText(attribute.newValue, attribute.attribute) }}
            </span>
          </button>
        </li>
      </ul>
    </section>
  </aside>
</template>
