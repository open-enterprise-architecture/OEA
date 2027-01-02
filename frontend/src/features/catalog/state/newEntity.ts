// The new row of a catalog (US-069, design D3 to D5 of us-069-capture-entity-in-catalog): what it holds, what is missing, the check for
// an entity of the same name and the save. It lives beside the rows of the catalog, which are read again without touching it.
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { createEntity, searchEntities, type EntityCreate } from '../../../shared/api/entityDetails'
import { rateLimitMessage, type Rejection } from '../../../shared/api/problem'
import { session } from '../../../shared/state/session'
import type { ReferenceChoice } from '../../entity/components/PropertyInput.vue'
import { ruleLabel, type MandatoryConnection } from '../../entity/state/mandatoryConnections'
import { messagesOf, type Messages } from '../../entity/state/panelFields'
import { fetchMetatype, type MetatypeDetail, type PropertyMapping } from '../../metamodel/api/metamodel'

/** The entities of the same name the row names; the number counts all of them. */
const SAME_NAMES = 5

export interface MissingEntry {
  /** `name`, the ID of a property definition or of a rule */
  field: string
  label: string
}

/** Whether the person may write the property of a new entity: its connections do not exist yet, so a connection-scoped one is out. */
export function fillable(mapping: PropertyMapping, roles: ReadonlySet<string>): boolean {
  const visibility = mapping.propertyDefinition.visibility
  if (visibility?.visibilityMode === 'connection-scoped') return false
  return visibility?.visibilityMode !== 'role-restricted' || (visibility.writeRoles ?? []).some((role) => roles.has(role))
}

/** The value a new entity starts with: the default of the metamodel; a mandatory switch starts as it shows, switched off. */
function startValue(mapping: PropertyMapping): string {
  const value = mapping.defaultValue
  const text = value?.valueText ?? value?.valueEnum ?? value?.valueDate ?? value?.valueInt ?? value?.valueBool
  if (text !== undefined && text !== null) return String(text)
  return mapping.necessity === 'mandatory' && mapping.propertyDefinition.dataType === 'boolean' ? 'false' : ''
}

export function useNewEntity(options: { fetchFn: () => typeof fetch | undefined }) {
  const { t } = useI18n()
  const metatype = ref<MetatypeDetail>()
  const open = ref(false)
  const name = ref('')
  const description = ref('')
  const values = ref<Record<string, string>>({})
  const connections = ref<Record<string, ReferenceChoice | undefined>>({})
  /** a save was tried: the missing fields carry a message from then on */
  const tried = ref(false)
  const messages = ref<Messages>({ fields: {} })
  const saving = ref(false)
  /** the entities of the type with the entered name; `unchecked` when the check got no answer */
  const same = ref<{ name: string; names: string[]; total: number; unchecked?: boolean }>()
  let accepted: string | undefined
  let start = ''
  let check = 0

  const fields = computed<PropertyMapping[]>(() => {
    const roles = new Set((session.me?.roles ?? []).filter((grant) => grant.effective).map((grant) => grant.role.id))
    return (metatype.value?.propertyMappings ?? [])
      .filter((mapping) => (mapping.state === undefined || mapping.state === 'active') && fillable(mapping, roles))
      .sort((a, b) => a.sortOrder - b.sortOrder)
  })
  const rules = computed<MandatoryConnection[]>(() => metatype.value?.mandatoryConnections ?? [])
  const labelOf = (mapping: PropertyMapping) => mapping.propertyDefinition.label ?? mapping.propertyDefinition.name
  const key = () => name.value.trim().toLocaleLowerCase()

  const missing = computed<MissingEntry[]>(() => [
    ...(name.value.trim() === '' ? [{ field: 'name', label: t('mainWindow.properties.edit.name') }] : []),
    ...fields.value
      .filter((mapping) => mapping.necessity === 'mandatory' && (values.value[mapping.propertyDefinition.id] ?? '').trim() === '')
      .map((mapping) => ({ field: mapping.propertyDefinition.id, label: labelOf(mapping) })),
    ...rules.value.filter((rule) => !connections.value[rule.id]).map((rule) => ({ field: rule.id, label: ruleLabel(rule) })),
  ])

  const content = () => JSON.stringify([name.value, description.value, values.value, Object.values(connections.value).map((choice) => choice?.value)])
  const dirty = computed(() => open.value && content() !== start)

  function reset() {
    name.value = ''
    description.value = ''
    values.value = Object.fromEntries(fields.value.map((mapping) => [mapping.propertyDefinition.id, startValue(mapping)]))
    connections.value = {}
    tried.value = false
    messages.value = { fields: {} }
    same.value = undefined
    accepted = undefined
    check += 1
    start = content()
  }

  /** Opens an empty row for the type; throws when the type could not be read. */
  async function begin(metatypeId: string) {
    metatype.value = await fetchMetatype(metatypeId, options.fetchFn())
    reset()
    open.value = true
  }

  function close() {
    reset()
    open.value = false
  }

  function clearMessage(field: string) {
    if (!messages.value.fields[field] && !messages.value.general) return
    const { [field]: _gone, ...rest } = messages.value.fields
    messages.value = { fields: rest }
  }

  function setValue(field: string, value: string | undefined) {
    if (field === 'name') {
      name.value = value ?? ''
      if (same.value && same.value.name !== key()) same.value = undefined
    } else if (field === 'description') description.value = value ?? ''
    else values.value = { ...values.value, [field]: value ?? '' }
    clearMessage(field)
  }

  function connect(ruleId: string, choice: ReferenceChoice | undefined) {
    connections.value = { ...connections.value, [ruleId]: choice }
    clearMessage(ruleId)
  }

  /** The message at a field: what the server said, else that it is missing once a save was tried. */
  function messageOf(field: string): string | undefined {
    return messages.value.fields[field] ?? (tried.value && missing.value.some((entry) => entry.field === field) ? t('catalog.newEntity.required') : undefined)
  }

  /** Looks for entities of the type with the entered name; true when there is none or the person accepted the name. */
  async function checkName(): Promise<boolean> {
    const wanted = key()
    if (wanted === '' || wanted === accepted) return true
    if (same.value?.name === wanted && !same.value.unchecked) return false
    const current = ++check
    const outcome = await searchEntities(name.value, { metatypeId: metatype.value!.id, exact: true, pageSize: SAME_NAMES }, options.fetchFn()).catch(() => undefined)
    if (current !== check || wanted !== key()) return false
    if (!outcome?.ok) {
      same.value = { name: wanted, names: [], total: 0, unchecked: true }
      return false
    }
    const total = outcome.value.page.totalElements
    same.value = total > 0 ? { name: wanted, names: outcome.value.items.map((entity) => entity.name), total } : undefined
    return total === 0
  }

  function acceptName() {
    accepted = key()
    same.value = undefined
  }

  function request(): { body: EntityCreate; sent: { propertyDefId: string }[]; sentRules: string[][] } {
    // an emptied default is sent as empty, otherwise the server would fill it in again
    const properties = fields.value
      .map((mapping) => ({ propertyDefId: mapping.propertyDefinition.id, value: (values.value[mapping.propertyDefinition.id] ?? '').trim(), defaulted: !!mapping.defaultValue }))
      .filter((property) => property.value !== '' || property.defaulted)
      .map(({ propertyDefId, value }) => ({ propertyDefId, value }))
    // one connection can fulfil two rules, when both name the same entity
    const links = new Map<string, { link: NonNullable<EntityCreate['connections']>[number]; rules: string[] }>()
    for (const rule of rules.value) {
      const entityId = Number(connections.value[rule.id]!.value)
      const link = { connectionMetatypeId: rule.connectionMetatype.id, direction: rule.direction, entityId }
      const known = links.get(JSON.stringify(link))
      if (known) known.rules.push(rule.id)
      else links.set(JSON.stringify(link), { link, rules: [rule.id] })
    }
    return {
      body: {
        metatypeId: metatype.value!.id,
        name: name.value.trim(),
        ...(description.value.trim() !== '' ? { description: description.value } : {}),
        properties,
        connections: [...links.values()].map((entry) => entry.link),
      },
      sent: properties,
      sentRules: [...links.values()].map((entry) => entry.rules),
    }
  }

  function rejected(rejection: Rejection, sent: { propertyDefId: string }[], sentRules: string[][]) {
    const atRules: Record<string, string> = {}
    const others = (rejection.errors ?? []).filter((error) => {
      const at = /^connections\[(\d+)]/.exec(error.field)
      const ids = at ? sentRules[Number(at[1])] : undefined
      ids?.forEach((id) => (atRules[id] ??= error.message))
      return ids === undefined
    })
    const texts = {
      forbidden: t('catalog.newEntity.forbidden'),
      completed: t('catalog.newEntity.failed'),
      tooLarge: t('mainWindow.properties.edit.tooLarge'),
      failed: t('catalog.newEntity.failed'),
      blocked: () => t('catalog.newEntity.failed'),
      rateLimited: rateLimitMessage(rejection),
    }
    const only = Object.keys(atRules).length > 0 && others.length === 0
    const rest: Messages = only ? { fields: {} } : messagesOf({ ...rejection, errors: others }, sent, texts)
    messages.value = { ...rest, fields: { ...rest.fields, ...atRules } }
  }

  /** Saves; the new entity, or undefined when something is missing, the name exists or the server refused. */
  async function save(): Promise<{ id: number; name: string } | undefined> {
    if (saving.value || !open.value) return undefined
    tried.value = true
    messages.value = { fields: {} }
    if (missing.value.length > 0) return undefined
    saving.value = true
    try {
      if (!(await checkName())) return undefined
      const { body, sent, sentRules } = request()
      const outcome = await createEntity(body, options.fetchFn())
      if (outcome.ok) return { id: outcome.value.id, name: body.name }
      rejected(outcome.rejection, sent, sentRules)
    } catch {
      messages.value = { fields: {}, general: t('catalog.newEntity.unreachable') }
    } finally {
      saving.value = false
    }
    return undefined
  }

  /** The first field the person has to look at, in the order of the form. */
  const firstField = computed(
    () =>
      missing.value[0]?.field ??
      ['name', 'description', ...fields.value.map((mapping) => mapping.propertyDefinition.id), ...rules.value.map((rule) => rule.id)].find((field) => messages.value.fields[field]),
  )

  return { metatype, open, name, description, values, connections, tried, messages, saving, same, fields, rules, missing, dirty, firstField, labelOf, begin, reset, close, setValue, connect, messageOf, checkName, acceptName, save }
}

export type NewEntity = ReturnType<typeof useNewEntity>
