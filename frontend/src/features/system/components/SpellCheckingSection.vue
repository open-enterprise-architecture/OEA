<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import {
  fetchSpellCheckingSettings,
  SPELL_CHECKING_LIMITS,
  testLanguageToolServer,
  updateSpellCheckingSettings,
  type SpellCheckingSettings,
} from '../../documentation/api/spellChecking'
import { rateLimitMessage, type Rejection } from '../../../shared/api/problem'
import { useUnsavedInputs } from '../../../shared/workspace/unsaved'
import { useIds } from '../../../shared/workspace/ids'

const ids = useIds(['spell-checking-title'])
// The section "Spell checking" of SCR-038 (design D1 of us-082-spell-checking; US-082, REQ-080 AC3 AC6): the LanguageTool
// server URL with its allowed internal hosts, "Test connection" (in the backend, also for an unsaved URL), "Save" with the
// version of the `ETag`, the dialog for a stale version and the notice that chapter text, descriptions and free-text properties are sent to the server. Shown to
// holders of `settings:manage` only (the page decides).
const props = defineProps<{ fetchFn?: typeof fetch }>()
const { t } = useI18n()

type TestState = { state: 'idle' } | { state: 'running' } | { state: 'ok' } | { state: 'failed'; reason: string }

const status = ref<'loading' | 'ready' | 'failed'>('loading')
const loadMessage = ref<string>()
const saved = ref<SpellCheckingSettings>({ languageToolUrl: null, allowedHosts: [] })
const version = ref(0)
const url = ref('')
const hosts = ref<string[]>([])
const newHost = ref('')
const errors = ref<Record<string, string>>({})
const message = ref<string>()
const saving = ref(false)
const justSaved = ref(false)
const stale = ref(false)
const test = ref<TestState>({ state: 'idle' })

const urlLimit = SPELL_CHECKING_LIMITS.url
const hostLimit = SPELL_CHECKING_LIMITS.host
const hostsFull = computed(() => hosts.value.length >= SPELL_CHECKING_LIMITS.hosts)
const newHostInvalid = computed(() => newHost.value.trim() === '' || newHost.value.trim().length > SPELL_CHECKING_LIMITS.host)
const dirty = computed(() => url.value.trim() !== (saved.value.languageToolUrl ?? '') || hosts.value.join('\n') !== saved.value.allowedHosts.join('\n'))
// asks before the tab closes while this form holds changes that are not saved (US-173, design D6 of us-173-work-area-tabs)
useUnsavedInputs({ dirty: () => dirty.value, names: () => [t('tabs.inputs.spell')] })

function adopt(settings: SpellCheckingSettings, next: number) {
  saved.value = { ...settings, allowedHosts: [...settings.allowedHosts] }
  version.value = next
  url.value = settings.languageToolUrl ?? ''
  hosts.value = [...settings.allowedHosts]
}

async function load() {
  status.value = 'loading'
  errors.value = {}
  const outcome = await fetchSpellCheckingSettings(props.fetchFn)
  if (outcome.ok) {
    adopt(outcome.value.settings, outcome.value.version)
    status.value = 'ready'
  } else {
    loadMessage.value = rateLimitMessage(outcome.rejection) ?? t('systemSettings.spellChecking.loadFailed')
    status.value = 'failed'
  }
}

onMounted(load)

function addHost() {
  const host = newHost.value.trim()
  if (hostsFull.value || newHostInvalid.value || hosts.value.some((entry) => entry.toLowerCase() === host.toLowerCase())) return
  hosts.value = [...hosts.value, host]
  newHost.value = ''
}

function removeHost(host: string) {
  hosts.value = hosts.value.filter((entry) => entry !== host)
}

function rejected(rejection: Rejection) {
  if (rejection.status === 412) {
    stale.value = true
    return
  }
  if (rejection.status === 422) {
    const fields = Object.fromEntries(rejection.invalidFields.map((field) => [field, t(`systemSettings.spellChecking.errors.${field}`)]))
    errors.value = Object.keys(fields).length > 0 ? fields : { generic: t('systemSettings.spellChecking.errors.generic') }
    return
  }
  message.value = rateLimitMessage(rejection) ?? t('systemSettings.spellChecking.errors.generic')
}

async function save() {
  saving.value = true
  errors.value = {}
  message.value = undefined
  justSaved.value = false
  const outcome = await updateSpellCheckingSettings({ languageToolUrl: url.value.trim(), allowedHosts: hosts.value }, version.value, props.fetchFn)
  saving.value = false
  if (!outcome.ok) {
    rejected(outcome.rejection)
    return
  }
  adopt(outcome.value.settings, outcome.value.version)
  justSaved.value = true
  test.value = { state: 'idle' }
}

async function runTest() {
  test.value = { state: 'running' }
  errors.value = {}
  const outcome = await testLanguageToolServer(url.value.trim(), hosts.value, props.fetchFn)
  if (!outcome.ok) {
    rejected(outcome.rejection)
    test.value = { state: 'idle' }
  } else {
    test.value = outcome.value.ok ? { state: 'ok' } : { state: 'failed', reason: outcome.value.reason ?? 'unreachable' }
  }
}

async function reloadStale() {
  stale.value = false
  await load()
}
</script>

<template>
  <section class="flex flex-col gap-5" :aria-labelledby="ids['spell-checking-title']" data-testid="spell-checking-section">
    <header class="flex flex-col gap-1">
      <h2 :id="ids['spell-checking-title']" class="text-lg font-semibold">{{ t('systemSettings.spellChecking.title') }}</h2>
      <p class="text-sm text-muted">{{ t('systemSettings.spellChecking.description') }}</p>
      <a class="text-sm text-primary underline" href="https://open-enterprise-architecture.github.io/OEA/administration/spell-checking" target="_blank" rel="noopener noreferrer" data-testid="spell-manual">{{ t('systemSettings.spellChecking.manual') }}</a>
    </header>

    <p v-if="status === 'loading'" class="text-sm text-muted" data-testid="spell-loading">{{ t('systemSettings.loading') }}</p>
    <UAlert v-else-if="status === 'failed'" color="error" variant="subtle" :description="loadMessage" data-testid="spell-load-failed" />
    <template v-else>
      <UAlert v-if="message" color="error" variant="subtle" :description="message" data-testid="spell-message" />
      <UAlert v-if="errors.generic" color="error" variant="subtle" :description="errors.generic" data-testid="spell-error" />

      <fieldset class="flex flex-col gap-3 rounded-md border border-default p-4">
        <legend class="px-1 font-medium">{{ t('systemSettings.spellChecking.title') }}</legend>
        <UFormField :label="t('systemSettings.spellChecking.url')" :hint="t('systemSettings.spellChecking.urlHint')" :error="errors.languageToolUrl">
          <UInput v-model="url" class="w-full" type="url" :maxlength="urlLimit" placeholder="http://languagetool:8010" data-testid="spell-url" />
        </UFormField>
        <UAlert color="warning" variant="subtle" icon="i-lucide-triangle-alert" :description="t('systemSettings.spellChecking.notice')" data-testid="spell-notice" />

        <div class="flex flex-col gap-2" data-testid="spell-allowed-hosts">
          <UFormField :label="t('systemSettings.spellChecking.hosts')" :hint="t('systemSettings.spellChecking.hostsHint')" :error="errors.allowedHosts">
            <form class="flex items-center gap-2" @submit.prevent="addHost">
              <UInput v-model="newHost" class="min-w-64 flex-1" :maxlength="hostLimit" :placeholder="t('systemSettings.spellChecking.host')" :aria-label="t('systemSettings.spellChecking.host')" :disabled="hostsFull" data-testid="spell-host-input" />
              <UButton type="submit" size="sm" color="neutral" variant="outline" icon="i-lucide-plus" :label="t('systemSettings.spellChecking.addHost')" :disabled="hostsFull || newHostInvalid" data-testid="spell-host-add" />
            </form>
          </UFormField>
          <p v-if="hostsFull" class="text-xs text-muted" data-testid="spell-hosts-full">{{ t('systemSettings.spellChecking.hostsFull') }}</p>
          <p v-if="hosts.length === 0" class="text-sm text-muted" data-testid="spell-hosts-empty">{{ t('systemSettings.spellChecking.noHosts') }}</p>
          <ul v-else class="flex flex-wrap gap-2">
            <li v-for="host in hosts" :key="host" class="flex items-center gap-1 rounded-md bg-elevated px-2 py-1 text-sm" data-testid="spell-host-item">
              <span>{{ host }}</span>
              <UButton size="xs" color="neutral" variant="ghost" icon="i-lucide-x" :aria-label="t('systemSettings.spellChecking.removeHost', { host })" data-testid="spell-host-remove" @click="removeHost(host)" />
            </li>
          </ul>
        </div>

        <div class="flex flex-wrap items-center gap-3">
          <UButton size="sm" color="neutral" variant="outline" :label="test.state === 'running' ? t('systemSettings.spellChecking.testing') : t('systemSettings.spellChecking.test')" :disabled="url.trim() === '' || test.state === 'running'" data-testid="spell-test" @click="runTest" />
          <p v-if="test.state === 'ok'" class="text-sm text-success" role="status" data-testid="spell-test-result">{{ t('systemSettings.spellChecking.testOk') }}</p>
          <p v-else-if="test.state === 'failed'" class="text-sm text-error" role="status" data-testid="spell-test-result">{{ t(`systemSettings.spellChecking.reason.${test.reason}`) }}</p>
        </div>
      </fieldset>

      <div class="flex items-center gap-3">
        <UButton :loading="saving" :disabled="!dirty" :label="saving ? t('systemSettings.spellChecking.saving') : t('systemSettings.spellChecking.save')" data-testid="spell-save" @click="save" />
        <span v-if="justSaved && !dirty" class="text-sm text-muted" data-testid="spell-saved">{{ t('systemSettings.spellChecking.saved') }}</span>
      </div>
    </template>

    <UModal v-model:open="stale" :dismissible="false" :title="t('systemSettings.spellChecking.stale.title')" :description="t('systemSettings.spellChecking.stale.body')">
      <template #body>
        <div class="flex flex-col gap-3" data-testid="spell-stale">
          <p>{{ t('systemSettings.spellChecking.stale.body') }}</p>
          <div class="flex justify-end">
            <UButton :label="t('systemSettings.spellChecking.stale.reload')" data-testid="spell-stale-reload" @click="reloadStale" />
          </div>
        </div>
      </template>
    </UModal>
  </section>
</template>
