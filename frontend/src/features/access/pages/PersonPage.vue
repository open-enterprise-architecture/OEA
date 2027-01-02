<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { currentLanguage } from '../../../i18n'
import { rateLimitMessage, RequestRejected } from '../../../shared/api/problem'
import { fetchLoginProviders, type LoginProvider } from '../../../shared/api/session'
import { refreshSession, session } from '../../../shared/state/session'
import BackLink from '../../../shared/workspace/BackLink.vue'
import { useIds } from '../../../shared/workspace/ids'
import { usePageTitle } from '../../../shared/workspace/pageTitle'
import { useRefreshWhenShown } from '../../../shared/workspace/refresh'
import { fetchPerson, fetchPersonAccess, fetchPersonIdentities, type Person, type PersonAccess, type PersonIdentity, type ShownPassword } from '../api/persons'
import PersonChangeDialog, { type PersonChange } from '../components/PersonChangeDialog.vue'
import PersonElementDialog from '../components/PersonElementDialog.vue'
import PersonIdentityDialog from '../components/PersonIdentityDialog.vue'
import PersonPasswordDialog from '../components/PersonPasswordDialog.vue'
import PersonShownPassword from '../components/PersonShownPassword.vue'

// SCR-076 "Person" (US-191, REQ-245; design D3 to D7 of us-191-administer-persons): account and status, identities, password and
// second factors, and the element that stands for the person. It offers only what the state of the person allows and says why
// something is missing; the API decides all the same. Needs person:manage.
const props = defineProps<{ id: string; fetchFn?: typeof fetch }>()
const { t } = useI18n()
const ids = useIds(['account', 'identities', 'credentials', 'element'])

const STATUS_COLORS = { active: 'success', invited: 'info', inactive: 'warning', offboarded: 'neutral' } as const

type Dialog = { kind: 'bind' | 'initial-password' | 'link' } | { kind: 'change'; change: PersonChange; identity?: PersonIdentity }

const person = ref<Person>()
const access = ref<PersonAccess>()
const identities = ref<PersonIdentity[]>([])
const providers = ref<LoginProvider[]>([])
const notFound = ref(false)
const failure = ref<string>()
const dialog = ref<Dialog>()
// the plaintext lives only here and is forgotten when its dialog closes (design D6)
const shown = ref<ShownPassword>()

usePageTitle(() => person.value?.name)

const canManage = computed(() => (session.me?.permissions ?? []).some((entry) => entry.permission === 'person:manage'))
const own = computed(() => session.me?.principal.principalType === 'person' && session.me.principal.id === person.value?.id)
const offboarded = computed(() => person.value?.status === 'offboarded')
const mayGetPassword = computed(() => person.value?.status === 'invited' || person.value?.status === 'active')
const statusChanges = computed<PersonChange[]>(() => {
  if (own.value || !person.value) return []
  return ({ invited: ['offboard'], active: ['deactivate', 'offboard'], inactive: ['activate', 'offboard'], offboarded: [] } as const)[person.value.status].slice()
})
/** Why the section offers no password action; undefined while it offers one. */
const passwordHint = computed(() => {
  const now = access.value
  if (own.value || offboarded.value || !now) return undefined
  if (!now.passwordLoginPossible) return t('person.passwordLoginOff')
  if (now.password === 'none') return mayGetPassword.value ? undefined : t('person.passwordNotForStatus')
  return now.resetRestricted ? t('person.resetRestricted') : undefined
})
const canSetPassword = computed(() => !own.value && !!access.value?.passwordLoginPossible && access.value.password === 'none' && mayGetPassword.value)
const canResetPassword = computed(
  () => !own.value && !offboarded.value && !!access.value?.passwordLoginPossible && access.value.password !== 'none' && !access.value.resetRestricted,
)
const canResetFactors = computed(() => !own.value && !offboarded.value && !!access.value && access.value.secondFactors > 0 && !access.value.resetRestricted)
const passwordText = computed(() => {
  const now = access.value
  if (!now) return ''
  return now.password === 'temporary' && now.passwordExpiresAt
    ? t('person.password.temporaryUntil', { until: time(now.passwordExpiresAt) })
    : t(`person.password.${now.password}`)
})
const dialogTitle = computed(() => {
  const open = dialog.value
  return open ? t(`person.action.${open.kind === 'change' ? open.change : open.kind}`) : ''
})

function time(value: string | null | undefined): string {
  return value ? new Intl.DateTimeFormat(currentLanguage(), { dateStyle: 'medium', timeStyle: 'short' }).format(new Date(value)) : '—'
}

const providerOf = (identity: PersonIdentity) => providers.value.find((entry) => entry.id === identity.authProviderId)?.name ?? identity.issuer

/** Reads the person, the access and the identities; `current` drops an answer that is no longer wanted. */
async function read(current: () => boolean = () => true) {
  const id = Number(props.id)
  const outcome = Number.isSafeInteger(id) && id > 0 ? await fetchPerson(id, props.fetchFn) : undefined
  if (!current()) return
  if (!outcome || (!outcome.ok && outcome.rejection.status === 404) || (outcome.ok && outcome.value.personType !== 'human')) {
    notFound.value = true
    person.value = undefined
    return
  }
  if (!outcome.ok) throw new RequestRejected(outcome.rejection)
  const [now, bound, offered] = await Promise.all([
    fetchPersonAccess(id, props.fetchFn),
    fetchPersonIdentities(id, props.fetchFn),
    fetchLoginProviders(props.fetchFn),
  ])
  if (!current()) return
  person.value = outcome.value
  access.value = now
  identities.value = bound
  providers.value = offered
  notFound.value = false
  failure.value = undefined
}

async function load() {
  try {
    await read()
  } catch (error) {
    failure.value = rateLimitMessage(error instanceof RequestRejected ? error.rejection : undefined) ?? t('person.loadFailed')
  }
}

async function changed(password?: ShownPassword) {
  dialog.value = undefined
  shown.value = password
  await load()
}

useRefreshWhenShown(async (current) => {
  if (canManage.value) await read(current)
}, { busy: () => dialog.value !== undefined || shown.value !== undefined })

onMounted(async () => {
  await refreshSession(props.fetchFn)
  if (canManage.value) await load()
})
</script>

<template>
  <div class="mx-auto flex max-w-4xl flex-col gap-6 p-8">
    <div class="flex flex-col gap-1">
      <BackLink to="/admin/persons" class="text-sm text-primary hover:underline">{{ t('person.back') }}</BackLink>
      <h1 class="text-2xl font-semibold text-highlighted">{{ person?.name ?? t('person.title') }}</h1>
    </div>

    <UAlert
      v-if="session.loaded && !session.me"
      data-testid="not-logged-in"
      color="neutral"
      variant="subtle"
      :description="t('profile.notLoggedIn')"
      :actions="[{ label: t('login.submit'), to: '/login' }]"
    />
    <UAlert v-else-if="session.me && !canManage" data-testid="no-person-access" color="neutral" variant="subtle" :description="t('persons.noAccess')" />
    <UAlert v-if="canManage && notFound" data-testid="person-not-found" color="neutral" variant="subtle" :description="t('person.notFound')" />
    <UAlert v-if="failure" data-testid="person-load-failure" color="error" variant="subtle" role="alert" :description="failure" />

    <template v-if="canManage && person && access">
      <UAlert v-if="own" data-testid="person-own" color="info" variant="subtle" icon="i-lucide-user" :description="t('person.ownAccount')" />

      <section class="flex flex-col gap-3 rounded-lg border border-default p-4" :aria-labelledby="ids.account" data-testid="person-account">
        <h2 :id="ids.account" class="text-lg font-semibold text-highlighted">{{ t('person.account') }}</h2>
        <dl class="grid grid-cols-[max-content_1fr] gap-x-6 gap-y-2 text-sm">
          <dt class="text-muted">{{ t('persons.email') }}</dt>
          <dd>{{ person.email ?? '—' }}</dd>
          <dt class="text-muted">{{ t('persons.status') }}</dt>
          <dd><UBadge size="sm" variant="subtle" :color="STATUS_COLORS[person.status]" :label="t(`persons.statusValue.${person.status}`)" data-testid="person-status" /></dd>
          <dt class="text-muted">{{ t('person.createdAt') }}</dt>
          <dd>{{ time(person.createdAt) }}</dd>
          <dt class="text-muted">{{ t('person.openSessions') }}</dt>
          <dd data-testid="person-open-sessions">{{ access.openSessions }}</dd>
          <dt class="text-muted">{{ t('person.roleAssignments') }}</dt>
          <dd data-testid="person-role-assignments">{{ access.roleAssignments }}</dd>
        </dl>
        <div v-if="statusChanges.length > 0" class="flex flex-wrap gap-2">
          <UButton
            v-for="change in statusChanges"
            :key="change"
            size="sm"
            variant="outline"
            :color="change === 'offboard' ? 'error' : 'neutral'"
            :label="t(`person.action.${change}`)"
            :data-testid="`person-${change}`"
            @click="dialog = { kind: 'change', change }"
          />
        </div>
      </section>

      <section class="flex flex-col gap-3 rounded-lg border border-default p-4" :aria-labelledby="ids.identities" data-testid="person-identities">
        <h2 :id="ids.identities" class="text-lg font-semibold text-highlighted">{{ t('person.identities') }}</h2>
        <p class="text-sm text-muted">{{ t('person.identitiesIntro') }}</p>
        <p v-if="identities.length === 0" class="text-sm" data-testid="person-no-identity">{{ t('person.noIdentity') }}</p>
        <ul v-else class="flex flex-col divide-y divide-default rounded-lg border border-default">
          <li v-for="identity in identities" :key="identity.id" class="flex items-start justify-between gap-4 px-3 py-2 text-sm" data-testid="person-identity">
            <div class="min-w-0">
              <div class="font-medium">{{ providerOf(identity) }}</div>
              <div class="break-all font-mono text-xs text-muted">{{ identity.subject }}</div>
              <div class="text-xs text-muted">{{ identity.lastLoginAt ? t('person.lastLogin', { at: time(identity.lastLoginAt) }) : t('person.neverLoggedIn') }}</div>
            </div>
            <UButton
              size="sm"
              color="error"
              variant="ghost"
              icon="i-lucide-unlink"
              :label="t('person.action.unbind')"
              :aria-label="t('person.unbindOf', { provider: providerOf(identity) })"
              data-testid="person-unbind"
              @click="dialog = { kind: 'change', change: 'unbind', identity }"
            />
          </li>
        </ul>
        <p v-if="!offboarded && providers.length === 0" class="text-sm text-muted" data-testid="person-no-provider">{{ t('person.noProvider') }}</p>
        <div v-else-if="!offboarded">
          <UButton size="sm" color="neutral" variant="outline" icon="i-lucide-link" :label="t('person.action.bind')" data-testid="person-bind" @click="dialog = { kind: 'bind' }" />
        </div>
      </section>

      <section class="flex flex-col gap-3 rounded-lg border border-default p-4" :aria-labelledby="ids.credentials" data-testid="person-credentials">
        <h2 :id="ids.credentials" class="text-lg font-semibold text-highlighted">{{ t('person.credentials') }}</h2>
        <dl class="grid grid-cols-[max-content_1fr] gap-x-6 gap-y-2 text-sm">
          <dt class="text-muted">{{ t('person.passwordLabel') }}</dt>
          <dd data-testid="person-password">{{ passwordText }}</dd>
          <dt class="text-muted">{{ t('person.secondFactors') }}</dt>
          <dd data-testid="person-second-factors">{{ access.secondFactors === 0 ? t('person.noSecondFactor') : access.secondFactors }}</dd>
        </dl>
        <p v-if="passwordHint" class="text-sm text-muted" data-testid="person-password-hint">{{ passwordHint }}</p>
        <div class="flex flex-wrap gap-2">
          <UButton v-if="canSetPassword" size="sm" color="neutral" variant="outline" icon="i-lucide-key-round" :label="t('person.action.initial-password')" data-testid="person-initial-password" @click="dialog = { kind: 'initial-password' }" />
          <UButton v-if="canResetPassword" size="sm" color="neutral" variant="outline" icon="i-lucide-rotate-cw" :label="t('person.action.reset-password')" data-testid="person-reset-password" @click="dialog = { kind: 'change', change: 'reset-password' }" />
          <UButton v-if="canResetFactors" size="sm" color="neutral" variant="outline" icon="i-lucide-smartphone" :label="t('person.action.reset-factors')" data-testid="person-reset-factors" @click="dialog = { kind: 'change', change: 'reset-factors' }" />
        </div>
      </section>

      <section class="flex flex-col gap-3 rounded-lg border border-default p-4" :aria-labelledby="ids.element" data-testid="person-element">
        <h2 :id="ids.element" class="text-lg font-semibold text-highlighted">{{ t('person.element') }}</h2>
        <p class="text-sm text-muted">{{ t('person.elementIntro') }}</p>
        <div class="text-sm" data-testid="person-element-name">
          <template v-if="access.element">
            <span class="font-medium">{{ access.element.name }}</span>
            <UBadge v-if="access.element.deleted" class="ml-2" size="sm" color="neutral" variant="subtle" :label="t('persons.deleted')" />
            <div v-if="person.linkSource === 'mapping'" class="text-xs text-muted">{{ t('person.linkedByMapping') }}</div>
          </template>
          <template v-else>{{ t('person.noElement') }}</template>
        </div>
        <UAlert v-if="person.mappingConflict" color="warning" variant="subtle" :description="t('person.mappingConflict')" data-testid="person-mapping-conflict" />
        <div v-if="!own" class="flex flex-wrap gap-2">
          <UButton size="sm" color="neutral" variant="outline" icon="i-lucide-link" :label="t('person.action.link')" data-testid="person-link" @click="dialog = { kind: 'link' }" />
          <UButton v-if="person.linkSource === 'manual'" size="sm" color="error" variant="ghost" icon="i-lucide-unlink" :label="t('person.action.unlink')" data-testid="person-unlink" @click="dialog = { kind: 'change', change: 'unlink' }" />
        </div>
      </section>
    </template>

    <UModal :open="dialog !== undefined" :title="dialogTitle" @update:open="(open: boolean) => { if (!open) dialog = undefined }">
      <template #body>
        <template v-if="dialog && person">
          <PersonChangeDialog
            v-if="dialog.kind === 'change'"
            :change="dialog.change"
            :person="person"
            :identity="dialog.identity"
            :provider-name="dialog.identity && providerOf(dialog.identity)"
            :element-name="access?.element?.name"
            :fetch-fn="fetchFn"
            @done="changed"
            @cancel="dialog = undefined"
            @reload="changed()"
          />
          <PersonIdentityDialog v-else-if="dialog.kind === 'bind'" :person="person" :providers="providers" :fetch-fn="fetchFn" @done="changed()" @cancel="dialog = undefined" />
          <PersonPasswordDialog v-else-if="dialog.kind === 'initial-password'" :person="person" :fetch-fn="fetchFn" @done="changed" @cancel="dialog = undefined" />
          <PersonElementDialog v-else :person="person" :fetch-fn="fetchFn" @done="changed()" @cancel="dialog = undefined" @reload="changed()" />
        </template>
      </template>
    </UModal>

    <UModal :open="shown !== undefined" :title="t('person.shown.title')" :dismissible="false" :close="false">
      <template #body>
        <PersonShownPassword v-if="shown && person" :name="person.name" :shown="shown" @close="shown = undefined" />
      </template>
    </UModal>
  </div>
</template>
