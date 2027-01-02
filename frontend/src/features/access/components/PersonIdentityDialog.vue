<script setup lang="ts">
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import type { LoginProvider } from '../../../shared/api/session'
import { bindIdentity, type Person } from '../api/persons'
import { personRejectionMessage } from '../state/personMessages'

// Binds the subject of an identity provider to a person (US-191 AC2; design D7 of us-191-administer-persons).
const props = defineProps<{ person: Person; providers: LoginProvider[]; fetchFn?: typeof fetch }>()
const emit = defineEmits<{ done: []; cancel: [] }>()
const { t } = useI18n()

const SUBJECT_LENGTH = 255

const provider = ref<string | undefined>(props.providers.length === 1 ? props.providers[0]!.id : undefined)
const subject = ref('')
const failure = ref<string>()
const saving = ref(false)

const items = computed(() => props.providers.map((entry) => ({ value: entry.id, label: entry.name })))
const length = computed(() => subject.value.trim().length)
const valid = computed(() => provider.value !== undefined && length.value > 0 && length.value <= SUBJECT_LENGTH)

async function save() {
  if (!valid.value || saving.value) return
  failure.value = undefined
  saving.value = true
  try {
    const outcome = await bindIdentity(props.person.id, provider.value!, subject.value.trim(), props.fetchFn)
    if (outcome.ok) emit('done')
    else failure.value = personRejectionMessage(outcome.rejection, 'bind')
  } catch {
    failure.value = t('common.backendUnreachable')
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <form class="flex flex-col gap-4" data-testid="person-identity-dialog" @submit.prevent="save">
    <UFormField :label="t('person.provider')" required>
      <USelect v-model="provider" :items="items" class="w-full" :placeholder="t('person.providerChoose')" data-testid="person-identity-provider" />
    </UFormField>
    <UFormField
      :label="t('person.subject')"
      :description="t('person.subjectHint')"
      :error="length > SUBJECT_LENGTH ? t('person.subjectTooLong', { max: SUBJECT_LENGTH }) : undefined"
      required
    >
      <UInput v-model="subject" class="w-full font-mono" autocomplete="off" data-testid="person-identity-subject" />
    </UFormField>
    <UAlert v-if="failure" color="error" variant="subtle" role="alert" :description="failure" data-testid="person-identity-failure" />
    <div class="flex justify-end gap-2">
      <UButton color="neutral" variant="ghost" :label="t('common.cancel')" @click="emit('cancel')" />
      <UButton type="submit" :disabled="!valid" :loading="saving" :label="t('person.action.bind')" data-testid="person-identity-save" />
    </div>
  </form>
</template>
