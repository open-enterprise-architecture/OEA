<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, useTemplateRef } from 'vue'
import { useToast } from '@nuxt/ui/composables/useToast'
import { useI18n } from 'vue-i18n'
import { currentLanguage } from '../../../i18n'
import { live } from '../../../shared/live/live'
import { connection } from '../../../shared/offline/connection'
import { usePageTitle } from '../../../shared/workspace/pageTitle'
import { useRefreshWhenShown } from '../../../shared/workspace/refresh'
import type { DocumentKeeper, KeptEntry } from '../offline/documentKeeper'
import { currentDocumentKeeper } from '../offline/documentHost'
import type { KeptListed, ListedReason } from '../offline/keptContent'
import { resolvesText } from '../offline/keptTexts'
import KeptTextResolve from '../components/KeptTextResolve.vue'

// SCR-073 "Texts not applied" (US-179 AC5, design D5 of us-179-offline-document-text): the texts written offline that the runner did not
// apply (a chapter or document deleted, a read-only document, a name changed meanwhile, a text over 100,000 characters after the merge, a
// text that cannot be merged). The entries are on the left, the selected one on the right with the actions of its reason. The page works
// without a connection: only "Resolve" needs one. The names come from the record, so no request is needed to show an entry.
const props = defineProps<{ fetchFn?: typeof fetch }>()
const { t, te } = useI18n()
const toast = useToast()
usePageTitle(() => t('documentation.keptTexts.title'))

const keeper = ref<DocumentKeeper>()
const state = ref<'loading' | 'ready' | 'unavailable'>('loading')
const entries = ref<KeptEntry[]>([])
const selectedId = ref<string>()
const resolving = ref(false)
const confirming = ref(false)
const notice = ref<string>()
const busy = ref(false)
const heading = useTemplateRef<HTMLElement>('heading')
const entryButtons = ref<HTMLElement[]>([])
const connected = computed(() => connection.online && !live.interrupted)

const listedOf = (entry: KeptEntry) => entry.content as KeptListed
const selected = computed(() => entries.value.find((entry) => entry.recordId === selectedId.value))
const reasonOf = (reason: ListedReason) => te(`documentation.keptTexts.reason.${reason}`) ? t(`documentation.keptTexts.reason.${reason}`) : reason
/** The reason in words: for a read-only text the reason the document gave, when there is a text for it. */
const reasonTextOf = (entry: KeptListed) => (entry.detail && te(`documentation.readOnly.${entry.detail}`) ? t(`documentation.readOnly.${entry.detail}`) : reasonOf(entry.reason))
const dateOf = (entry: KeptEntry) => new Date(entry.updatedAt).toLocaleString(currentLanguage(), { dateStyle: 'medium', timeStyle: 'short' })
/** The actions of a reason (D5): a deleted or read-only text is copied or discarded, the others are resolved too. */
const canResolve = (entry: KeptListed) => entry.reason !== 'deleted' && entry.reason !== 'read-only'
const canCopy = (entry: KeptListed) => entry.reason !== 'renamed' && resolvesText(entry)

/** Reads the records of the person; the entry that was open and is gone (another tab removed it) disappears without an error. */
async function load(current: () => boolean = () => true) {
  const next = currentDocumentKeeper(props.fetchFn ? () => props.fetchFn : undefined)
  if (!next) {
    keeper.value = undefined
    state.value = 'unavailable'
    return
  }
  keeper.value = next
  await next.start()
  const all = await next.list()
  if (!current()) return
  entries.value = all.filter((entry) => entry.content.kind === 'listed')
  state.value = next.hasKey() || entries.value.length > 0 ? 'ready' : 'unavailable'
  if (!entries.value.some((entry) => entry.recordId === selectedId.value)) {
    if (selectedId.value !== undefined && resolving.value) notice.value = t('documentation.keptTexts.goneElsewhere')
    resolving.value = false
    confirming.value = false
    selectedId.value = entries.value[0]?.recordId
  }
}

let off: (() => void) | undefined
onMounted(async () => {
  await load()
  // a record that changes in this window (the runner lists one, a page leaves) shows at once; another tab's change with the next read
  off = keeper.value?.watch(() => void load())
})
onBeforeUnmount(() => {
  off?.()
})
useRefreshWhenShown((current) => load(current), { busy: () => resolving.value || confirming.value || busy.value })

function select(entry: KeptEntry) {
  if (resolving.value) return
  selectedId.value = entry.recordId
  confirming.value = false
  notice.value = undefined
}

async function copyText() {
  const entry = selected.value
  if (!entry) return
  try {
    await navigator.clipboard.writeText(listedOf(entry).own)
    toast.add({ title: t('documentation.keptTexts.copied'), color: 'success' })
  } catch {
    toast.add({ title: t('documentation.keptTexts.copyFailed'), color: 'error' })
  }
}

/** After an entry is gone the focus goes to the next entry, or to the heading when none is left. */
async function focusAfter(index: number) {
  await nextTick()
  const next = entries.value[Math.min(index, entries.value.length - 1)]
  const target = next ? entryButtons.value.find((button) => button.dataset.testid === `kept-entry-${next.recordId}`) : heading.value
  target?.focus()
}

async function discard() {
  const entry = selected.value
  const k = keeper.value
  if (!entry || !k) return
  busy.value = true
  const index = entries.value.indexOf(entry)
  // the record is held while it is deleted: not while another tab resolves it
  if (!(await k.acquire(entry.recordId, 0))) {
    busy.value = false
    notice.value = t('documentation.keptTexts.inUse')
    confirming.value = false
    return
  }
  await k.discard(entry.recordId)
  busy.value = false
  confirming.value = false
  notice.value = undefined
  await load()
  await focusAfter(index)
}

async function resolved(message: string) {
  const index = entries.value.findIndex((entry) => entry.recordId === selectedId.value)
  resolving.value = false
  notice.value = message
  await load()
  await focusAfter(Math.max(index, 0))
}

async function moved(message: string) {
  resolving.value = false
  notice.value = message
  await load()
}
</script>

<template>
  <div class="mx-auto flex max-w-6xl flex-col gap-4 p-6" data-testid="kept-texts">
    <h1 ref="heading" tabindex="-1" class="text-2xl font-semibold text-highlighted" data-testid="kept-texts-title">{{ t('documentation.keptTexts.title') }}</h1>
    <p class="text-sm text-muted">{{ t('documentation.keptTexts.intro') }}</p>

    <p v-if="state === 'loading'" class="text-sm text-muted">{{ t('documentation.keptTexts.loading') }}</p>
    <UAlert v-else-if="state === 'unavailable'" color="neutral" variant="subtle" :description="t('documentation.keptTexts.unavailable')" data-testid="kept-unavailable" />
    <template v-else>
      <UAlert v-if="notice" color="info" variant="subtle" :description="notice" data-testid="kept-notice" />
      <UAlert v-if="entries.length === 0" color="success" variant="subtle" icon="i-lucide-circle-check" :description="t('documentation.keptTexts.empty')" data-testid="kept-empty" />

      <div v-else class="grid gap-4 @4xl:grid-cols-[20rem_1fr]">
        <aside class="flex flex-col gap-1" data-testid="kept-list">
          <h2 class="text-sm font-medium text-muted">{{ t('documentation.keptTexts.list') }} ({{ entries.length }})</h2>
          <button
            v-for="entry in entries"
            :key="entry.recordId"
            ref="entryButtons"
            type="button"
            class="flex flex-col items-start gap-0.5 rounded-md px-2 py-1.5 text-start text-sm hover:bg-elevated"
            :class="entry.recordId === selectedId ? 'bg-elevated font-medium' : ''"
            :aria-current="entry.recordId === selectedId ? 'true' : undefined"
            :disabled="resolving && entry.recordId !== selectedId"
            :data-testid="`kept-entry-${entry.recordId}`"
            @click="select(entry)"
          >
            <span>{{ listedOf(entry).names.chapter }}</span>
            <span class="text-xs text-toned">{{ listedOf(entry).names.subject }} · {{ listedOf(entry).names.document }}</span>
            <UBadge color="warning" variant="subtle" size="sm" :label="t(`documentation.keptTexts.kind.${listedOf(entry).reason}`)" />
          </button>
        </aside>

        <KeptTextResolve v-if="selected && resolving" :key="selected.recordId" :entry="selected" :keeper="keeper!" :fetch-fn="fetchFn" @done="resolved" @moved="moved" @cancel="resolving = false" />
        <section v-else-if="selected" class="flex min-w-0 flex-col gap-3" data-testid="kept-detail">
          <h2 class="text-lg font-semibold">{{ t('documentation.keptTexts.chapter', { chapter: listedOf(selected).names.chapter, subject: listedOf(selected).names.subject }) }}</h2>
          <p class="text-sm text-muted">{{ listedOf(selected).names.document }} · {{ t('documentation.keptTexts.changedAt', { date: dateOf(selected) }) }}</p>
          <p class="text-sm" data-testid="kept-reason">
            <span class="font-medium">{{ t('documentation.keptTexts.reasonLabel') }}:</span> {{ reasonTextOf(listedOf(selected)) }}
          </p>
          <template v-if="canCopy(listedOf(selected))">
            <h3 class="text-sm font-medium">{{ t('documentation.keptTexts.ownText') }}</h3>
            <pre class="max-h-96 overflow-auto whitespace-pre-wrap rounded-md bg-elevated p-2 font-mono text-xs" data-testid="kept-own-text">{{ listedOf(selected).own }}</pre>
          </template>
          <div v-else class="text-sm" data-testid="kept-names">
            <p v-if="listedOf(selected).title">{{ t('documentation.keptTexts.titleField') }}: {{ listedOf(selected).title!.own }}</p>
            <p v-if="listedOf(selected).alias">{{ t('documentation.keptTexts.aliasField') }}: {{ listedOf(selected).alias!.own }}</p>
          </div>

          <div v-if="confirming" class="flex flex-col gap-2 rounded-md border border-default p-3" role="group" :aria-label="t('documentation.keptTexts.discard')" data-testid="kept-discard-ask">
            <p class="text-sm">{{ t('documentation.keptTexts.discardAsk') }}</p>
            <div class="flex gap-2">
              <UButton color="error" :loading="busy" :label="t('documentation.keptTexts.discardConfirm')" autofocus data-testid="kept-discard-confirm" @click="discard" />
              <UButton color="neutral" variant="outline" :disabled="busy" :label="t('documentation.keptTexts.discardKeep')" data-testid="kept-discard-cancel" @click="confirming = false" />
            </div>
          </div>
          <div v-else class="flex flex-wrap items-center gap-2" data-testid="kept-actions">
            <UButton v-if="canResolve(listedOf(selected))" :disabled="!connected" icon="i-lucide-git-merge" :label="t('documentation.keptTexts.resolve')" data-testid="kept-resolve" @click="resolving = true" />
            <UButton v-if="canCopy(listedOf(selected))" color="neutral" variant="outline" icon="i-lucide-copy" :label="t('documentation.keptTexts.copy')" data-testid="kept-copy" @click="copyText" />
            <UButton color="error" variant="outline" icon="i-lucide-trash-2" :label="t('documentation.keptTexts.discard')" data-testid="kept-discard" @click="confirming = true" />
            <span v-if="canResolve(listedOf(selected)) && !connected" class="text-xs text-muted" data-testid="kept-resolve-offline">{{ t('documentation.keptTexts.resolveOffline') }}</span>
          </div>
        </section>
      </div>
    </template>
  </div>
</template>
