<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { createMandatoryConnection, type MandatoryConnectionWrite, type MetatypeDetail } from '../api/metamodel'
import { label, labelKeys } from '../../../i18n/labels'
import { metamodel, metatypeById, reloadMetamodel } from '../state/store'
import { allowsAtEnd } from '../state/mandatoryConnections'
import CollisionWarning from './CollisionWarning.vue'
import { rejectionMessage } from '../state/messages'

// Defines a connection that every entity of an element type needs (US-189 AC1, UC-04 A9; design D1 and D2 of
// us-189-mandatory-connections): the connection type with its direction, among those that allow the type, and the type at the other end.
const props = defineProps<{ metatype: MetatypeDetail; fetchFn?: typeof fetch }>()
const emit = defineEmits<{ saved: []; cancel: [] }>()
const { t } = useI18n()

// select items cannot have an empty value
const ANY = '-'

const choice = ref<string>()
const other = ref(ANY)
const error = ref<string>()
const failure = ref<string>()
const submitting = ref(false)
const stale = ref(false)

const current = computed(() => metatypeById(props.metatype.id))

function nameOf(metatype: MetatypeDetail): string {
  return label(labelKeys.metatype(metatype.id), metatype.name)
}

/** Each connection type once per end at which it allows this type. */
const connections = computed(() =>
  metamodel.metatypes
    .filter((candidate) => candidate.isConnection)
    .flatMap((candidate) =>
      (['outgoing', 'incoming'] as const)
        .filter((direction) => allowsAtEnd(candidate, direction === 'outgoing' ? 'source' : 'target', props.metatype.id))
        .map((direction) => ({ id: candidate.id, direction, type: candidate })),
    ),
)
const connectionItems = computed(() =>
  connections.value.map((entry) => ({
    label: t(`metamodel.mandatoryConnection.${entry.direction}`, { name: nameOf(entry.type) }),
    value: `${entry.id}|${entry.direction}`,
  })),
)
const chosen = computed(() => connections.value.find((entry) => `${entry.id}|${entry.direction}` === choice.value))
const otherItems = computed(() => [
  { label: t('metamodel.mandatoryConnection.anyType'), value: ANY },
  ...metamodel.metatypes
    .filter((candidate) => chosen.value && allowsAtEnd(chosen.value.type, chosen.value.direction === 'outgoing' ? 'target' : 'source', candidate.id))
    .map((candidate) => ({ label: nameOf(candidate), value: candidate.id })),
])
// a type that the next connection type does not allow is not kept
watch(choice, () => {
  if (!otherItems.value.some((item) => item.value === other.value)) other.value = ANY
})

async function submit(version = props.metatype.version) {
  failure.value = undefined
  error.value = chosen.value ? undefined : t('metamodel.mandatoryConnection.connectionRequired')
  if (!chosen.value) return
  const body: MandatoryConnectionWrite = {
    connectionMetatypeId: chosen.value.id,
    direction: chosen.value.direction,
    otherMetatypeId: other.value === ANY ? null : other.value,
  }
  submitting.value = true
  try {
    const outcome = await createMandatoryConnection(props.metatype.id, body, version, props.fetchFn)
    if (outcome.ok) {
      stale.value = false
      emit('saved')
      return
    }
    const rejection = outcome.rejection
    if (rejection.problemType === 'stale-version') {
      // show the warning with the current state of the other change, also if reloading fails
      try {
        await reloadMetamodel(props.fetchFn)
      } finally {
        stale.value = true
      }
    } else if (rejection.problemType === 'conflict') {
      failure.value = t('metamodel.mandatoryConnection.exists')
    } else if (rejection.invalidFields.includes('metatypeId')) {
      failure.value = t('metamodel.mandatoryConnection.tooMany')
    } else {
      failure.value = rejectionMessage(rejection)
    }
  } catch {
    failure.value = t('common.backendUnreachable')
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <form class="flex flex-col gap-4" novalidate data-testid="mandatory-connection-form" @submit.prevent="submit()">
    <p class="text-sm text-muted">{{ t('metamodel.mandatoryConnection.dialogHint') }}</p>
    <UAlert v-if="failure" data-testid="mandatory-connection-failure" color="error" variant="subtle" :description="failure" />
    <CollisionWarning v-if="stale" @overwrite="submit(current?.version)" @discard="emit('cancel')">
      <p>{{ t('metamodel.collision.metatypeChanged', { name: current?.name ?? metatype.name }) }}</p>
    </CollisionWarning>
    <p v-if="connectionItems.length === 0" data-testid="mandatory-connection-no-types" class="text-sm">
      {{ t('metamodel.mandatoryConnection.noTypes') }}
    </p>
    <UFormField :label="t('metamodel.mandatoryConnection.connection')" name="connectionMetatypeId" :error="error" required>
      <USelect
        v-model="choice"
        data-testid="mandatory-connection-type"
        :items="connectionItems"
        :disabled="connectionItems.length === 0"
        :placeholder="t('metamodel.mandatoryConnection.selectConnection')"
        class="w-full"
      />
    </UFormField>
    <UFormField :label="t('metamodel.mandatoryConnection.other')" name="otherMetatypeId" :help="t('metamodel.mandatoryConnection.otherHelp')">
      <USelect v-model="other" data-testid="mandatory-connection-other" :items="otherItems" :disabled="!chosen" class="w-full" />
    </UFormField>
    <div v-if="!stale" class="flex justify-end gap-2">
      <UButton data-testid="mandatory-connection-cancel" color="neutral" variant="ghost" :label="t('common.cancel')" @click="emit('cancel')" />
      <UButton type="submit" data-testid="mandatory-connection-submit" :loading="submitting" :label="t('metamodel.save')" />
    </div>
  </form>
</template>
