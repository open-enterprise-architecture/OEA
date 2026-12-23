<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { currentLanguage } from '../../../i18n'
import { session } from '../../../shared/state/session'
import { backgroundFetch } from '../../../shared/live/backgroundFetch'
import { fetchNotifications, markAllNotificationsRead, markNotificationsRead, type AppNotification } from '../api/notifications'

// The notification bell of the header (US-150, REQ-194; design D7 and D8 of us-150-four-eyes-approval): the number of unread
// notifications, loaded when the header appears and polled every 60 s while the window is visible, and a popover with the
// latest notifications. Each one is localized from its kind and payload and links to SCR-071; opening one marks it read.
// The local system admin account has no notifications, so the header does not show the bell for it.
const props = defineProps<{ fetchFn?: typeof fetch }>()
const { t } = useI18n()

/** The polling interval in milliseconds. */
const POLL_MS = 60_000

const open = ref(false)
const unread = ref(0)
const items = ref<AppNotification[]>([])
const loadedItems = ref(false)
const failed = ref(false)
let timer: ReturnType<typeof setInterval> | undefined

const isPerson = computed(() => session.me?.principal.principalType === 'person')

// the poll and the refresh of a window that became visible are reads without user input: they do not extend the idle
// timeout of the session (US-167, REQ-165); the first load when the header appears is no poll
async function refreshCount(background = false) {
  try {
    const fetchFn = background ? backgroundFetch(props.fetchFn) : props.fetchFn
    unread.value = (await fetchNotifications({ unreadOnly: true }, fetchFn)).unreadCount
  } catch {
    // the count stays as it was; the next poll tries again
  }
}

async function loadItems() {
  failed.value = false
  try {
    const page = await fetchNotifications({}, props.fetchFn)
    items.value = page.items
    unread.value = page.unreadCount
  } catch {
    failed.value = true
  } finally {
    loadedItems.value = true
  }
}

function visible(): boolean {
  return document.visibilityState === 'visible'
}

function poll() {
  if (visible()) void refreshCount(true)
}

function onVisibility() {
  if (visible()) void refreshCount(true)
}

function start() {
  if (timer !== undefined) return
  void refreshCount()
  timer = setInterval(poll, POLL_MS)
  document.addEventListener('visibilitychange', onVisibility)
}

function stop() {
  if (timer !== undefined) clearInterval(timer)
  timer = undefined
  document.removeEventListener('visibilitychange', onVisibility)
}

// nothing is loaded for the local system admin account (it has no notifications)
onMounted(() => {
  if (isPerson.value) start()
})

onBeforeUnmount(stop)

watch(isPerson, (person) => (person ? start() : stop()))

watch(open, (now) => {
  if (now) void loadItems()
})

function text(notification: AppNotification): string {
  const payload = notification.payload as Record<string, unknown>
  const permissions = Array.isArray(payload.permissions) ? payload.permissions.join(', ') : ''
  const params = {
    actor: String(payload.actor ?? ''),
    assignee: String(payload.assignee ?? ''),
    role: String(payload.role ?? ''),
    group: String(payload.group ?? ''),
    diagram: String(payload.diagram ?? ''),
    permissions,
  }
  const kind = typeof payload.requestKind === 'string' ? payload.requestKind : 'role-assignment'
  const subject = t(`notifications.subject.${kind}`, params)
  let message = t(`notifications.kind.${notification.kind}`, { ...params, subject })
  if (notification.kind === 'approval-cancelled' && typeof payload.cause === 'string') {
    message += ` ${t(`notifications.cause.${payload.cause}`)}`
  }
  if (typeof payload.reason === 'string' && payload.reason !== '') {
    message += ` ${t('notifications.reason', { reason: payload.reason })}`
  }
  return message
}

/** The link of a notification: a thread notification opens the diagram with its thread (US-165), the others lead to SCR-071. */
const THREAD_KINDS = ['comment-mentioned', 'comment-replied', 'thread-resolved', 'thread-reopened']
function target(notification: AppNotification): string {
  const payload = notification.payload as Record<string, unknown>
  if (THREAD_KINDS.includes(notification.kind) && typeof payload.diagramId === 'string' && typeof payload.threadId === 'string') {
    return `/diagrams/${encodeURIComponent(payload.diagramId)}?thread=${encodeURIComponent(payload.threadId)}`
  }
  return '/admin/approval-requests'
}

function when(value: string): string {
  return new Date(value).toLocaleString(currentLanguage(), { dateStyle: 'medium', timeStyle: 'short' })
}

async function opened(notification: AppNotification) {
  open.value = false
  if (notification.read) return
  notification.read = true
  unread.value = Math.max(0, unread.value - 1)
  await markNotificationsRead([notification.id], props.fetchFn)
}

async function markAll() {
  const outcome = await markAllNotificationsRead(props.fetchFn)
  if (outcome.ok) {
    items.value.forEach((notification) => (notification.read = true))
    unread.value = 0
  }
}
</script>

<template>
  <UPopover v-if="isPerson" v-model:open="open">
    <UButton
      data-testid="notification-bell"
      color="neutral"
      variant="ghost"
      size="sm"
      icon="i-lucide-bell"
      :aria-label="unread > 0 ? t('notifications.bellUnread', { count: unread }) : t('notifications.bell')"
    >
      <span v-if="unread > 0" class="rounded-full bg-primary px-1.5 text-xs text-inverted" data-testid="notification-count" aria-hidden="true">{{ unread }}</span>
    </UButton>
    <template #content>
      <div class="flex w-96 max-w-[90vw] flex-col gap-2 p-3" data-testid="notification-popover">
        <div class="flex items-center justify-between gap-2">
          <p class="font-medium">{{ t('notifications.title') }}</p>
          <UButton
            data-testid="notification-mark-all"
            size="xs"
            color="neutral"
            variant="ghost"
            :disabled="unread === 0"
            :label="t('notifications.markAll')"
            @click="markAll"
          />
        </div>
        <UAlert v-if="failed" color="error" variant="subtle" :description="t('notifications.loadFailed')" data-testid="notification-failed" />
        <p v-else-if="loadedItems && items.length === 0" class="text-sm text-toned" data-testid="notification-empty">{{ t('notifications.empty') }}</p>
        <ul v-else class="flex max-h-96 flex-col divide-y divide-default overflow-y-auto">
          <li v-for="notification in items" :key="notification.id" data-testid="notification-item">
            <RouterLink
              :to="target(notification)"
              class="flex flex-col gap-0.5 px-1 py-2 text-sm hover:bg-elevated"
              :class="{ 'font-medium': !notification.read }"
              @click="opened(notification)"
            >
              <span>{{ text(notification) }}</span>
              <span class="text-xs text-toned">{{ when(notification.createdAt) }}</span>
            </RouterLink>
          </li>
        </ul>
      </div>
    </template>
  </UPopover>
</template>
