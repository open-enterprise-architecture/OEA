<script setup lang="ts">
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { rateLimitMessage, type Rejection } from '../../../shared/api/problem'
import StaleVersionNotice from '../../../shared/components/StaleVersionNotice.vue'
import { createAuthorizationRole, updateAuthorizationRole, type AuthorizationRole, type Permission } from '../api/roles'
import { roleRejectionMessage } from '../state/messages'

// The dialog "New role" of SCR-039 (US-151 AC1–AC4; design D5 of us-128-override-role-list): ID,
// name, description, an explicit permission list and "assignable to service accounts". With `role` it
// edits this custom role (US-183 AC1), whose ID is fixed. A rejection keeps the dialog open and says why.
const props = defineProps<{ permissions: Permission[]; role?: AuthorizationRole; fetchFn?: typeof fetch }>()
// `saved` carries whether the administrative permissions wait for approval (202, US-150); `reload`: someone else
// changed the role meanwhile (412), the page reads the list again and closes the dialog
const emit = defineEmits<{ saved: [pending: boolean]; cancel: []; reload: [] }>()
const { t } = useI18n()

const ID_PATTERN = /^[a-z][a-z0-9-]{1,62}$/

const id = ref(props.role?.id ?? '')
const name = ref(props.role?.name ?? '')
const description = ref(props.role?.description ?? '')
const chosen = ref<string[]>([...(props.role?.permissions ?? [])])
const assignable = ref(props.role?.assignableToServiceAccounts ?? false)
const stale = ref(false)
const failure = ref<string>()
const saving = ref(false)

const idValid = computed(() => ID_PATTERN.test(id.value))
const nameValid = computed(() => name.value.trim().length > 0 && name.value.length <= 100)

function toggle(permission: string, on: boolean) {
  const index = chosen.value.indexOf(permission)
  if (on && index < 0) {
    chosen.value.push(permission)
  } else if (!on && index >= 0) {
    chosen.value.splice(index, 1)
  }
}

function message(rejection: Rejection): string {
  if (rejection.status === 409) {
    return t('roles.idTaken', { id: id.value })
  }
  if (rejection.invalidFields.includes('assignableToServiceAccounts')) {
    return t('roles.serviceAccountsPrivileged')
  }
  if (rejection.invalidFields.includes('permissions')) {
    return t('roles.permissionsInvalid')
  }
  return rateLimitMessage(rejection) ?? t('roles.createFailed')
}

async function save() {
  failure.value = undefined
  stale.value = false
  if (!idValid.value || !nameValid.value) {
    return
  }
  saving.value = true
  const failed = t(props.role ? 'roles.saveFailed' : 'roles.createFailed')
  const definition = {
    name: name.value.trim(),
    description: description.value.trim() || null,
    permissions: [...chosen.value],
    assignableToServiceAccounts: assignable.value,
  }
  try {
    const outcome = props.role
      ? await updateAuthorizationRole(props.role.id, definition, props.role.version, props.fetchFn)
      : await createAuthorizationRole({ id: id.value, ...definition }, props.fetchFn)
    if (outcome.ok) {
      emit('saved', outcome.value.kind === 'pending')
    } else if (props.role && outcome.rejection.status === 412) {
      stale.value = true
    } else {
      failure.value = props.role ? roleRejectionMessage(outcome.rejection, failed) : message(outcome.rejection)
    }
  } catch {
    failure.value = failed
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <form class="flex flex-col gap-4" data-testid="role-dialog" @submit.prevent="save">
    <p v-if="role" class="text-sm text-muted" data-testid="role-edit-hint"><span class="font-mono">{{ role.id }}</span> – {{ t('roles.editHint') }}</p>
    <UFormField
      v-else
      :label="t('roles.id')"
      :description="t('roles.idHint')"
      :error="id && !idValid ? t('roles.idInvalid') : undefined"
      required
    >
      <UInput v-model="id" data-testid="role-id" class="w-72" />
    </UFormField>
    <UFormField :label="t('roles.name')" required>
      <UInput v-model="name" data-testid="role-name" class="w-72" :maxlength="100" />
    </UFormField>
    <UFormField :label="t('roles.description')">
      <UTextarea v-model="description" data-testid="role-description" class="w-full" :maxlength="1000" />
    </UFormField>
    <UFormField :label="t('roles.permissions')" :description="t('roles.permissionsHint')" data-testid="role-permissions">
      <div class="grid grid-cols-2 gap-1">
        <UCheckbox
          v-for="permission in permissions"
          :key="permission.id"
          :data-testid="`role-permission-${permission.id}`"
          :label="permission.adminClass ? t('roles.adminPermission', { id: permission.id }) : permission.id"
          :model-value="chosen.includes(permission.id)"
          @update:model-value="(on: boolean | 'indeterminate') => toggle(permission.id, on === true)"
        />
      </div>
    </UFormField>
    <UCheckbox v-model="assignable" data-testid="role-assignable" :label="t('roles.assignable')" />

    <StaleVersionNotice v-if="stale" @reload="emit('reload')" />
    <UAlert v-if="failure" data-testid="role-failure" color="error" variant="subtle" :description="failure" />

    <div class="flex justify-end gap-2">
      <UButton color="neutral" variant="ghost" :label="t('common.cancel')" @click="emit('cancel')" />
      <UButton
        type="submit"
        data-testid="role-save"
        :disabled="!idValid || !nameValid"
        :loading="saving"
        :label="t(role ? 'roles.save' : 'roles.create')"
      />
    </div>
  </form>
</template>
