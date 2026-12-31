<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { RequestRejected } from '../../../shared/api/problem'
import { currentLanguage } from '../../../i18n'
import { fetchAuditEvent, type AuditEvent, type AuditEventChange } from '../api/auditLog'
import { actorText, eventLabel, objectText, outcomeLabel, problemText, propertyText, severityLabel, valueText } from '../state/labels'

// The details of an audit event beside the list (SCR-074, design D6 of us-182-read-audit-log): the changed properties with old
// and new value, "Restricted" and "No longer readable" instead of values, and the technical details with the IP address.
// Every stored string is shown as text.
const props = defineProps<{ eventId: number; targetName?: string | null; historyAllowed: boolean; fetchFn?: typeof fetch }>()
const emit = defineEmits<{ close: [] }>()
const { t } = useI18n()

const event = ref<AuditEvent>()
const failure = ref<string>()
const loading = ref(false)

async function load(id: number) {
  loading.value = true
  failure.value = undefined
  event.value = undefined
  try {
    const outcome = await fetchAuditEvent(id, props.fetchFn)
    if (id !== props.eventId) return
    if (outcome.ok) {
      event.value = outcome.value
    } else {
      failure.value = problemText(
        outcome.rejection,
        outcome.rejection.status === 404 ? t('auditLog.detailsNotFound') : t('auditLog.detailsFailed'),
      )
    }
  } catch (error) {
    if (id !== props.eventId) return
    failure.value = problemText(error instanceof RequestRejected ? error.rejection : undefined, t('auditLog.detailsFailed'))
  } finally {
    if (id === props.eventId) loading.value = false
  }
}

watch(() => props.eventId, (id) => void load(id), { immediate: true })

const changes = computed<AuditEventChange[]>(() => event.value?.changes ?? [])
const details = computed(() => Object.entries(event.value?.details ?? {}))

type ChangeKind = 'restricted' | 'unreadable' | 'notRecorded' | 'values'
function kind(change: AuditEventChange): ChangeKind {
  if (change.redacted) return 'restricted'
  if (change.unreadable) return 'unreadable'
  // only the name of a modeled person is recorded without values (design D7); another field without values was empty and stayed so
  if (change.isSystemField && change.propertyName === 'name' && change.oldValue == null && change.newValue == null) return 'notRecorded'
  return 'values'
}

function value(change: AuditEventChange, text: string | null | undefined): string {
  return text == null ? '' : text === '' ? t('auditLog.details.empty') : valueText(change, text)
}

function shown(entry: unknown): string {
  return typeof entry === 'string' ? entry : JSON.stringify(entry)
}

function time(value: string): string {
  return new Intl.DateTimeFormat(currentLanguage(), { dateStyle: 'medium', timeStyle: 'medium' }).format(new Date(value))
}
</script>

<template>
  <section class="flex flex-col gap-4 rounded-lg border border-default p-4" data-testid="audit-details" :aria-label="t('auditLog.details.title', { id: eventId })">
    <div class="flex items-start justify-between gap-2">
      <h2 class="text-lg font-semibold text-highlighted">{{ t('auditLog.details.title', { id: eventId }) }}</h2>
      <UButton data-testid="audit-details-close" color="neutral" variant="ghost" icon="i-lucide-x" :aria-label="t('auditLog.details.close')" @click="emit('close')" />
    </div>
    <p v-if="loading" class="text-sm text-muted" data-testid="audit-details-loading">{{ t('auditLog.loading') }}</p>
    <UAlert v-else-if="failure" data-testid="audit-details-failure" color="error" variant="subtle" :description="failure" />
    <template v-else-if="event">
      <dl class="grid grid-cols-[auto_1fr] gap-x-4 gap-y-1 text-sm" data-testid="audit-details-summary">
        <dt class="text-muted">{{ t('auditLog.details.time') }}</dt>
        <dd>{{ time(event.occurredAt) }}</dd>
        <dt class="text-muted">{{ t('auditLog.columns.event') }}</dt>
        <dd>{{ eventLabel(event.eventType) }} <span class="font-mono text-xs text-muted">{{ event.eventType }}</span></dd>
        <dt class="text-muted">{{ t('auditLog.details.actor') }}</dt>
        <dd>{{ actorText(event) }}</dd>
        <dt class="text-muted">{{ t('auditLog.details.object') }}</dt>
        <dd>
          {{ objectText({ targetType: event.targetType, targetId: event.targetId, targetName: targetName ?? event.entityName }) }}
          <RouterLink
            v-if="historyAllowed && event.entityId"
            data-testid="audit-details-history"
            class="ml-2 text-primary underline"
            :to="`/entities/${event.entityId}/history`"
          >{{ t('auditLog.details.openHistory') }}</RouterLink>
        </dd>
        <dt class="text-muted">{{ t('auditLog.columns.severity') }}</dt>
        <dd>{{ severityLabel(event.severity) }}</dd>
        <dt class="text-muted">{{ t('auditLog.columns.outcome') }}</dt>
        <dd>{{ outcomeLabel(event.outcome) }}</dd>
      </dl>

      <div class="flex flex-col gap-2">
        <h3 class="text-sm font-semibold text-highlighted">{{ t('auditLog.details.changes') }}</h3>
        <p v-if="changes.length === 0" class="text-sm text-muted" data-testid="audit-details-no-changes">{{ t('auditLog.details.noChanges') }}</p>
        <table v-else class="w-full text-left text-sm" data-testid="audit-changes">
          <thead class="text-toned">
            <tr>
              <th class="px-2 py-1 font-medium">{{ t('auditLog.details.property') }}</th>
              <th class="px-2 py-1 font-medium">{{ t('auditLog.details.oldValue') }}</th>
              <th class="px-2 py-1 font-medium">{{ t('auditLog.details.newValue') }}</th>
            </tr>
          </thead>
          <tbody class="divide-y divide-default">
            <tr v-for="(change, index) in changes" :key="index" data-testid="audit-change" :data-kind="kind(change)">
              <td class="px-2 py-1 align-top">{{ propertyText(change) }}<span v-if="change.isSystemField" class="ml-1 text-xs text-muted">({{ t('auditLog.details.systemField') }})</span></td>
              <template v-if="kind(change) === 'values'">
                <td class="px-2 py-1 align-top break-words" data-testid="audit-change-old">{{ value(change, change.oldValue) }}</td>
                <td class="px-2 py-1 align-top break-words" data-testid="audit-change-new">{{ value(change, change.newValue) }}</td>
              </template>
              <td v-else colspan="2" class="px-2 py-1 align-top text-muted" :title="t(`auditLog.details.${kind(change)}Hint`)" data-testid="audit-change-note">
                <UBadge color="neutral" variant="subtle" size="sm" :label="t(`auditLog.details.${kind(change)}`)" />
                <span class="ml-2 text-xs">{{ t(`auditLog.details.${kind(change)}Hint`) }}</span>
              </td>
            </tr>
          </tbody>
        </table>
      </div>

      <details class="text-sm" data-testid="audit-technical">
        <summary class="cursor-pointer font-semibold text-highlighted">{{ t('auditLog.details.technical') }}</summary>
        <dl class="mt-2 grid grid-cols-[auto_1fr] gap-x-4 gap-y-1">
          <dt class="text-muted">{{ t('auditLog.details.ip') }}</dt>
          <dd class="font-mono" data-testid="audit-ip">{{ event.sourceIp || '—' }}</dd>
          <dt class="text-muted">{{ t('auditLog.details.requestId') }}</dt>
          <dd class="font-mono break-all">{{ event.requestId || '—' }}</dd>
          <dt class="text-muted">{{ t('auditLog.details.source') }}</dt>
          <dd>{{ event.source }}</dd>
          <dt class="text-muted">{{ t('auditLog.details.agent') }}</dt>
          <dd class="break-words">{{ event.agentLabel || '—' }}</dd>
          <dt class="text-muted">{{ t('auditLog.details.agentRun') }}</dt>
          <dd class="break-words">{{ event.agentRun || '—' }}</dd>
          <dt class="text-muted">{{ t('auditLog.details.chainSeq') }}</dt>
          <dd class="font-mono">{{ event.chainSeq }}</dd>
          <dt class="text-muted">{{ t('auditLog.details.recordHash') }}</dt>
          <dd class="font-mono break-all">{{ event.recordHash }}</dd>
          <dt class="text-muted">{{ t('auditLog.details.details') }}</dt>
          <dd>
            <span v-if="details.length === 0">{{ t('auditLog.details.none') }}</span>
            <dl v-else class="grid grid-cols-[auto_1fr] gap-x-3" data-testid="audit-detail-list">
              <template v-for="[name, entry] in details" :key="name">
                <dt class="font-mono text-xs text-muted">{{ name }}</dt>
                <dd class="break-words">{{ shown(entry) }}</dd>
              </template>
            </dl>
          </dd>
        </dl>
      </details>
    </template>
  </section>
</template>
