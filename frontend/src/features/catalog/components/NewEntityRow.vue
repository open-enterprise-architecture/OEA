<script setup lang="ts">
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { ENTITY_PATCH_LIMITS, searchEntities } from '../../../shared/api/entityDetails'
import { focusField } from '../../../shared/state/jump'
import PropertyInput, { type ReferenceChoice } from '../../entity/components/PropertyInput.vue'
import type { PropertyMapping } from '../../metamodel/api/metamodel'
import type { CatalogQueryResult } from '../api/catalogs'
import type { NewEntity } from '../state/newEntity'

// The new row at the top of the table (US-069, design D3 of us-069-capture-entity-in-catalog): an input in every column the person can
// fill, a dash in the others, and below it what is missing, the entities of the same name and the buttons. Tab follows the order of the
// page, so it passes the columns without an input by itself.
const props = defineProps<{ draft: NewEntity; result: CatalogQueryResult; columnCount: number; typeName: string; fetchFn?: typeof fetch }>()
const emit = defineEmits<{ save: [another: boolean]; anyway: []; discard: []; jump: [field: string]; focus: [] }>()
const { t } = useI18n()
const row = ref<HTMLElement>()

const cells = computed(() =>
  props.result.columns.map((column) => ({
    key: column.key,
    label: column.label,
    mapping: props.draft.fields.value.find((mapping) => mapping.propertyDefinition.id === column.propertyDefId),
  })),
)
const rest = computed(() => Math.max(0, props.columnCount - cells.value.length))
const message = (field: string) => props.draft.messageOf(field)
const same = computed(() => props.draft.same.value)

function searchFor(mapping: PropertyMapping): (term: string) => Promise<ReferenceChoice[]> {
  return async (term) => {
    const metatypeId = mapping.propertyDefinition.refMetatype?.id
    if (!metatypeId) return []
    const outcome = await searchEntities(term, { metatypeId, pageSize: 50 }, props.fetchFn)
    return outcome.ok ? outcome.value.items.map((entry) => ({ label: entry.name, value: String(entry.id) })) : []
  }
}

/** Enter in a one-line field saves and goes on with the next row; a selection and a longer text keep their own Enter. */
function onEnter(event: KeyboardEvent) {
  if (!(event.target instanceof HTMLInputElement) || event.isComposing) return
  event.preventDefault()
  emit('save', true)
}

defineExpose({ focusField: (field: string) => (row.value ? focusField(row.value, field) === 'focused' : false) })
</script>

<template>
  <tr ref="row" data-testid="new-entity-row" :aria-label="t('catalog.newEntity.title', { type: typeName })" class="bg-elevated/50 align-top" @keydown.enter="onEnter" @keydown.esc="emit('discard')" @focusin="emit('focus')">
    <td v-for="cell in cells" :key="cell.key" class="min-w-40 p-2" :data-testid="`new-cell-${cell.key}`">
      <div v-if="cell.key === 'name'" data-field="name">
        <UInput
          :model-value="draft.name.value"
          class="w-full"
          required
          :aria-label="cell.label"
          :placeholder="`${cell.label} *`"
          :maxlength="ENTITY_PATCH_LIMITS.name"
          :disabled="draft.saving.value"
          :highlight="!!message('name')"
          :color="message('name') ? 'error' : undefined"
          :aria-invalid="!!message('name')"
          data-testid="new-entity-name"
          @update:model-value="(value: string | number | undefined) => draft.setValue('name', String(value ?? ''))"
          @blur="draft.checkName()"
        />
      </div>
      <div v-else-if="cell.key === 'description'" data-field="description">
        <UInput
          :model-value="draft.description.value"
          class="w-full"
          :aria-label="cell.label"
          :placeholder="cell.label"
          :maxlength="ENTITY_PATCH_LIMITS.description"
          :disabled="draft.saving.value"
          @update:model-value="(value: string | number | undefined) => draft.setValue('description', String(value ?? ''))"
        />
      </div>
      <div v-else-if="cell.mapping" :data-field="cell.mapping.propertyDefinition.id" class="flex items-center gap-1">
        <PropertyInput
          :model-value="draft.values.value[cell.mapping.propertyDefinition.id]"
          :mapping="cell.mapping"
          :search-references="searchFor(cell.mapping)"
          :disabled="draft.saving.value"
          :invalid="!!message(cell.mapping.propertyDefinition.id)"
          :fetch-fn="fetchFn"
          :aria-label="cell.label"
          @update:model-value="(value: string | undefined) => draft.setValue(cell.mapping!.propertyDefinition.id, value)"
        />
        <span v-if="cell.mapping.necessity === 'mandatory'" class="text-error" :title="t('catalog.newEntity.mandatory')" data-testid="new-entity-mandatory">*<span class="sr-only">{{ t('catalog.newEntity.mandatory') }}</span></span>
      </div>
      <span v-else class="text-muted" :title="t('catalog.newEntity.notFillable')">–<span class="sr-only">{{ t('catalog.newEntity.notFillable') }}</span></span>
      <p v-if="message(cell.mapping?.propertyDefinition.id ?? cell.key)" class="mt-1 text-xs text-error" data-testid="new-entity-message">{{ message(cell.mapping?.propertyDefinition.id ?? cell.key) }}</p>
    </td>
    <td v-if="rest > 0" :colspan="rest" />
  </tr>
  <tr class="bg-elevated/50" data-testid="new-entity-actions" @keydown.esc="emit('discard')" @focusin="emit('focus')">
    <td :colspan="cells.length + rest" class="px-2 pb-3">
      <div class="flex flex-col gap-2 text-sm">
        <p v-if="draft.messages.value.general" role="alert" class="text-error" data-testid="new-entity-failure">{{ draft.messages.value.general }}</p>
        <div v-if="same" role="alert" class="flex flex-wrap items-center gap-2 text-warning" data-testid="new-entity-same">
          <UIcon name="i-lucide-triangle-alert" class="size-4 shrink-0" />
          <span v-if="same.unchecked">{{ t('catalog.newEntity.unchecked') }}</span>
          <span v-else>{{ t('catalog.newEntity.same', { names: same.names.join(', '), type: typeName, count: same.total }, same.total) }}</span>
          <UButton size="xs" color="warning" variant="outline" :label="t('catalog.newEntity.createAnyway')" data-testid="new-entity-anyway" @click="emit('anyway')" />
        </div>
        <div v-if="draft.missing.value.length > 0" class="flex flex-wrap items-center gap-2" data-testid="new-entity-missing">
          <span class="text-muted">{{ t('catalog.newEntity.missing') }}</span>
          <UButton v-for="entry in draft.missing.value" :key="entry.field" size="xs" color="neutral" variant="outline" :label="entry.label" data-testid="new-entity-missing-entry" @click="emit('jump', entry.field)" />
        </div>
        <div class="flex flex-wrap items-center gap-2">
          <UButton size="xs" :loading="draft.saving.value" :label="t('mainWindow.properties.edit.save')" data-testid="new-entity-save" @click="emit('save', false)" />
          <UButton size="xs" color="neutral" variant="ghost" :disabled="draft.saving.value" :label="t('mainWindow.properties.edit.discard')" data-testid="new-entity-discard" @click="emit('discard')" />
          <span class="text-xs text-muted">{{ t('catalog.newEntity.keys') }}</span>
        </div>
      </div>
    </td>
  </tr>
</template>
