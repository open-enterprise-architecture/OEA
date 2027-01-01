<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { rateLimitMessage } from '../../../shared/api/problem'
import { useUnsavedInputs } from '../../../shared/workspace/unsaved'
import { useIds } from '../../../shared/workspace/ids'
import { fetchPortalRelease, updatePortalRelease, type PortalReleaseSettings } from '../api/portalRelease'

const ids = useIds(['portal-release-title', 'portal-release-repository-hint', 'portal-release-notes-hint'])
// The section "Web portal" of SCR-038 (US-186, REQ-242; us-186-portal-release): whether the portal shows the repository, and
// whether it shows the sticky notes of the diagrams. The notes need the repository, so their switch is disabled without it and
// keeps its value. Shown to holders of `settings:manage` only (the page decides).
const props = defineProps<{ fetchFn?: typeof fetch }>()
const { t } = useI18n()

const status = ref<'loading' | 'ready' | 'failed'>('loading')
const saved = ref({ repositoryReleased: true, notesReleased: false })
const version = ref(0)
const repository = ref(true)
const notes = ref(false)
const message = ref<string>()
const saving = ref(false)
const justSaved = ref(false)
const stale = ref(false)

const dirty = computed(() => repository.value !== saved.value.repositoryReleased || notes.value !== saved.value.notesReleased)
useUnsavedInputs({ dirty: () => dirty.value, names: () => [t('tabs.inputs.portalRelease')] })

async function load() {
  status.value = 'loading'
  message.value = undefined
  const outcome = await fetchPortalRelease(props.fetchFn)
  if (!outcome.ok) {
    message.value = rateLimitMessage(outcome.rejection) ?? t('systemSettings.portalRelease.loadFailed')
    status.value = 'failed'
    return
  }
  adopt(outcome.value)
  status.value = 'ready'
}

function adopt(setting: PortalReleaseSettings) {
  saved.value = { repositoryReleased: setting.repositoryReleased, notesReleased: setting.notesReleased }
  version.value = setting.version ?? 0
  repository.value = setting.repositoryReleased
  notes.value = setting.notesReleased
}

onMounted(load)

async function save() {
  saving.value = true
  message.value = undefined
  justSaved.value = false
  const outcome = await updatePortalRelease({ repositoryReleased: repository.value, notesReleased: notes.value }, version.value, props.fetchFn)
  saving.value = false
  if (!outcome.ok) {
    if (outcome.rejection.status === 412) stale.value = true
    else message.value = rateLimitMessage(outcome.rejection) ?? t('systemSettings.portalRelease.saveFailed')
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
  <section class="flex flex-col gap-5" :aria-labelledby="ids['portal-release-title']" data-testid="portal-release-section">
    <header class="flex flex-col gap-1">
      <h2 :id="ids['portal-release-title']" class="text-lg font-semibold">{{ t('systemSettings.portalRelease.title') }}</h2>
      <p class="text-sm text-toned">{{ t('systemSettings.portalRelease.description') }}</p>
    </header>

    <p v-if="status === 'loading'" class="text-sm text-toned" data-testid="portal-release-loading">{{ t('systemSettings.loading') }}</p>
    <UAlert v-else-if="status === 'failed'" color="error" variant="subtle" :description="message" data-testid="portal-release-load-failed" />
    <template v-else>
      <UAlert v-if="message" color="error" variant="subtle" :description="message" data-testid="portal-release-message" />
      <fieldset class="flex flex-col gap-3 rounded-md border border-default p-4">
        <legend class="px-1 font-medium">{{ t('systemSettings.portalRelease.title') }}</legend>
        <div class="flex flex-col gap-1">
          <USwitch v-model="repository" :label="t('systemSettings.portalRelease.repository')" :aria-describedby="ids['portal-release-repository-hint']" data-testid="portal-release-repository" />
          <p :id="ids['portal-release-repository-hint']" class="text-sm text-toned">{{ t('systemSettings.portalRelease.repositoryHint') }}</p>
        </div>
        <div class="flex flex-col gap-1">
          <USwitch v-model="notes" :disabled="!repository" :label="t('systemSettings.portalRelease.notes')" :aria-describedby="ids['portal-release-notes-hint']" data-testid="portal-release-notes" />
          <p :id="ids['portal-release-notes-hint']" class="text-sm text-toned">{{ t('systemSettings.portalRelease.notesHint') }}</p>
        </div>
      </fieldset>
      <div class="flex items-center gap-3">
        <UButton :loading="saving" :disabled="!dirty" :label="saving ? t('systemSettings.portalRelease.saving') : t('systemSettings.portalRelease.save')" data-testid="portal-release-save" @click="save" />
        <span v-if="justSaved && !dirty" class="text-sm text-toned" role="status" data-testid="portal-release-saved">{{ t('systemSettings.portalRelease.saved') }}</span>
      </div>
    </template>

    <UModal v-model:open="stale" :dismissible="false" :title="t('systemSettings.rendering.stale.title')" :description="t('systemSettings.rendering.stale.body')">
      <template #body>
        <div class="flex flex-col gap-3" data-testid="portal-release-stale">
          <p>{{ t('systemSettings.rendering.stale.body') }}</p>
          <div class="flex justify-end">
            <UButton :label="t('systemSettings.rendering.stale.reload')" data-testid="portal-release-stale-reload" @click="reloadStale" />
          </div>
        </div>
      </template>
    </UModal>
  </section>
</template>
