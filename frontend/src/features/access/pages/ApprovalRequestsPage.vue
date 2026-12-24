<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { currentLanguage } from '../../../i18n'
import { rateLimitMessage, RequestRejected, type Rejection } from '../../../shared/api/problem'
import { refreshSession, session } from '../../../shared/state/session'
import { useRefreshWhenShown } from '../../../shared/workspace/refresh'
import {
  APPROVAL_KINDS,
  APPROVAL_REASON_LIMIT,
  APPROVAL_STATUSES,
  approveRequest,
  fetchApprovalRequests,
  rejectRequest,
  type ApprovalKind,
  type ApprovalRequest,
  type ApprovalStatus,
} from '../api/approvals'

// SCR-071 "Approval requests" (US-150, REQ-194; design D8 of us-150-four-eyes-approval): the requests of four-eyes approval
// by status and kind (both kept in the URL), "Approve" with an optional comment, "Reject" with a required reason, and
// "Withdraw" for the own request. "Approve" is disabled for the own request and for the assignee; the server decides the
// rest (a member of the mapped group, a holder of the role) and answers 403 `self-approval`. Needs role:assign.
const props = defineProps<{ fetchFn?: typeof fetch }>()
const { t } = useI18n()
const route = useRoute()
const router = useRouter()

const canAssign = computed(() => (session.me?.permissions ?? []).some((entry) => entry.permission === 'role:assign'))

function queryValue(name: string): string | undefined {
  const value = route.query[name]
  return typeof value === 'string' ? value : undefined
}
const status = computed<ApprovalStatus>(() => {
  const value = queryValue('status')
  return APPROVAL_STATUSES.find((entry) => entry === value) ?? 'pending'
})
const kind = computed<ApprovalKind | undefined>(() => APPROVAL_KINDS.find((entry) => entry === queryValue('kind')))

const items = ref<ApprovalRequest[]>([])
const total = ref(0)
const page = ref(0)
const loaded = ref(false)
const loading = ref(false)
const failure = ref<string>()
const notice = ref<string>()
const message = ref<string>()

type Dialog = { action: 'approve' | 'reject'; request: ApprovalRequest }
const dialog = ref<Dialog>()
const text = ref('')
const working = ref(false)
const dialogMessage = ref<string>()

const reasonRequired = computed(() => dialog.value?.action === 'reject')
const textTrimmed = computed(() => text.value.trim())
const rejectDisabled = computed(() => reasonRequired.value && textTrimmed.value === '')

const statusOptions = computed(() => APPROVAL_STATUSES.map((value) => ({ value, label: t(`approvals.status.${value}`) })))
const kindOptions = computed(() => [
  { value: 'all', label: t('approvals.kind.all') },
  ...APPROVAL_KINDS.map((value) => ({ value, label: t(`approvals.kind.${value}`) })),
])

async function load(more = false) {
  loading.value = true
  failure.value = undefined
  const next = more ? page.value + 1 : 0
  try {
    const result = await fetchApprovalRequests({ status: status.value, kind: kind.value, page: next }, props.fetchFn)
    items.value = more ? [...items.value, ...result.items] : result.items
    total.value = result.page.totalElements
    page.value = next
  } catch (error) {
    failure.value = rateLimitMessage(error instanceof RequestRejected ? error.rejection : undefined) ?? t('approvals.loadFailed')
  } finally {
    loading.value = false
    loaded.value = true
  }
}

/** Reads the loaded pages again, in one list, and keeps the shown ones when it fails (design D8 of us-173-work-area-tabs). */
async function readAgain(current: () => boolean) {
  if (!canAssign.value) return
  const key = () => `${status.value}|${kind.value}|${page.value}`
  const started = key()
  const same = () => current() && key() === started
  let all: typeof items.value = []
  let count = total.value
  for (let index = 0; index <= page.value; index++) {
    const result = await fetchApprovalRequests({ status: status.value, kind: kind.value, page: index }, props.fetchFn)
    if (!same()) return
    all = [...all, ...result.items]
    count = result.page.totalElements
  }
  items.value = all
  total.value = count
}
useRefreshWhenShown(readAgain, { busy: () => working.value || loading.value })

onMounted(async () => {
  await refreshSession(props.fetchFn)
  if (!canAssign.value) {
    loaded.value = true
    return
  }
  await load()
})

watch([status, kind], () => {
  if (canAssign.value) void load()
})

function setFilter(name: 'status' | 'kind', value: string) {
  const query = { ...route.query }
  if (value === 'all' || (name === 'status' && value === 'pending')) delete query[name]
  else query[name] = value
  void router.replace({ query })
}

const me = computed(() => session.me?.principal)
function isOwn(request: ApprovalRequest): boolean {
  return me.value !== undefined && request.requestedBy.principalType === me.value.principalType && request.requestedBy.id === me.value.id
}
function concernsMe(request: ApprovalRequest): boolean {
  return me.value !== undefined && request.person?.principalType === me.value.principalType && request.person?.id === me.value.id
}
function approveHint(request: ApprovalRequest): string | undefined {
  if (isOwn(request)) return t('approvals.hint.own')
  if (concernsMe(request)) return t('approvals.hint.concernsYou')
  return undefined
}

function subject(request: ApprovalRequest): string {
  if (request.kind === 'role-assignment') return request.person?.displayName ?? '—'
  if (request.kind === 'idp-group-mapping') return request.proposedMapping?.groupIdentifier ?? '—'
  return request.role?.name ?? '—'
}
function roleName(request: ApprovalRequest): string {
  if (request.kind === 'idp-group-mapping') return request.proposedMapping?.roleId ?? '—'
  return request.role?.name ?? '—'
}
function when(value: string): string {
  return new Date(value).toLocaleString(currentLanguage(), { dateStyle: 'medium', timeStyle: 'short' })
}

function open(action: 'approve' | 'reject', request: ApprovalRequest) {
  dialog.value = { action, request }
  text.value = ''
  dialogMessage.value = undefined
}

function errorMessage(rejection: Rejection, action: 'approve' | 'reject'): string {
  if (rejection.status === 403) {
    if (rejection.reason === 'approver-not-person') return t('approvals.errors.approverNotPerson')
    if (rejection.reason === 'self-approval') return t('approvals.errors.selfApproval')
    return t('approvals.errors.forbidden')
  }
  if (rejection.status === 409) {
    if (rejection.problemType === 'approval-no-longer-valid') return t('approvals.errors.noLongerValid')
    if (rejection.problemType === 'last-admin-path') return t('approvals.errors.lastAdminPath')
    return t('approvals.errors.conflict')
  }
  if (rejection.status === 404) return t('approvals.errors.notFound')
  return rateLimitMessage(rejection) ?? t(action === 'approve' ? 'approvals.errors.approveFailed' : 'approvals.errors.rejectFailed')
}

async function submit() {
  const current = dialog.value
  if (!current || rejectDisabled.value || text.value.length > APPROVAL_REASON_LIMIT) return
  working.value = true
  dialogMessage.value = undefined
  try {
    const outcome =
      current.action === 'approve'
        ? await approveRequest(current.request.id, textTrimmed.value || null, props.fetchFn)
        : await rejectRequest(current.request.id, textTrimmed.value, props.fetchFn)
    if (outcome.ok) {
      dialog.value = undefined
      message.value = undefined
      notice.value =
        current.action === 'approve' ? t('approvals.notice.approved') : isOwn(current.request) ? t('approvals.notice.withdrawn') : t('approvals.notice.rejected')
      await load()
      return
    }
    dialogMessage.value = errorMessage(outcome.rejection, current.action)
    // a request that is not pending any more or no longer valid is stale: show the current list behind the dialog
    if (outcome.rejection.status === 409) await load()
  } catch {
    dialogMessage.value = t(current.action === 'approve' ? 'approvals.errors.approveFailed' : 'approvals.errors.rejectFailed')
  } finally {
    working.value = false
  }
}
</script>

<template>
  <div class="mx-auto flex max-w-6xl flex-col gap-6 p-8" data-testid="approval-requests">
    <div class="flex flex-col gap-1">
      <h1 class="text-2xl font-semibold text-highlighted">{{ t('approvals.title') }}</h1>
      <p class="text-sm text-muted">{{ t('approvals.intro') }}</p>
    </div>

    <UAlert
      v-if="session.loaded && !session.me"
      data-testid="not-logged-in"
      color="neutral"
      variant="subtle"
      :description="t('profile.notLoggedIn')"
      :actions="[{ label: t('login.submit'), to: '/login' }]"
    />
    <UAlert v-else-if="session.me && !canAssign" data-testid="approvals-no-access" color="neutral" variant="subtle" :description="t('approvals.noAccess')" />

    <template v-else-if="canAssign">
      <div class="flex flex-wrap items-end gap-4" role="group" :aria-label="t('approvals.filters')">
        <UFormField :label="t('approvals.statusFilter')">
          <USelect
            :model-value="status"
            :items="statusOptions"
            value-key="value"
            class="w-44"
            data-testid="approval-status"
            @update:model-value="(value: string) => setFilter('status', value)"
          />
        </UFormField>
        <UFormField :label="t('approvals.kindFilter')">
          <USelect
            :model-value="kind ?? 'all'"
            :items="kindOptions"
            value-key="value"
            class="w-56"
            data-testid="approval-kind"
            @update:model-value="(value: string) => setFilter('kind', value)"
          />
        </UFormField>
      </div>

      <UAlert v-if="notice" data-testid="approval-notice" color="success" variant="subtle" :description="notice" role="status" />
      <UAlert v-if="failure" data-testid="approvals-load-failure" color="error" variant="subtle" :description="failure" />

      <p v-else-if="loaded && items.length === 0" class="text-sm text-toned" data-testid="approvals-empty">
        {{ status === 'pending' ? t('approvals.empty') : t('approvals.emptyOther') }}
      </p>

      <div v-else-if="items.length > 0" class="overflow-x-auto rounded-lg border border-default">
        <table class="w-full text-left text-sm" data-testid="approvals-table">
          <thead class="bg-elevated text-toned">
            <tr>
              <th class="px-3 py-2 font-medium">{{ t('approvals.column.kind') }}</th>
              <th class="px-3 py-2 font-medium">{{ t('approvals.column.subject') }}</th>
              <th class="px-3 py-2 font-medium">{{ t('approvals.column.role') }}</th>
              <th class="px-3 py-2 font-medium">{{ t('approvals.column.requested') }}</th>
              <th class="px-3 py-2 font-medium">{{ t('approvals.column.expires') }}</th>
              <th class="px-3 py-2 font-medium">{{ t('approvals.column.actions') }}</th>
            </tr>
          </thead>
          <tbody class="divide-y divide-default">
            <tr v-for="request in items" :key="request.id" data-testid="approval-row">
              <td class="px-3 py-2 align-top">{{ t(`approvals.kind.${request.kind}`) }}</td>
              <td class="px-3 py-2 align-top">
                <div class="font-medium">{{ subject(request) }}</div>
                <div v-if="request.kind === 'role-permission'" class="mt-1 flex flex-wrap gap-1" data-testid="approval-permissions">
                  <UBadge v-for="permission in request.permissions ?? []" :key="permission" size="sm" color="warning" variant="subtle" :label="permission" />
                </div>
                <div v-if="request.kind === 'idp-group-mapping' && request.proposedMapping && !request.proposedMapping.active" class="text-xs text-toned">
                  {{ t('approvals.inactive') }}
                </div>
                <div v-if="request.reason" class="text-xs text-toned" data-testid="approval-reason">{{ request.reason }}</div>
                <UBadge
                  v-if="request.sodConflict"
                  data-testid="approval-sod"
                  class="mt-1"
                  size="sm"
                  color="warning"
                  variant="subtle"
                  icon="i-lucide-triangle-alert"
                  :label="t('approvals.sodConflict')"
                />
              </td>
              <td class="px-3 py-2 align-top">{{ roleName(request) }}</td>
              <td class="px-3 py-2 align-top">
                <div>{{ request.requestedBy.displayName }}</div>
                <div class="text-xs text-toned">{{ when(request.requestedAt) }}</div>
              </td>
              <td class="px-3 py-2 align-top">
                <div>{{ when(request.expiresAt) }}</div>
                <template v-if="request.status !== 'pending'">
                  <UBadge size="sm" color="neutral" variant="outline" :label="t(`approvals.status.${request.status}`)" data-testid="approval-status-badge" />
                  <div v-if="request.decidedBy" class="text-xs text-toned">{{ request.decidedBy.displayName }}</div>
                  <div v-if="request.decisionReason" class="text-xs text-toned">{{ request.decisionReason }}</div>
                </template>
              </td>
              <td class="px-3 py-2 align-top">
                <div v-if="request.status === 'pending'" class="flex flex-col gap-1">
                  <div class="flex flex-wrap gap-2">
                    <UButton
                      data-testid="approval-approve"
                      size="sm"
                      :label="t('approvals.approve')"
                      :disabled="approveHint(request) !== undefined"
                      @click="open('approve', request)"
                    />
                    <UButton
                      data-testid="approval-reject"
                      size="sm"
                      color="neutral"
                      variant="outline"
                      :label="isOwn(request) ? t('approvals.withdraw') : t('approvals.reject')"
                      @click="open('reject', request)"
                    />
                  </div>
                  <span v-if="approveHint(request)" class="text-xs text-toned" data-testid="approval-hint">{{ approveHint(request) }}</span>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>

      <div v-if="items.length < total" class="flex justify-center">
        <UButton data-testid="approvals-more" color="neutral" variant="outline" :loading="loading" :label="t('approvals.loadMore')" @click="load(true)" />
      </div>
    </template>

    <UModal
      :open="dialog !== undefined"
      :title="dialog?.action === 'approve' ? t('approvals.dialog.approveTitle') : dialog && isOwn(dialog.request) ? t('approvals.withdraw') : t('approvals.dialog.rejectTitle')"
      :description="dialog?.action === 'approve' ? t('approvals.dialog.approveBody') : t('approvals.dialog.rejectBody')"
      @update:open="(open: boolean) => { if (!open) dialog = undefined }"
    >
      <template #body>
        <form v-if="dialog" class="flex flex-col gap-4" data-testid="approval-dialog" @submit.prevent="submit">
          <UFormField
            :label="dialog.action === 'approve' ? t('approvals.dialog.comment') : t('approvals.dialog.reason')"
            :required="dialog.action === 'reject'"
            :hint="`${text.length} / ${APPROVAL_REASON_LIMIT}`"
          >
            <UTextarea v-model="text" class="w-full" :maxlength="APPROVAL_REASON_LIMIT" data-testid="approval-text" />
          </UFormField>
          <UAlert v-if="dialogMessage" data-testid="approval-dialog-message" color="error" variant="subtle" :description="dialogMessage" />
          <div class="flex justify-end gap-2">
            <UButton color="neutral" variant="ghost" :label="t('common.cancel')" @click="dialog = undefined" />
            <UButton
              type="submit"
              data-testid="approval-confirm"
              :loading="working"
              :disabled="rejectDisabled"
              :label="dialog.action === 'approve' ? t('approvals.approve') : isOwn(dialog.request) ? t('approvals.withdraw') : t('approvals.reject')"
            />
          </div>
        </form>
      </template>
    </UModal>
  </div>
</template>
