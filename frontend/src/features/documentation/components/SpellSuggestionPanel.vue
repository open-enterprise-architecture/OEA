<script setup lang="ts">
import { ref } from 'vue'
import { useI18n } from 'vue-i18n'
import type { SpellSuggestionState } from '../state/spellCheck'

// The suggestion panel of the spell checking (design D4 of us-082-spell-checking-text-fields; US-082, REQ-080): category,
// message and up to 5 suggestions as text, "No suggestions", "Ignore" and Escape. The parent positions it; the chapter editor
// shows it `fixed`, the text fields `absolute` inside their own wrapper. Everything from the server is shown as text only.

const props = defineProps<{
  state: Pick<SpellSuggestionState, 'category' | 'message' | 'suggestions' | 'ignore'>
  /** whether a suggestion can be chosen (a suggestion that would exceed the `maxlength` of a field cannot) */
  allowed?: (suggestion: string) => boolean
}>()
const emit = defineEmits<{ apply: [suggestion: string]; close: [] }>()

const { t } = useI18n()
const root = ref<HTMLElement>()

/** Moves the focus to the first button of the panel. */
function focusFirst() {
  root.value?.querySelector('button')?.focus()
}
defineExpose({ focusFirst })
</script>

<template>
  <div
    ref="root"
    class="z-50 flex w-72 flex-col gap-2 rounded-md border border-default bg-default p-3 shadow-lg"
    role="dialog"
    :aria-label="t('documentation.spell.popover')"
    data-testid="spell-popover"
    @keydown.esc.prevent.stop="emit('close')"
  >
    <p class="text-xs font-medium uppercase text-muted" data-testid="spell-category">{{ t(`documentation.spell.category.${props.state.category}`) }}</p>
    <p class="text-sm" data-testid="spell-message">{{ props.state.message }}</p>
    <ul v-if="props.state.suggestions.length > 0" class="flex flex-wrap gap-1" :aria-label="t('documentation.spell.suggestions')">
      <li v-for="suggestion in props.state.suggestions" :key="suggestion">
        <UButton size="xs" color="primary" variant="soft" :label="suggestion" :disabled="props.allowed ? !props.allowed(suggestion) : false" data-testid="spell-suggestion" @click="emit('apply', suggestion)" />
      </li>
    </ul>
    <p v-else class="text-sm text-muted" data-testid="spell-no-suggestion">{{ t('documentation.spell.noSuggestions') }}</p>
    <div class="flex justify-end">
      <UButton size="xs" color="neutral" variant="ghost" :label="t('documentation.spell.ignore')" data-testid="spell-ignore" @click="props.state.ignore()" />
    </div>
  </div>
</template>
