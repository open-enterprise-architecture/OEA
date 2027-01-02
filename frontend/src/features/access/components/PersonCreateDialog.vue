<script setup lang="ts">
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { createPerson, type Person } from '../api/persons'
import { personRejectionMessage } from '../state/personMessages'

// "New person" on SCR-075 (US-191 AC1): name and e-mail address; the dialog keeps the input when the request is rejected.
const props = defineProps<{ fetchFn?: typeof fetch }>()
const emit = defineEmits<{ created: [person: Person]; cancel: [] }>()
const { t } = useI18n()

const NAME_LENGTH = 200
const EMAIL_LENGTH = 254

const name = ref('')
const email = ref('')
const failure = ref<string>()
const saving = ref(false)

const nameLength = computed(() => [...name.value.trim()].length)
const nameValid = computed(() => nameLength.value > 0 && nameLength.value <= NAME_LENGTH)
const emailValid = computed(() => /^[^\s@]+@[^\s@]+$/.test(email.value.trim()) && email.value.trim().length <= EMAIL_LENGTH)
const valid = computed(() => nameValid.value && emailValid.value)

async function save() {
  if (!valid.value || saving.value) return
  failure.value = undefined
  saving.value = true
  try {
    const outcome = await createPerson({ name: name.value.trim(), email: email.value.trim() }, props.fetchFn)
    if (outcome.ok) emit('created', outcome.value)
    else failure.value = personRejectionMessage(outcome.rejection, 'create')
  } catch {
    failure.value = t('common.backendUnreachable')
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <form class="flex flex-col gap-4" data-testid="person-create-dialog" @submit.prevent="save">
    <p class="text-sm text-muted">{{ t('person.createIntro') }}</p>
    <UFormField :label="t('persons.name')" :error="nameLength > NAME_LENGTH ? t('person.nameTooLong', { max: NAME_LENGTH }) : undefined" required>
      <UInput v-model="name" class="w-full" data-testid="person-create-name" />
    </UFormField>
    <UFormField :label="t('persons.email')" :error="email.trim() && !emailValid ? t('person.emailInvalid') : undefined" required>
      <UInput v-model="email" class="w-full" autocomplete="off" data-testid="person-create-email" />
    </UFormField>
    <UAlert v-if="failure" color="error" variant="subtle" role="alert" :description="failure" data-testid="person-create-failure" />
    <div class="flex justify-end gap-2">
      <UButton color="neutral" variant="ghost" :label="t('common.cancel')" @click="emit('cancel')" />
      <UButton type="submit" :disabled="!valid" :loading="saving" :label="t('person.create')" data-testid="person-create-save" />
    </div>
  </form>
</template>
