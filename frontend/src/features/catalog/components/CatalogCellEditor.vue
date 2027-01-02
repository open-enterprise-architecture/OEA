<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, useId } from 'vue'
import { useI18n } from 'vue-i18n'
import { ENTITY_PATCH_LIMITS, searchEntities } from '../../../shared/api/entityDetails'
import FieldNotice from '../../../shared/editing/FieldNotice.vue'
import SpellTextarea from '../../documentation/components/SpellTextarea.vue'
import PropertyInput, { type ReferenceChoice } from '../../entity/components/PropertyInput.vue'
import type { CellEdit, OpenCell } from '../state/cellEdit'

// The input in a cell of the table (US-190, design D2 to D4 of us-190-edit-rows-in-catalog): Enter saves, Tab goes on to the next cell, Esc
// restores the old value, and a click or a move of the focus outside saves. An open selection list stands outside the cell in the page and
// belongs to it.
const props = defineProps<{ edit: CellEdit; open: OpenCell; fetchFn?: typeof fetch }>()
const { t } = useI18n()
const box = ref<HTMLElement>()
const label = computed(() => t('catalog.cell.edit', { column: props.open.label, name: props.open.entityName }))
const messageId = useId()
const describedBy = computed(() => (props.open.message ? messageId : undefined))

async function searchReferences(term: string): Promise<ReferenceChoice[]> {
  const metatypeId = props.open.mapping?.propertyDefinition.refMetatype?.id
  if (!metatypeId) return []
  const outcome = await searchEntities(term, { metatypeId, pageSize: 50 }, props.fetchFn)
  return outcome.ok ? outcome.value.items.map((entry) => ({ label: entry.name, value: String(entry.id) })) : []
}

const stops = () => [...(box.value?.querySelectorAll<HTMLElement>('input, textarea, button, [tabindex]') ?? [])].filter((element) => element.tabIndex >= 0 && !element.hasAttribute('disabled') && element.getAttribute('aria-hidden') !== 'true')

function onKeydown(event: KeyboardEvent) {
  // the keys of the input stay in the cell: the table moves with them
  event.stopPropagation()
  if (event.defaultPrevented || event.isComposing) return
  const target = event.target as HTMLElement
  if (event.key === 'Escape') {
    event.preventDefault()
    props.edit.cancel()
  } else if (event.key === 'Tab') {
    // the buttons of a notice are reached first
    const order = stops()
    const next = order.indexOf(target) + (event.shiftKey ? -1 : 1)
    if (order.includes(target) && order[next]) return
    event.preventDefault()
    void props.edit.move(event.shiftKey ? -1 : 1)
  } else if (event.key === 'Enter') {
    // a selection list opens with its own Enter, a button of the notice acts; Shift+Enter is a new line of a text
    const text = target instanceof HTMLInputElement || target.getAttribute('role') === 'switch' || (target instanceof HTMLTextAreaElement && !event.shiftKey)
    if (!text) return
    event.preventDefault()
    void props.edit.finish()
  }
}

/** Whether the element is part of the cell or of a selection list opened from it. */
function inside(target: EventTarget | null): boolean {
  return target instanceof Element && (box.value?.contains(target) === true || target.closest('[data-reka-popper-content-wrapper], [role=listbox]') !== null)
}
function onLeave(event: Event) {
  if (event.target === document || inside(event.target)) return
  props.edit.leave()
}

onMounted(async () => {
  document.addEventListener('pointerdown', onLeave, true)
  document.addEventListener('focusin', onLeave, true)
  await nextTick()
  const input = stops()[0]
  input?.focus()
  if (input instanceof HTMLInputElement || input instanceof HTMLTextAreaElement) input.select()
})
onBeforeUnmount(() => {
  document.removeEventListener('pointerdown', onLeave, true)
  document.removeEventListener('focusin', onLeave, true)
})
</script>

<template>
  <div ref="box" class="min-w-48" data-testid="cell-editor" :aria-busy="edit.saving.value" @keydown="onKeydown">
    <UInput
      v-if="open.field === 'name'"
      :model-value="open.value"
      class="w-full"
      :maxlength="ENTITY_PATCH_LIMITS.name"
      :aria-label="label"
      :aria-describedby="describedBy"
      :aria-invalid="!!open.message"
      :color="open.message ? 'error' : undefined"
      :highlight="!!open.message"
      @update:model-value="(value: string | number | undefined) => edit.setValue(String(value ?? ''))"
    />
    <SpellTextarea
      v-else-if="open.field === 'description'"
      :model-value="open.value"
      class="w-full"
      :rows="2"
      autoresize
      :maxlength="ENTITY_PATCH_LIMITS.description"
      :aria-label="label"
      :aria-describedby="describedBy"
      :highlight="!!open.message"
      :fetch-fn="fetchFn"
      @update:model-value="(value: string | undefined) => edit.setValue(value)"
    />
    <PropertyInput
      v-else-if="open.mapping"
      :model-value="open.value"
      :mapping="open.mapping"
      :search-references="searchReferences"
      :selected-label="open.selectedLabel"
      :invalid="!!open.message"
      :fetch-fn="fetchFn"
      :aria-label="label"
      :aria-describedby="describedBy"
      @update:model-value="(value: string | undefined) => edit.setValue(value)"
    />
    <p v-if="open.message" :id="messageId" role="alert" class="mt-1 whitespace-normal text-xs text-error" data-testid="cell-message">{{ open.message }}</p>
    <div role="status" class="whitespace-normal"><FieldNotice :field="open.field" :label="open.label" :notice="open.notice" @take-over="edit.takeOver()" @keep="edit.keepMine()" /></div>
    <p class="mt-1 whitespace-normal text-xs text-muted">{{ t('catalog.cell.editKeys') }}</p>
  </div>
</template>
