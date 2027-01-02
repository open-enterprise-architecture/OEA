<script setup lang="ts">
import { ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { currentLanguage } from '../../../i18n'
import type { ShownPassword } from '../api/persons'

// A generated password, shown this once (US-191 AC3; design D6 of us-191-administer-persons): it lives in the page that opened
// the dialog and is forgotten when it closes.
const props = defineProps<{ name: string; shown: ShownPassword }>()
const emit = defineEmits<{ close: [] }>()
const { t } = useI18n()
const copied = ref(false)

async function copy() {
  await navigator.clipboard?.writeText(props.shown.password)
  copied.value = true
}

const until = () => new Intl.DateTimeFormat(currentLanguage(), { dateStyle: 'medium', timeStyle: 'short' }).format(new Date(props.shown.expiresAt))
</script>

<template>
  <div class="flex flex-col gap-4" data-testid="person-shown-password">
    <UAlert color="warning" variant="subtle" icon="i-lucide-triangle-alert" :description="t('person.shown.once', { name, until: until() })" />
    <UFormField :label="t('person.shown.label')">
      <div class="flex gap-2">
        <UInput :model-value="shown.password" class="w-full font-mono" readonly data-testid="person-shown-password-value" />
        <UButton
          color="neutral"
          variant="outline"
          :icon="copied ? 'i-lucide-check' : 'i-lucide-copy'"
          :label="copied ? t('password.copied') : t('password.copy')"
          data-testid="person-shown-password-copy"
          @click="copy"
        />
      </div>
    </UFormField>
    <div class="flex justify-end">
      <UButton :label="t('person.shown.close')" data-testid="person-shown-password-close" @click="emit('close')" />
    </div>
  </div>
</template>
