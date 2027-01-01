<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { fetchCatalog, updateCatalog } from '../features/catalog/api/catalogs'
import { fetchDashboard, updateDashboard } from '../features/dashboard/api/dashboards'
import { fetchDiagram, updateDiagram } from '../features/diagram/api/diagrams'
import { rateLimitMessage, type Rejection } from '../shared/api/problem'
import { currentLanguage } from '../i18n'
import FieldNotice from '../shared/editing/FieldNotice.vue'
import { useFieldMerge } from '../shared/editing/fieldMerge'
import type { Values } from '../shared/editing/merge'
import { announceObjectSaved } from '../shared/editing/objectSaved'
import { differs, draftOf, dropDraft, keepDraft } from '../shared/editing/panelInputs'
import { backgroundFetch } from '../shared/live/backgroundFetch'
import { emitLive } from '../shared/live/live'
import { useLiveView } from '../shared/live/useLiveView'
import { renameInNavigation } from '../shared/state/navigation'
import { select, selectionKey, type ObjectSelection } from '../shared/state/selection'
import { session } from '../shared/state/session'
import { registerPanelInputs } from '../shared/workspace/unsaved'
import SpellTextarea from '../features/documentation/components/SpellTextarea.vue'

// The properties of a selected diagram, catalog or dashboard (US-170 AC2, design D5 of us-170-main-window) and the change of its name and
// description (US-174 AC7, design D3 and D8 of us-174-edit-in-properties-panel): name, description, scope or viewpoint, owner or creator and
// the last change, as far as the read of its page returns them, with a link "Open". Where the person may change the object (a diagram
// with `entity:write`, a catalog by the rule of its page, a dashboard by `canEdit`) the name and the description are inputs; "Save" uses the
// rules of the page, a name already taken shows at the name, and changes of others merge as in the panel of an entity. An object that may
// not be read shows as not available. A hidden panel reads nothing.
const props = defineProps<{ subject: ObjectSelection; visible: boolean; fetchFn?: typeof fetch }>()
const { t } = useI18n()

const NAME_MAX = 255
const DESCRIPTION_MAX = { diagram: 2000, catalog: 1000, dashboard: 2000 }

interface Facts {
  name: string
  description: string
  version: number
  editable: boolean
  /** a catalog and a dashboard send their scope with name and description */
  scope?: 'personal' | 'instance'
  rows: { label: string; value: string }[]
}

const facts = ref<Facts>()
const state = ref<'idle' | 'loading' | 'ready' | 'failed' | 'gone'>('idle')
const own = ref<Values>({})
const messages = ref<{ fields: Record<string, string>; general?: string }>({ fields: {} })
const saving = ref(false)
const goneMeanwhile = ref(false)
const staleNotice = ref(false)
const root = ref<HTMLElement>()
const form = ref<HTMLElement>()
const stored = ref(false)
let generation = 0
let loadedKey: string | undefined
let unmounted = false

const key = computed(() => selectionKey(props.subject)!)
const route = computed(() => `/${props.subject.kind}s/${encodeURIComponent(props.subject.id)}`)

const merge = useFieldMerge({
  ownValues: () => ({ ...own.value }),
  setOwn: (values) => {
    own.value = { ...values }
  },
  form,
  texts: {
    conflicts: (count) => t('editing.announce.conflicts', { count }, count),
    updated: (count) => t('live.updatedFields', { count }, count),
  },
})
const { notices } = merge
const dirty = computed(() => differs(merge.baseValues.value, own.value))
const canEdit = computed(() => facts.value?.editable === true && !goneMeanwhile.value)

function time(value: string): string {
  return new Intl.DateTimeFormat(currentLanguage(), { dateStyle: 'medium', timeStyle: 'short' }).format(new Date(value))
}

function granted(permission: string): boolean {
  return session.me?.permissions.some((entry) => entry.permission === permission) ?? false
}

async function read(fetchFn?: typeof fetch): Promise<Facts | undefined> {
  const { kind, id } = props.subject
  if (kind === 'diagram') {
    const diagram = await fetchDiagram(id, fetchFn)
    return diagram && {
      name: diagram.name,
      description: diagram.description ?? '',
      version: diagram.version,
      editable: granted('entity:write'),
      rows: [
        { label: t('mainWindow.properties.viewpoint'), value: diagram.viewpoint.name },
        { label: t('mainWindow.properties.createdBy'), value: diagram.createdBy.displayName },
        { label: t('mainWindow.properties.lastChange'), value: time(diagram.updatedAt) },
      ],
    }
  }
  if (kind === 'catalog') {
    const catalog = await fetchCatalog(id, fetchFn)
    return catalog && {
      name: catalog.name,
      description: catalog.description,
      version: catalog.version,
      // an instance catalog needs catalog:manage; a visible personal catalog is one's own (US-047)
      editable: catalog.scope === 'personal' || granted('catalog:manage'),
      scope: catalog.scope,
      rows: [
        { label: t('mainWindow.properties.scope'), value: catalog.scope === 'personal' ? t('navigation.personal') : catalog.primaryMetatypeName },
        { label: t('mainWindow.properties.createdBy'), value: catalog.createdBy.displayName },
        { label: t('mainWindow.properties.lastChange'), value: time(catalog.lastModifiedAt) },
      ],
    }
  }
  const dashboard = await fetchDashboard(id, fetchFn)
  return dashboard && {
    name: dashboard.name,
    description: dashboard.description,
    version: dashboard.version,
    editable: dashboard.canEdit === true,
    scope: dashboard.scope,
    rows: [
      { label: t('mainWindow.properties.scope'), value: dashboard.scope },
      { label: t('mainWindow.properties.owner'), value: dashboard.owner.displayName },
    ],
  }
}

function fieldsOf(value: Facts): Values {
  return { name: value.name, description: value.description }
}

/** Keeps the inputs for the same person after a session end; called after every change. */
function persist() {
  keepDraft({ key: key.value, name: facts.value?.name ?? props.subject.name, base: merge.currentBase(), own: { ...own.value }, version: facts.value?.version })
}

async function load() {
  const current = ++generation
  loadedKey = key.value
  facts.value = undefined
  state.value = 'loading'
  own.value = {}
  merge.forget()
  messages.value = { fields: {} }
  goneMeanwhile.value = false
  stored.value = false
  try {
    const value = await read(props.fetchFn)
    if (current !== generation) return
    facts.value = value
    state.value = value ? 'ready' : 'gone'
    if (!value) dropDraft(key.value)
    if (value) {
      const draft = draftOf(key.value)
      if (draft) {
        // the inputs of an earlier read of the same person: merged with what the server holds now
        merge.restore(draft.base, draft.own)
        merge.apply(fieldsOf(value), (field) => ({ shown: field === 'name' ? value.name : value.description }))
      } else if (value.editable) {
        merge.adopt(fieldsOf(value))
      }
      persist()
    }
  } catch {
    if (current === generation) state.value = 'failed'
  }
}

watch(
  [key, () => props.visible],
  ([, visible]) => {
    if (visible && loadedKey !== key.value) void load()
  },
  { immediate: true },
)
watch(key, () => {
  if (!props.visible) {
    generation += 1
    facts.value = undefined
    state.value = 'idle'
    loadedKey = undefined
  }
})

/** A newer read: the inputs are merged with it, never replaced. */
function takeRead(value: Facts) {
  facts.value = value
  state.value = 'ready'
  goneMeanwhile.value = false
  if (value.editable) merge.apply(fieldsOf(value), (field) => ({ shown: field === 'name' ? value.name : value.description }))
  persist()
}

// changes of others; a hidden panel remembers the hint and reads when it shows
useLiveView({
  concerns(event) {
    if (loadedKey !== key.value) return false
    if (event.type === 'changes') {
      const { kind, id } = props.subject
      // the stream names no diagrams: they are read again with the next `all`, `resync` or selection
      return event.all || (kind === 'catalog' && event.catalogs.includes(id)) || (kind === 'dashboard' && event.dashboards.includes(id))
    }
    return event.type === 'metamodel_updated' || event.type === 'access_changed'
  },
  busy: () => !props.visible || saving.value,
  async reload() {
    const current = generation
    const value = await read(backgroundFetch(props.fetchFn))
    if (current !== generation) return
    if (!value) {
      if (dirty.value) goneMeanwhile.value = true
      else {
        facts.value = undefined
        state.value = 'gone'
      }
      return
    }
    takeRead(value)
  },
})

function setValue(field: string, value: string | undefined) {
  own.value = { ...own.value, [field]: value ?? '' }
  stored.value = false
  if (messages.value.fields[field]) {
    const { [field]: _gone, ...rest } = messages.value.fields
    messages.value = { ...messages.value, fields: rest }
  }
  persist()
}

function discard() {
  own.value = { ...merge.currentBase() }
  merge.forgetNotices()
  messages.value = { fields: {} }
  staleNotice.value = false
  dropDraft(key.value)
  if (goneMeanwhile.value) {
    // only the inputs kept the form of the deleted object
    goneMeanwhile.value = false
    facts.value = undefined
    state.value = 'gone'
  }
}

function write(value: Facts, name: string, description: string) {
  const { kind, id } = props.subject
  if (kind === 'diagram') return updateDiagram(id, { name, description: description === '' ? null : description }, value.version, props.fetchFn)
  if (kind === 'catalog') return updateCatalog(id, { name, description, scope: value.scope ?? 'personal' }, value.version, props.fetchFn)
  return updateDashboard(id, { name, description, scope: value.scope ?? 'personal' }, value.version, props.fetchFn)
}

function showRejection(rejection: Rejection) {
  const text = rejection.errors?.[0]?.message ?? rejection.detail
  if (rejection.status === 422 || rejection.status === 409) {
    const fields: Record<string, string> = {}
    const general: string[] = []
    const named = rejection.invalidFields.length > 0 ? rejection.invalidFields : (rejection.errors ?? []).map((error) => error.field)
    for (const field of named) {
      if (field === 'name' || field === 'description') fields[field] = text ?? t('mainWindow.properties.edit.failed')
      else general.push(text ?? t('mainWindow.properties.edit.failed'))
    }
    if (named.length === 0) general.push(text ?? t('mainWindow.properties.edit.failed'))
    messages.value = { fields, ...(general.length > 0 ? { general: general.join(' ') } : {}) }
  } else if (rejection.status === 403) messages.value = { fields: {}, general: t('mainWindow.properties.edit.forbidden') }
  else if (rejection.status === 413) messages.value = { fields: {}, general: t('mainWindow.properties.edit.tooLarge') }
  else messages.value = { fields: {}, general: rateLimitMessage(rejection) ?? t('mainWindow.properties.edit.failed') }
  void nextTick(() => {
    const first = (['name', 'description'] as const).find((field) => messages.value.fields[field] !== undefined)
    if (first) form.value?.querySelector<HTMLElement>(`[data-field="${first}"] :is(input, textarea)`)?.focus()
  })
}

async function readAgain(): Promise<'merged' | 'gone' | 'failed'> {
  try {
    const value = await read(props.fetchFn)
    if (unmounted) return 'failed'
    if (!value) {
      goneMeanwhile.value = true
      return 'gone'
    }
    takeRead(value)
    return 'merged'
  } catch {
    return 'failed'
  }
}

async function save(): Promise<boolean> {
  stored.value = false
  if (saving.value || !canEdit.value || !facts.value) return false
  messages.value = { fields: {} }
  staleNotice.value = false
  saving.value = true
  const unseen = merge.seen()
  try {
    for (let attempt = 0; attempt < 3; attempt++) {
      const current = facts.value
      if (!current) return false
      const snapshot = { ...own.value }
      const outcome = await write(current, snapshot.name ?? current.name, snapshot.description ?? current.description)
      if (unmounted) return false
      if (outcome.ok) {
        const saved = outcome.value
        const name = saved.name
        const description = saved.description ?? ''
        merge.rebase({ ...merge.currentBase(), ...snapshot, name, description: snapshot.description !== undefined ? snapshot.description : description })
        facts.value = { ...current, name, description, version: saved.version }
        persist()
        stored.value = true
        const { kind, id } = props.subject
        announceObjectSaved({ kind, id, from: current.version, to: saved.version, name, description })
        renameInNavigation(kind, id, name)
        if (name !== props.subject.name) select({ ...props.subject, name })
        // the views of the writer read at once and not only with the next hint of the stream (design D9)
        emitLive({ type: 'changes', entities: [], catalogs: kind === 'catalog' ? [id] : [], dashboards: kind === 'dashboard' ? [id] : [], solutions: [], all: false })
        return true
      }
      const rejection = outcome.rejection
      if (rejection.status === 412) {
        const result = await readAgain()
        if (result === 'failed') {
          messages.value = { fields: {}, general: t('mainWindow.properties.edit.failed') }
          return false
        }
        if (result === 'gone' || unseen()) return false
        continue
      }
      if (rejection.status === 404) {
        goneMeanwhile.value = true
        return false
      }
      showRejection(rejection)
      return false
    }
    staleNotice.value = true
    return false
  } catch {
    messages.value = { fields: {}, general: t('common.backendUnreachable') }
    return false
  } finally {
    saving.value = false
  }
}

const off = registerPanelInputs({
  key: () => key.value,
  label: () => facts.value?.name ?? props.subject.name,
  // the inputs of an earlier read count also before the panel has read again
  dirty: () => differs(merge.currentBase(), own.value) || (state.value !== 'ready' && draftOf(key.value) !== undefined),
  save,
  discard,
})
onBeforeUnmount(() => {
  unmounted = true
  off()
})

/** The buttons go with the last input: the focus stays in the panel, so that the keyboard does not start at the page again. */
async function keepFocus() {
  await nextTick()
  if (!document.activeElement || document.activeElement === document.body) root.value?.focus()
}

async function onSubmit() {
  if (await save()) await keepFocus()
}

async function onDiscard() {
  discard()
  await keepFocus()
}

function fieldLabel(field: 'name' | 'description'): string {
  return t(`mainWindow.properties.edit.${field}`)
}
</script>

<template>
  <section ref="root" tabindex="-1" class="flex min-h-full flex-col gap-3 text-sm outline-none" data-testid="object-properties" :aria-label="t(`mainWindow.properties.kind.${subject.kind}`)" :aria-busy="state === 'loading'">
    <div class="flex flex-col gap-1">
      <p class="text-xs font-medium text-muted" data-testid="properties-heading">{{ t(`mainWindow.properties.kind.${subject.kind}`) }}</p>
      <h3 class="break-words text-base font-semibold text-highlighted" data-testid="properties-name">{{ facts?.name ?? subject.name }}</h3>
    </div>
    <div>
      <UButton :to="route" data-testid="properties-open" size="xs" color="neutral" variant="outline" icon="i-lucide-external-link" :label="t('mainWindow.properties.openObject')" />
    </div>
    <p role="status" class="sr-only" data-testid="properties-announcement">{{ stored ? t('mainWindow.properties.edit.saved') : merge.announcement.value }}</p>
    <p v-if="state === 'loading'" class="text-muted" data-testid="properties-loading">{{ t('mainWindow.properties.loading') }}</p>
    <UAlert v-else-if="state === 'failed'" color="error" variant="subtle" data-testid="properties-failed" :description="t('mainWindow.properties.failed')" />
    <UAlert v-else-if="state === 'gone'" color="neutral" variant="subtle" data-testid="properties-gone" :description="t('mainWindow.properties.notAvailable')" />
    <template v-else-if="facts">
      <UAlert v-if="goneMeanwhile" color="warning" variant="subtle" data-testid="properties-gone-meanwhile" :description="t('mainWindow.properties.edit.goneMeanwhile')" />
      <dl class="grid grid-cols-[max-content_1fr] gap-x-4 gap-y-2">
        <template v-if="!facts.editable">
          <dt class="text-muted">{{ t('mainWindow.properties.description') }}</dt>
          <dd data-testid="properties-description">{{ facts.description || t('mainWindow.properties.noDescription') }}</dd>
        </template>
        <template v-for="row in facts.rows" :key="row.label">
          <dt class="text-muted">{{ row.label }}</dt>
          <dd>{{ row.value }}</dd>
        </template>
      </dl>
      <form v-if="facts.editable" ref="form" class="flex flex-1 flex-col gap-3" novalidate data-testid="properties-form" @submit.prevent="onSubmit">
        <UAlert v-if="messages.general" color="error" variant="subtle" role="alert" data-testid="properties-message" :description="messages.general" />
        <UAlert v-if="staleNotice" color="warning" variant="subtle" data-testid="properties-changed-again" :description="t('mainWindow.properties.edit.changedAgain')" />
        <fieldset class="flex min-w-0 flex-col gap-3 border-0 p-0" :disabled="!canEdit">
          <div role="group" data-field="name" :aria-label="fieldLabel('name')" :aria-describedby="notices['name'] ? 'edit-notice-name' : undefined" :class="{ 'oea-live-changed': merge.highlight.isMarked('name') }">
            <UFormField :label="fieldLabel('name')" :error="messages.fields.name" data-testid="properties-field-name">
              <UInput :model-value="own.name ?? facts.name" class="w-full" :maxlength="NAME_MAX" :highlight="!!messages.fields.name" data-testid="properties-name-input" @update:model-value="(value: string | number | undefined) => setValue('name', String(value ?? ''))" />
              <FieldNotice field="name" :label="fieldLabel('name')" :notice="notices['name']" @take-over="merge.takeOver('name'); persist()" @keep="merge.dismiss('name')" />
            </UFormField>
          </div>
          <div role="group" data-field="description" :aria-label="fieldLabel('description')" :aria-describedby="notices['description'] ? 'edit-notice-description' : undefined" :class="{ 'oea-live-changed': merge.highlight.isMarked('description') }">
            <UFormField :label="fieldLabel('description')" :error="messages.fields.description" data-testid="properties-field-description">
              <SpellTextarea
                :model-value="own.description ?? facts.description"
                class="w-full"
                :rows="2"
                :maxlength="DESCRIPTION_MAX[subject.kind]"
                autoresize
                :highlight="!!messages.fields.description"
                :fetch-fn="fetchFn"
                data-testid="properties-description-input"
                @update:model-value="(value: string | undefined) => setValue('description', String(value ?? ''))"
              />
              <FieldNotice field="description" :label="fieldLabel('description')" :notice="notices['description']" @take-over="merge.takeOver('description'); persist()" @keep="merge.dismiss('description')" />
            </UFormField>
          </div>
        </fieldset>
        <div v-if="dirty" class="sticky bottom-0 mt-auto flex flex-wrap justify-end gap-2 bg-default py-2" data-testid="properties-buttons">
          <UButton color="neutral" variant="ghost" :disabled="saving" :label="t('mainWindow.properties.edit.discard')" data-testid="properties-discard" @click="onDiscard" />
          <UButton type="submit" :disabled="saving || !canEdit" :loading="saving" :label="t('mainWindow.properties.edit.save')" data-testid="properties-save" />
        </div>
      </form>
    </template>
  </section>
</template>
