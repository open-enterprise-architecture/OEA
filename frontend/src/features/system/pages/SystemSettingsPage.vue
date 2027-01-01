<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import {
  fetchRenderingSettings,
  RENDERING_LIMITS,
  testPlantumlServer,
  updateRenderingSettings,
  type DiagramRenderingSettings,
} from '../../documentation/api/diagramRendering'
import { rateLimitMessage, type Rejection } from '../../../shared/api/problem'
import { testDrawioEditor, type DrawioTestResult } from '../../documentation/state/drawio/connectionTest'
import { refreshSession, session } from '../../../shared/state/session'
import CollaborationVersionsSection from '../components/CollaborationVersionsSection.vue'
import FourEyesApprovalSection from '../components/FourEyesApprovalSection.vue'
import PortalReleaseSection from '../components/PortalReleaseSection.vue'
import SpellCheckingSection from '../components/SpellCheckingSection.vue'
import { confirmInputsLost, useUnsavedInputs } from '../../../shared/workspace/unsaved'
import { useIds } from '../../../shared/workspace/ids'
import { useRefreshWhenShown } from '../../../shared/workspace/refresh'

const ids = useIds(['rendering-title'])
// SCR-038 "System settings" (design D9 of us-078-plantuml-drawio): in this change the page holds the section "Diagram
// rendering" for holders of `settings:manage`: the PlantUML server URL with its allowed internal hosts and the Draw.io
// editor URL, a "Test connection" for each, "Save" and the dialog for a stale version. The PlantUML test runs in the
// backend; the Draw.io test runs in the browser against the saved URL. A save that changes the Draw.io URL reloads the
// page, so that the content security policy of the new URL applies. The section "Spell checking" of change us-082-spell-checking
// follows below it (component `SpellCheckingSection`), and the section "Four-eyes approval" of change us-150-four-eyes-approval (component `FourEyesApprovalSection`).
const props = defineProps<{
  fetchFn?: typeof fetch
  /** reloads the page after a changed Draw.io URL */
  reload?: () => void
  /** the test of the Draw.io editor, which loads it in a frame */
  drawioTest?: (url: string, entitySearch: boolean) => Promise<DrawioTestResult>
}>()
const { t } = useI18n()

type TestState = { state: 'idle' } | { state: 'running' } | { state: 'ok' } | { state: 'failed'; reason: string }

const canManage = computed(() => (session.me?.permissions ?? []).some((entry) => entry.permission === 'settings:manage'))
const status = ref<'loading' | 'ready' | 'failed'>('loading')
const loadMessage = ref<string>()
const saved = ref<DiagramRenderingSettings>({ plantumlServerUrl: null, allowedHosts: [], drawioEditorUrl: null, drawioEntitySearch: false })
const version = ref(0)
const plantumlUrl = ref('')
const drawioUrl = ref('')
const drawioSearch = ref(false)
const hosts = ref<string[]>([])
const newHost = ref('')
const errors = ref<Record<string, string>>({})
const message = ref<string>()
const saving = ref(false)
const justSaved = ref(false)
const stale = ref(false)
const plantumlTest = ref<TestState>({ state: 'idle' })
const drawioTestState = ref<TestState>({ state: 'idle' })

const urlLimit = RENDERING_LIMITS.url
const hostLimit = RENDERING_LIMITS.host
const hostsFull = computed(() => hosts.value.length >= RENDERING_LIMITS.hosts)
const newHostInvalid = computed(() => newHost.value.trim() === '' || newHost.value.trim().length > RENDERING_LIMITS.host)
const dirty = computed(
  () =>
    plantumlUrl.value.trim() !== (saved.value.plantumlServerUrl ?? '') ||
    drawioUrl.value.trim() !== (saved.value.drawioEditorUrl ?? '') ||
    drawioSearch.value !== saved.value.drawioEntitySearch ||
    hosts.value.join('\n') !== saved.value.allowedHosts.join('\n'),
)
// asks before the tab closes while this form holds changes that are not saved (US-173, design D6 of us-173-work-area-tabs)
useUnsavedInputs({ dirty: () => dirty.value, names: () => [t('tabs.inputs.rendering')] })
// the editor is framed by the page that loaded with its URL: the test needs the saved value (design D9)
const drawioChanged = computed(() => drawioUrl.value.trim() !== (saved.value.drawioEditorUrl ?? '') || drawioSearch.value !== saved.value.drawioEntitySearch)
// the entity search needs an editor URL (the contract answers 422 otherwise): without one the switch is off and disabled
const drawioSearchAvailable = computed(() => drawioUrl.value.trim() !== '')
watch(drawioSearchAvailable, (available) => {
  if (!available) drawioSearch.value = false
})
const drawioTestable = computed(() => !drawioChanged.value && (saved.value.drawioEditorUrl ?? '') !== '')

function adopt(settings: DiagramRenderingSettings, next: number) {
  saved.value = { ...settings, allowedHosts: [...settings.allowedHosts] }
  version.value = next
  plantumlUrl.value = settings.plantumlServerUrl ?? ''
  drawioUrl.value = settings.drawioEditorUrl ?? ''
  drawioSearch.value = settings.drawioEntitySearch
  hosts.value = [...settings.allowedHosts]
}

async function load() {
  status.value = 'loading'
  errors.value = {}
  const outcome = await fetchRenderingSettings(props.fetchFn)
  if (outcome.ok) {
    adopt(outcome.value.settings, outcome.value.version)
    status.value = 'ready'
  } else {
    loadMessage.value = rateLimitMessage(outcome.rejection) ?? t('systemSettings.loadFailed')
    status.value = 'failed'
  }
}

/** The saved settings again; what is typed is never replaced (the unsaved input makes the page busy, design D8 of us-173-work-area-tabs). */
async function readAgain(current: () => boolean) {
  if (!canManage.value || status.value !== 'ready') return
  const outcome = await fetchRenderingSettings(props.fetchFn)
  if (outcome.ok && current()) adopt(outcome.value.settings, outcome.value.version)
}
useRefreshWhenShown(readAgain, { busy: () => dirty.value || saving.value })

onMounted(async () => {
  await refreshSession(props.fetchFn)
  if (canManage.value) await load()
  else status.value = 'ready'
})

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
    const fields = Object.fromEntries(rejection.invalidFields.map((field) => [field, t(`systemSettings.rendering.errors.${field}`)]))
    errors.value = Object.keys(fields).length > 0 ? fields : { generic: t('systemSettings.rendering.errors.generic') }
    return
  }
  message.value = rateLimitMessage(rejection) ?? t('systemSettings.rendering.errors.generic')
}

async function save() {
  saving.value = true
  errors.value = {}
  message.value = undefined
  justSaved.value = false
  const drawioBefore = saved.value.drawioEditorUrl ?? ''
  const outcome = await updateRenderingSettings(
    { plantumlServerUrl: plantumlUrl.value.trim(), allowedHosts: hosts.value, drawioEditorUrl: drawioUrl.value.trim(), drawioEntitySearch: drawioSearch.value },
    version.value,
    props.fetchFn,
  )
  saving.value = false
  if (!outcome.ok) {
    rejected(outcome.rejection)
    return
  }
  adopt(outcome.value.settings, outcome.value.version)
  justSaved.value = true
  plantumlTest.value = drawioTestState.value = { state: 'idle' }
  if ((outcome.value.settings.drawioEditorUrl ?? '') !== drawioBefore) {
    // the reload loses what other tabs hold unsaved: they are asked first (design D6 of us-173-work-area-tabs)
    if (await confirmInputsLost()) (props.reload ?? (() => window.location.reload()))()
  }
}

async function testPlantuml() {
  plantumlTest.value = { state: 'running' }
  const outcome = await testPlantumlServer(plantumlUrl.value.trim(), hosts.value, props.fetchFn)
  if (!outcome.ok) {
    rejected(outcome.rejection)
    plantumlTest.value = { state: 'idle' }
  } else {
    plantumlTest.value = outcome.value.ok ? { state: 'ok' } : { state: 'failed', reason: outcome.value.reason ?? 'unreachable' }
  }
}

async function testDrawio() {
  drawioTestState.value = { state: 'running' }
  const result = await (props.drawioTest ?? testDrawioEditor)(saved.value.drawioEditorUrl ?? '', saved.value.drawioEntitySearch)
  drawioTestState.value = result.ok ? { state: 'ok' } : { state: 'failed', reason: result.reason }
}

async function reloadStale() {
  stale.value = false
  await load()
}
</script>

<template>
  <div class="flex max-w-3xl flex-col gap-6 p-4" data-testid="system-settings">
    <h1 class="text-xl font-semibold">{{ t('systemSettings.title') }}</h1>
    <p v-if="status === 'loading'" class="text-sm text-muted" data-testid="settings-loading">{{ t('systemSettings.loading') }}</p>
    <UAlert v-else-if="status === 'failed'" color="error" variant="subtle" :description="loadMessage" data-testid="settings-load-failed" />
    <UAlert v-else-if="!canManage" color="neutral" variant="subtle" :description="t('systemSettings.noAccess')" data-testid="settings-no-access" />

    <section v-else class="flex flex-col gap-5" :aria-labelledby="ids['rendering-title']" data-testid="rendering-section">
      <header class="flex flex-col gap-1">
        <h2 :id="ids['rendering-title']" class="text-lg font-semibold">{{ t('systemSettings.rendering.title') }}</h2>
        <p class="text-sm text-muted">{{ t('systemSettings.rendering.description') }}</p>
        <a class="text-sm text-primary underline" href="https://open-enterprise-architecture.github.io/OEA/administration/diagram-rendering" target="_blank" rel="noopener noreferrer" data-testid="rendering-manual">{{ t('systemSettings.rendering.manual') }}</a>
      </header>

      <UAlert v-if="message" color="error" variant="subtle" :description="message" data-testid="settings-message" />
      <UAlert v-if="errors.generic" color="error" variant="subtle" :description="errors.generic" data-testid="settings-error" />

      <fieldset class="flex flex-col gap-3 rounded-md border border-default p-4">
        <legend class="px-1 font-medium">{{ t('systemSettings.rendering.plantuml.title') }}</legend>
        <UFormField :label="t('systemSettings.rendering.plantuml.url')" :hint="t('systemSettings.rendering.plantuml.urlHint')" :error="errors.plantumlServerUrl">
          <UInput v-model="plantumlUrl" class="w-full" type="url" :maxlength="urlLimit" placeholder="https://plantuml.example.org" data-testid="plantuml-url" />
        </UFormField>

        <div class="flex flex-col gap-2" data-testid="allowed-hosts">
          <UFormField :label="t('systemSettings.rendering.plantuml.hosts')" :hint="t('systemSettings.rendering.plantuml.hostsHint')" :error="errors.allowedHosts">
            <form class="flex items-center gap-2" @submit.prevent="addHost">
              <UInput v-model="newHost" class="min-w-64 flex-1" :maxlength="hostLimit" :placeholder="t('systemSettings.rendering.plantuml.host')" :aria-label="t('systemSettings.rendering.plantuml.host')" :disabled="hostsFull" data-testid="host-input" />
              <UButton type="submit" size="sm" color="neutral" variant="outline" icon="i-lucide-plus" :label="t('systemSettings.rendering.plantuml.addHost')" :disabled="hostsFull || newHostInvalid" data-testid="host-add" />
            </form>
          </UFormField>
          <p v-if="hostsFull" class="text-xs text-muted" data-testid="hosts-full">{{ t('systemSettings.rendering.plantuml.hostsFull') }}</p>
          <p v-if="hosts.length === 0" class="text-sm text-muted" data-testid="hosts-empty">{{ t('systemSettings.rendering.plantuml.noHosts') }}</p>
          <ul v-else class="flex flex-wrap gap-2">
            <li v-for="host in hosts" :key="host" class="flex items-center gap-1 rounded-md bg-elevated px-2 py-1 text-sm" data-testid="host-item">
              <span>{{ host }}</span>
              <UButton size="xs" color="neutral" variant="ghost" icon="i-lucide-x" :aria-label="t('systemSettings.rendering.plantuml.removeHost', { host })" data-testid="host-remove" @click="removeHost(host)" />
            </li>
          </ul>
        </div>

        <div class="flex flex-wrap items-center gap-3">
          <UButton size="sm" color="neutral" variant="outline" :label="plantumlTest.state === 'running' ? t('systemSettings.rendering.testing') : t('systemSettings.rendering.test')" :disabled="plantumlUrl.trim() === '' || plantumlTest.state === 'running'" data-testid="plantuml-test" @click="testPlantuml" />
          <p v-if="plantumlTest.state === 'ok'" class="text-sm text-success" role="status" data-testid="plantuml-test-result">{{ t('systemSettings.rendering.testOk') }}</p>
          <p v-else-if="plantumlTest.state === 'failed'" class="text-sm text-error" role="status" data-testid="plantuml-test-result">{{ t(`systemSettings.rendering.reason.${plantumlTest.reason}`) }}</p>
        </div>
      </fieldset>

      <fieldset class="flex flex-col gap-3 rounded-md border border-default p-4">
        <legend class="px-1 font-medium">{{ t('systemSettings.rendering.drawio.title') }}</legend>
        <UFormField :label="t('systemSettings.rendering.drawio.url')" :hint="t('systemSettings.rendering.drawio.urlHint')" :error="errors.drawioEditorUrl">
          <UInput v-model="drawioUrl" class="w-full" type="url" :maxlength="urlLimit" placeholder="https://drawio.example.org" data-testid="drawio-url" />
        </UFormField>
        <UFormField :hint="drawioSearchAvailable ? t('systemSettings.rendering.drawio.entitySearchHint') : t('systemSettings.rendering.drawio.entitySearchNeedsUrl')" :error="errors.drawioEntitySearch">
          <USwitch v-model="drawioSearch" :label="t('systemSettings.rendering.drawio.entitySearch')" :disabled="!drawioSearchAvailable" data-testid="drawio-entity-search" />
        </UFormField>
        <div class="flex flex-wrap items-center gap-3">
          <UButton size="sm" color="neutral" variant="outline" :label="drawioTestState.state === 'running' ? t('systemSettings.rendering.testing') : t('systemSettings.rendering.test')" :disabled="!drawioTestable || drawioTestState.state === 'running'" data-testid="drawio-test" @click="testDrawio" />
          <span v-if="drawioChanged" class="text-xs text-muted" data-testid="drawio-save-first">{{ t('systemSettings.rendering.drawio.saveFirst') }}</span>
          <p v-if="drawioTestState.state === 'ok'" class="text-sm text-success" role="status" data-testid="drawio-test-result">{{ t('systemSettings.rendering.testOk') }}</p>
          <p v-else-if="drawioTestState.state === 'failed'" class="text-sm text-error" role="status" data-testid="drawio-test-result">{{ t(`systemSettings.rendering.reason.${drawioTestState.reason}`) }}</p>
        </div>
      </fieldset>

      <div class="flex items-center gap-3">
        <UButton :loading="saving" :disabled="!dirty" :label="saving ? t('systemSettings.rendering.saving') : t('systemSettings.rendering.save')" data-testid="settings-save" @click="save" />
        <span v-if="justSaved && !dirty" class="text-sm text-muted" data-testid="settings-saved">{{ t('systemSettings.rendering.saved') }}</span>
      </div>
    </section>

    <SpellCheckingSection v-if="status === 'ready' && canManage" :fetch-fn="fetchFn" />
    <FourEyesApprovalSection v-if="status === 'ready' && canManage" :fetch-fn="fetchFn" />
    <CollaborationVersionsSection v-if="status === 'ready' && canManage" :fetch-fn="fetchFn" />
    <PortalReleaseSection v-if="status === 'ready' && canManage" :fetch-fn="fetchFn" />

    <UModal v-model:open="stale" :dismissible="false" :title="t('systemSettings.rendering.stale.title')" :description="t('systemSettings.rendering.stale.body')">
      <template #body>
        <div class="flex flex-col gap-3" data-testid="settings-stale">
          <p>{{ t('systemSettings.rendering.stale.body') }}</p>
          <div class="flex justify-end">
            <UButton :label="t('systemSettings.rendering.stale.reload')" data-testid="settings-stale-reload" @click="reloadStale" />
          </div>
        </div>
      </template>
    </UModal>
  </div>
</template>
