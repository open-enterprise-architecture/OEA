<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { rateLimitMessage, type Rejection } from '../../../shared/api/problem'
import { useUnsavedInputs } from '../../../shared/workspace/unsaved'
import { useIds } from '../../../shared/workspace/ids'
import {
  APPROVAL_TIMEOUT,
  fetchPrivilegedChangeApproval,
  updatePrivilegedChangeApproval,
  type PrivilegedChangeApproval,
} from '../api/privilegedChangeApproval'

const ids = useIds(['four-eyes-title'])
// The section "Four-eyes approval" of SCR-038 (US-150, REQ-194; design D1 and D8 of us-150-four-eyes-approval): the switch,
// the timeout of a request in days (1 to 30) and "Save" with the version of the `ETag`. Switching off cancels the pending
// requests, so the section asks for confirmation first when there are some. Enabling needs two administrators (422), a
// stale version opens the dialog with "Reload" (ADR-052). Shown to holders of `settings:manage` only (the page decides).
const props = defineProps<{ fetchFn?: typeof fetch }>()
const { t } = useI18n()

const status = ref<'loading' | 'ready' | 'failed'>('loading')
const loadMessage = ref<string>()
const saved = ref<PrivilegedChangeApproval>({ enabled: false, timeoutDays: 7 })
const version = ref(0)
const pending = ref(0)
const enabled = ref(false)
const timeout = ref('7')
const message = ref<string>()
const saving = ref(false)
const justSaved = ref(false)
const cancelled = ref(0)
const stale = ref(false)
const confirming = ref(false)

const timeoutNumber = computed(() => Number(timeout.value))
const timeoutValid = computed(
  () =>
    timeout.value.trim() !== '' &&
    Number.isInteger(timeoutNumber.value) &&
    timeoutNumber.value >= APPROVAL_TIMEOUT.min &&
    timeoutNumber.value <= APPROVAL_TIMEOUT.max,
)
const dirty = computed(() => enabled.value !== saved.value.enabled || (timeoutValid.value && timeoutNumber.value !== saved.value.timeoutDays) || !timeoutValid.value)
// asks before the tab closes while this form holds changes that are not saved (US-173, design D6 of us-173-work-area-tabs)
useUnsavedInputs({ dirty: () => dirty.value, names: () => [t('tabs.inputs.fourEyes')] })
const switchingOff = computed(() => saved.value.enabled && !enabled.value)

function adopt(setting: PrivilegedChangeApproval) {
  saved.value = { enabled: setting.enabled, timeoutDays: setting.timeoutDays }
  version.value = setting.version ?? 0
  pending.value = setting.pendingCount ?? 0
  enabled.value = setting.enabled
  timeout.value = String(setting.timeoutDays)
}

async function load() {
  status.value = 'loading'
  message.value = undefined
  const outcome = await fetchPrivilegedChangeApproval(props.fetchFn)
  if (outcome.ok) {
    adopt(outcome.value)
    status.value = 'ready'
  } else {
    loadMessage.value = rateLimitMessage(outcome.rejection) ?? t('systemSettings.fourEyes.loadFailed')
    status.value = 'failed'
  }
}

onMounted(load)

function rejected(rejection: Rejection) {
  if (rejection.status === 412) {
    stale.value = true
    return
  }
  if (rejection.problemType === 'approval-needs-two-administrators') {
    message.value = t('systemSettings.fourEyes.needsTwo')
    return
  }
  if (rejection.status === 400) {
    message.value = t('systemSettings.fourEyes.timeoutInvalid', APPROVAL_TIMEOUT)
    return
  }
  message.value = rateLimitMessage(rejection) ?? t('systemSettings.fourEyes.saveFailed')
}

/** The save button: with pending requests, switching off asks first. */
function save() {
  if (!timeoutValid.value) return
  if (switchingOff.value && pending.value > 0) {
    confirming.value = true
    return
  }
  void commit()
}

async function commit() {
  confirming.value = false
  saving.value = true
  message.value = undefined
  justSaved.value = false
  cancelled.value = 0
  const outcome = await updatePrivilegedChangeApproval(
    { enabled: enabled.value, timeoutDays: timeoutNumber.value },
    version.value,
    props.fetchFn,
  )
  saving.value = false
  if (!outcome.ok) {
    rejected(outcome.rejection)
    return
  }
  adopt(outcome.value)
  cancelled.value = outcome.value.cancelledCount ?? 0
  justSaved.value = true
}

async function reloadStale() {
  stale.value = false
  await load()
}
</script>

<template>
  <section class="flex flex-col gap-5" :aria-labelledby="ids['four-eyes-title']" data-testid="four-eyes-section">
    <header class="flex flex-col gap-1">
      <h2 :id="ids['four-eyes-title']" class="text-lg font-semibold">{{ t('systemSettings.fourEyes.title') }}</h2>
      <p class="text-sm text-toned">{{ t('systemSettings.fourEyes.description') }}</p>
      <a class="text-sm text-primary underline" href="https://open-enterprise-architecture.github.io/OEA/administration/four-eyes-approval" target="_blank" rel="noopener noreferrer" data-testid="four-eyes-manual">{{ t('systemSettings.fourEyes.manual') }}</a>
    </header>

    <p v-if="status === 'loading'" class="text-sm text-toned" data-testid="four-eyes-loading">{{ t('systemSettings.loading') }}</p>
    <UAlert v-else-if="status === 'failed'" color="error" variant="subtle" :description="loadMessage" data-testid="four-eyes-load-failed" />
    <template v-else>
      <UAlert v-if="message" color="error" variant="subtle" :description="message" data-testid="four-eyes-message" />

      <fieldset class="flex flex-col gap-3 rounded-md border border-default p-4">
        <legend class="px-1 font-medium">{{ t('systemSettings.fourEyes.title') }}</legend>
        <USwitch v-model="enabled" :label="t('systemSettings.fourEyes.enabled')" data-testid="four-eyes-enabled" />
        <UFormField
          :label="t('systemSettings.fourEyes.timeout')"
          :hint="t('systemSettings.fourEyes.timeoutHint', APPROVAL_TIMEOUT)"
          :error="timeoutValid ? undefined : t('systemSettings.fourEyes.timeoutInvalid', APPROVAL_TIMEOUT)"
        >
          <UInput :model-value="timeout" type="number" class="w-32" :min="APPROVAL_TIMEOUT.min" :max="APPROVAL_TIMEOUT.max" data-testid="four-eyes-timeout" @update:model-value="(value: string | number | undefined) => (timeout = String(value ?? ''))" />
        </UFormField>
        <p class="text-sm text-toned" data-testid="four-eyes-pending">{{ t('systemSettings.fourEyes.pending', { count: pending }, pending) }}</p>
      </fieldset>

      <div class="flex items-center gap-3">
        <UButton
          :loading="saving"
          :disabled="!dirty || !timeoutValid"
          :label="saving ? t('systemSettings.fourEyes.saving') : t('systemSettings.fourEyes.save')"
          data-testid="four-eyes-save"
          @click="save"
        />
        <span v-if="justSaved && !dirty" class="text-sm text-toned" role="status" data-testid="four-eyes-saved">
          {{ cancelled > 0 ? t('systemSettings.fourEyes.savedCancelled', { count: cancelled }, cancelled) : t('systemSettings.fourEyes.saved') }}
        </span>
      </div>
    </template>

    <UModal v-model:open="confirming" :title="t('systemSettings.fourEyes.confirmTitle')" :description="t('systemSettings.fourEyes.confirm', { count: pending }, pending)">
      <template #body>
        <div class="flex flex-col gap-3" data-testid="four-eyes-confirm">
          <p>{{ t('systemSettings.fourEyes.confirm', { count: pending }, pending) }}</p>
          <div class="flex justify-end gap-2">
            <UButton color="neutral" variant="ghost" :label="t('common.cancel')" data-testid="four-eyes-confirm-cancel" @click="confirming = false" />
            <UButton :label="t('systemSettings.fourEyes.confirmSwitchOff')" data-testid="four-eyes-confirm-ok" @click="commit" />
          </div>
        </div>
      </template>
    </UModal>

    <UModal v-model:open="stale" :dismissible="false" :title="t('systemSettings.rendering.stale.title')" :description="t('systemSettings.rendering.stale.body')">
      <template #body>
        <div class="flex flex-col gap-3" data-testid="four-eyes-stale">
          <p>{{ t('systemSettings.rendering.stale.body') }}</p>
          <div class="flex justify-end">
            <UButton :label="t('systemSettings.rendering.stale.reload')" data-testid="four-eyes-stale-reload" @click="reloadStale" />
          </div>
        </div>
      </template>
    </UModal>
  </section>
</template>
