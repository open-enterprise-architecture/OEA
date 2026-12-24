<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { rateLimitMessage, type Rejection } from '../../../shared/api/problem'
import { fetchCollaborationVersions, updateCollaborationVersions, VERSION_WINDOWS } from '../api/collaborationVersions'
import { useUnsavedInputs } from '../../../shared/workspace/unsaved'
import { useIds } from '../../../shared/workspace/ids'

const ids = useIds(['collab-versions-title'])
// The section "Versions of the diagram history" of SCR-038 (US-162; design D7 of us-162-diagram-co-editing): the idle window
// (1 to 60 minutes) and the maximum window (5 to 240 minutes, not below the idle window) of a version per author. A change
// applies to versions opened afterwards. A stale version opens the dialog with "Reload" (ADR-052). Holders of `settings:manage`.
const props = defineProps<{ fetchFn?: typeof fetch }>()
const { t } = useI18n()

const status = ref<'loading' | 'ready' | 'failed'>('loading')
const saved = ref({ idleMinutes: 2, maxMinutes: 15 })
const version = ref(0)
const idle = ref('2')
const max = ref('15')
const message = ref<string>()
const saving = ref(false)
const justSaved = ref(false)
const stale = ref(false)

const idleNumber = computed(() => Number(idle.value))
const maxNumber = computed(() => Number(max.value))
const idleValid = computed(() => idle.value.trim() !== '' && Number.isInteger(idleNumber.value) && idleNumber.value >= VERSION_WINDOWS.idle.min && idleNumber.value <= VERSION_WINDOWS.idle.max)
const maxInRange = computed(() => max.value.trim() !== '' && Number.isInteger(maxNumber.value) && maxNumber.value >= VERSION_WINDOWS.max.min && maxNumber.value <= VERSION_WINDOWS.max.max)
const maxValid = computed(() => maxInRange.value && (!idleValid.value || maxNumber.value >= idleNumber.value))
const dirty = computed(() => idle.value !== String(saved.value.idleMinutes) || max.value !== String(saved.value.maxMinutes))
// asks before the tab closes while this form holds changes that are not saved (US-173, design D6 of us-173-work-area-tabs)
useUnsavedInputs({ dirty: () => dirty.value, names: () => [t('tabs.inputs.collaboration')] })

async function load() {
  status.value = 'loading'
  const outcome = await fetchCollaborationVersions(props.fetchFn)
  if (!outcome.ok) {
    message.value = rateLimitMessage(outcome.rejection) ?? t('systemSettings.collaborationVersions.loadFailed')
    status.value = 'failed'
    return
  }
  adopt(outcome.value)
  status.value = 'ready'
}

function adopt(setting: { idleMinutes: number; maxMinutes: number; version?: number }) {
  saved.value = { idleMinutes: setting.idleMinutes, maxMinutes: setting.maxMinutes }
  version.value = setting.version ?? 0
  idle.value = String(setting.idleMinutes)
  max.value = String(setting.maxMinutes)
}

onMounted(load)

function rejected(rejection: Rejection) {
  if (rejection.status === 412) {
    stale.value = true
    return
  }
  message.value = rejection.status === 400 ? t('systemSettings.collaborationVersions.invalid') : (rateLimitMessage(rejection) ?? t('systemSettings.collaborationVersions.saveFailed'))
}

async function save() {
  if (!idleValid.value || !maxValid.value) return
  saving.value = true
  message.value = undefined
  justSaved.value = false
  const outcome = await updateCollaborationVersions({ idleMinutes: idleNumber.value, maxMinutes: maxNumber.value }, version.value, props.fetchFn)
  saving.value = false
  if (!outcome.ok) {
    rejected(outcome.rejection)
    return
  }
  adopt(outcome.value)
  justSaved.value = true
}

async function reloadStale() {
  stale.value = false
  await load()
}
</script>

<template>
  <section class="flex flex-col gap-5" :aria-labelledby="ids['collab-versions-title']" data-testid="collaboration-versions-section">
    <header class="flex flex-col gap-1">
      <h2 :id="ids['collab-versions-title']" class="text-lg font-semibold">{{ t('systemSettings.collaborationVersions.title') }}</h2>
      <p class="text-sm text-toned">{{ t('systemSettings.collaborationVersions.description') }}</p>
    </header>

    <p v-if="status === 'loading'" class="text-sm text-toned" data-testid="collaboration-versions-loading">{{ t('systemSettings.loading') }}</p>
    <UAlert v-else-if="status === 'failed'" color="error" variant="subtle" :description="message" data-testid="collaboration-versions-load-failed" />
    <template v-else>
      <UAlert v-if="message" color="error" variant="subtle" :description="message" data-testid="collaboration-versions-message" />
      <fieldset class="flex flex-col gap-3 rounded-md border border-default p-4">
        <legend class="px-1 font-medium">{{ t('systemSettings.collaborationVersions.title') }}</legend>
        <UFormField :label="t('systemSettings.collaborationVersions.idle')" :hint="t('systemSettings.collaborationVersions.idleHint', VERSION_WINDOWS.idle)" :error="idleValid ? undefined : t('systemSettings.collaborationVersions.idleInvalid', VERSION_WINDOWS.idle)">
          <UInput :model-value="idle" type="number" class="w-32" :min="VERSION_WINDOWS.idle.min" :max="VERSION_WINDOWS.idle.max" data-testid="collaboration-versions-idle" @update:model-value="(value: string | number | undefined) => (idle = String(value ?? ''))" />
        </UFormField>
        <UFormField :label="t('systemSettings.collaborationVersions.max')" :hint="t('systemSettings.collaborationVersions.maxHint', VERSION_WINDOWS.max)" :error="maxValid ? undefined : t('systemSettings.collaborationVersions.maxInvalid', VERSION_WINDOWS.max)">
          <UInput :model-value="max" type="number" class="w-32" :min="VERSION_WINDOWS.max.min" :max="VERSION_WINDOWS.max.max" data-testid="collaboration-versions-max" @update:model-value="(value: string | number | undefined) => (max = String(value ?? ''))" />
        </UFormField>
      </fieldset>
      <div class="flex items-center gap-3">
        <UButton :loading="saving" :disabled="!dirty || !idleValid || !maxValid" :label="saving ? t('systemSettings.collaborationVersions.saving') : t('systemSettings.collaborationVersions.save')" data-testid="collaboration-versions-save" @click="save" />
        <span v-if="justSaved && !dirty" class="text-sm text-toned" role="status" data-testid="collaboration-versions-saved">{{ t('systemSettings.collaborationVersions.saved') }}</span>
      </div>
    </template>

    <UModal v-model:open="stale" :dismissible="false" :title="t('systemSettings.rendering.stale.title')" :description="t('systemSettings.rendering.stale.body')">
      <template #body>
        <div class="flex flex-col gap-3" data-testid="collaboration-versions-stale">
          <p>{{ t('systemSettings.rendering.stale.body') }}</p>
          <div class="flex justify-end">
            <UButton :label="t('systemSettings.rendering.stale.reload')" data-testid="collaboration-versions-stale-reload" @click="reloadStale" />
          </div>
        </div>
      </template>
    </UModal>
  </section>
</template>
