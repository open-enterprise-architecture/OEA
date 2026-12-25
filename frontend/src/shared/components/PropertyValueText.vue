<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { enumLabel } from '../../i18n/labels'
import type { components } from '../api/generated/schema'

// The read-only text of a value (shared by the details panel of the canvas, SCR-021, and the details modal, SCR-012):
// the name of a reference, else the text of the value; "Restricted" for a value the reader may not read (REQ-160) and
// "No value" for none.
type PropertyValue = components['schemas']['PropertyValue']

const props = defineProps<{ value?: PropertyValue; restricted?: boolean }>()
const { t } = useI18n()

/** The text of a value; a reference shows the name of its entity. */
const text = computed(() => {
  const value = props.value
  if (!value || value.redacted) return ''
  if (value.valueRef) return value.valueRef.name ?? String(value.valueRef.id)
  // an enumeration value shows in the language of the person (US-172, design D9)
  if (value.valueText === undefined || value.valueText === null) {
    if (value.valueEnum !== undefined && value.valueEnum !== null) return enumLabel(value.propertyDefId, value.valueEnum)
  }
  const shown = value.valueText ?? value.valueDate ?? value.valueInt ?? value.valueBool
  return shown === undefined || shown === null ? '' : String(shown)
})
const isRestricted = computed(() => props.restricted === true || props.value?.redacted === true)
</script>

<template>
  <span v-if="isRestricted" class="text-muted" data-testid="value-restricted">{{ t('diagrams.details.restricted') }}</span>
  <span v-else-if="text === ''" class="text-muted" data-testid="value-none">{{ t('diagrams.details.noValue') }}</span>
  <span v-else data-testid="value-text">{{ text }}</span>
</template>
