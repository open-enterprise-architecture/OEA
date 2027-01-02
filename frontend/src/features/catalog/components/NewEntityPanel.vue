<script setup lang="ts">
import { ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { ENTITY_PATCH_LIMITS, searchEntities } from '../../../shared/api/entityDetails'
import { focusField } from '../../../shared/state/jump'
import SpellTextarea from '../../documentation/components/SpellTextarea.vue'
import MandatoryConnectionInput from '../../entity/components/MandatoryConnectionInput.vue'
import PropertyInput, { type ReferenceChoice } from '../../entity/components/PropertyInput.vue'
import { ruleLabel } from '../../entity/state/mandatoryConnections'
import type { PropertyMapping } from '../../metamodel/api/metamodel'
import type { NewEntity } from '../state/newEntity'

// The new entity of the row in the properties panel (US-069, design D4 of us-069-capture-entity-in-catalog): every field of the type and
// the mandatory connections, so that what has no column can be filled here. Both write into the same draft.
const props = defineProps<{ draft: NewEntity; typeName: string; fetchFn?: typeof fetch }>()
const emit = defineEmits<{ save: []; discard: [] }>()
const { t } = useI18n()
const root = ref<HTMLElement>()

function searchFor(mapping: PropertyMapping): (term: string) => Promise<ReferenceChoice[]> {
  return async (term) => {
    const metatypeId = mapping.propertyDefinition.refMetatype?.id
    if (!metatypeId) return []
    const outcome = await searchEntities(term, { metatypeId, pageSize: 50 }, props.fetchFn)
    return outcome.ok ? outcome.value.items.map((entry) => ({ label: entry.name, value: String(entry.id) })) : []
  }
}

defineExpose({ focusField: (field: string) => (root.value ? focusField(root.value, field) === 'focused' : false) })
</script>

<template>
  <section ref="root" class="flex flex-col gap-3 text-sm" data-testid="new-entity-panel" :aria-label="t('catalog.newEntity.title', { type: typeName })">
    <div class="flex flex-col gap-1">
      <p class="text-xs font-medium text-muted">{{ t('catalog.newEntity.title', { type: typeName }) }}</p>
      <h2 class="break-words text-base font-semibold text-highlighted" data-testid="new-entity-heading">{{ draft.name.value.trim() || t('catalog.newEntity.unnamed') }}</h2>
    </div>
    <p v-if="draft.missing.value.length > 0" class="flex items-center gap-1 text-warning" data-testid="new-entity-incomplete">
      <UIcon name="i-lucide-triangle-alert" class="size-4 shrink-0" />
      {{ t('entityDetails.incomplete', { properties: draft.missing.value.map((entry) => entry.label).join(', ') }) }}
    </p>
    <form class="flex flex-col gap-3" novalidate @submit.prevent="emit('save')">
      <fieldset class="flex min-w-0 flex-col gap-3 border-0 p-0" :disabled="draft.saving.value">
        <UFormField :label="t('mainWindow.properties.edit.name')" required :error="draft.messageOf('name')" data-field="name">
          <UInput
            :model-value="draft.name.value"
            class="w-full"
            :maxlength="ENTITY_PATCH_LIMITS.name"
            data-testid="new-panel-name"
            @update:model-value="(value: string | number | undefined) => draft.setValue('name', String(value ?? ''))"
            @blur="draft.checkName()"
          />
        </UFormField>
        <UFormField :label="t('mainWindow.properties.edit.description')" :error="draft.messageOf('description')" data-field="description">
          <SpellTextarea
            :model-value="draft.description.value"
            class="w-full"
            :rows="2"
            autoresize
            :maxlength="ENTITY_PATCH_LIMITS.description"
            :fetch-fn="fetchFn"
            data-testid="new-panel-description"
            @update:model-value="(value: string | undefined) => draft.setValue('description', value)"
          />
        </UFormField>
        <UFormField
          v-for="rule in draft.rules.value"
          :key="rule.id"
          :label="ruleLabel(rule)"
          required
          :error="draft.messageOf(rule.id)"
          :data-field="rule.id"
          data-testid="new-panel-connection"
        >
          <MandatoryConnectionInput
            :model-value="draft.connections.value[rule.id]"
            :rule="rule"
            :disabled="draft.saving.value"
            :invalid="!!draft.messageOf(rule.id)"
            :fetch-fn="fetchFn"
            @update:model-value="(choice) => draft.connect(rule.id, choice)"
          />
        </UFormField>
        <UFormField
          v-for="mapping in draft.fields.value"
          :key="mapping.propertyDefinition.id"
          :label="draft.labelOf(mapping)"
          :required="mapping.necessity === 'mandatory'"
          :error="draft.messageOf(mapping.propertyDefinition.id)"
          :data-field="mapping.propertyDefinition.id"
          :data-testid="`new-panel-field-${mapping.propertyDefinition.name}`"
        >
          <PropertyInput
            :model-value="draft.values.value[mapping.propertyDefinition.id]"
            :mapping="mapping"
            :search-references="searchFor(mapping)"
            :disabled="draft.saving.value"
            :invalid="!!draft.messageOf(mapping.propertyDefinition.id)"
            :fetch-fn="fetchFn"
            @update:model-value="(value: string | undefined) => draft.setValue(mapping.propertyDefinition.id, value)"
          />
        </UFormField>
      </fieldset>
      <div class="sticky bottom-0 flex flex-wrap justify-end gap-2 bg-default py-2">
        <UButton color="neutral" variant="ghost" :disabled="draft.saving.value" :label="t('mainWindow.properties.edit.discard')" data-testid="new-panel-discard" @click="emit('discard')" />
        <UButton type="submit" :loading="draft.saving.value" :label="t('mainWindow.properties.edit.save')" data-testid="new-panel-save" />
      </div>
    </form>
  </section>
</template>
