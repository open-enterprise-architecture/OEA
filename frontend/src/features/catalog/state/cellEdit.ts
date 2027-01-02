// Editing in the cells of a catalog (US-190, design D1 to D6 of us-190-edit-rows-in-catalog): which cell is open, what it holds, the save
// with the operation of the properties panel, the next cell of Tab and why a cell cannot be edited. The table only shows it.
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { fetchEntityDetails, patchEntity, type EntityDetails } from '../../../shared/api/entityDetails'
import { rateLimitMessage, type Rejection } from '../../../shared/api/problem'
import { emitLive } from '../../../shared/live/live'
import { select, selectionKey, selectionState, type EntitySelection } from '../../../shared/state/selection'
import { fieldsOf, messagesOf, patchOf, readableField, shownOf, writableField } from '../../entity/state/panelFields'
import { fetchMetatype, type PropertyMapping } from '../../metamodel/api/metamodel'
import type { CatalogColumn, CatalogRow } from '../api/catalogs'

/** Attempts of one save in a row when others change other fields meanwhile, as in the properties panel. */
export const CELL_SAVE_ATTEMPTS = 3

export interface OpenCell {
  /** the index of the row: with joined rows an entity has several */
  row: number
  entityId: number
  /** the key of the column */
  key: string
  /** `name`, `description` or the ID of the property definition */
  field: string
  label: string
  entityName: string
  /** the value as read, as the input holds it */
  base: string
  value: string
  /** the input of a property */
  mapping?: PropertyMapping
  /** the name of the entity a stored reference names */
  selectedLabel?: string
  message?: string
  /** another value saved meanwhile by somebody else */
  notice?: { shown?: string }
}

export interface CellEditOptions {
  /** the rows as the server sent them; a saved value is written into them */
  rows: () => CatalogRow[]
  /** the columns with their translated headers */
  columns: () => CatalogColumn[]
  connection: () => boolean
  fetchFn: () => typeof fetch | undefined
  /** puts the focus on a cell of the table */
  focus: (row: number, key: string) => void
}

/** The field a column edits; undefined for an attribute of another entity, a system field and a restricted property. */
export function fieldOf(column: CatalogColumn): string | undefined {
  if (column.key.includes('.') || column.readable === false) return undefined
  return column.key === 'name' || column.key === 'description' ? column.key : column.propertyDefId
}

export function useCellEdit(options: CellEditOptions) {
  const { t } = useI18n()
  const cell = ref<OpenCell>()
  /** why the cell cannot be edited */
  const hint = ref<{ row: number; key: string; text: string }>()
  /** what happened, for screen readers */
  const announcement = ref('')
  const opening = ref(false)
  const saving = ref(false)
  const dirty = computed(() => cell.value !== undefined && cell.value.value !== cell.value.base)
  /** nothing may read the rows again meanwhile */
  const busy = computed(() => cell.value !== undefined || opening.value)

  // what was read of the entity of the open cell; a cell opened anew reads again
  let details: EntityDetails | undefined
  const mappings = new Map<string, PropertyMapping[]>()
  let generation = 0
  let running: Promise<boolean> | undefined

  const rejectionTexts = (rejection: Rejection) => ({
    forbidden: t('mainWindow.properties.edit.forbidden'),
    completed: t('mainWindow.properties.edit.conflict'),
    tooLarge: t('mainWindow.properties.edit.tooLarge'),
    failed: t('mainWindow.properties.edit.failed'),
    blocked: (names: string) => t('mainWindow.properties.edit.blocked', { solutions: names }),
    rateLimited: rateLimitMessage(rejection),
  })

  function tell(row: number, key: string, text: string) {
    hint.value = { row, key, text }
  }

  /** Why the column cannot be edited in this row, as far as the rows tell. */
  function columnReason(row: CatalogRow, key: string): string | undefined {
    const column = options.columns().find((candidate) => candidate.key === key)
    if (!column || key.includes('.')) return t('catalog.cell.otherEntity')
    if (row.deleted) return t('catalog.cell.deleted')
    if (column.readable === false) return t('catalog.cell.restricted')
    return fieldOf(column) === undefined ? t('catalog.cell.systemField') : undefined
  }

  /** Why the person cannot change the field of the entity read. */
  function fieldReason(read: EntityDetails, field: string): string | undefined {
    if (read.deleted) return t('catalog.cell.deleted')
    const own = field === 'name' || field === 'description'
    if (own ? read.nameWritable : writableField(read, field) && mappings.get(read.metatype.id)?.some((mapping) => mapping.propertyDefinition.id === field)) return undefined
    if (!own && !readableField(read, field)) return t('catalog.cell.restricted')
    return read.sourcePackage ? t('catalog.cell.imported') : t('mainWindow.properties.edit.forbidden')
  }

  /** Reads the entity and, once per type, its inputs; a text says why it failed. */
  async function load(entityId: number): Promise<EntityDetails | string> {
    try {
      const outcome = await fetchEntityDetails(entityId, options.fetchFn())
      if (!outcome.ok) return outcome.rejection.status === 404 ? t('catalog.cell.gone') : (rateLimitMessage(outcome.rejection) ?? t('catalog.cell.loadFailed'))
      const type = outcome.value.metatype.id
      if (!mappings.has(type)) {
        const metatype = await fetchMetatype(type, options.fetchFn())
        mappings.set(type, (metatype.propertyMappings ?? []).filter((mapping) => mapping.state === undefined || mapping.state === 'active'))
      }
      return outcome.value
    } catch {
      return t('catalog.cell.loadFailed')
    }
  }

  function subjectOf(row: CatalogRow): EntitySelection {
    return { kind: 'entity', entityId: row.entityId, name: row.values.name ?? `#${row.entityId}`, ...(options.connection() ? { connection: true } : {}) }
  }

  /** Selects the entity of a row; false while the panel asks about unsaved inputs of another one. */
  function selectRow(row: CatalogRow): boolean {
    const subject = subjectOf(row)
    select(subject)
    return selectionKey(selectionState.current) === selectionKey(subject)
  }

  function show(row: number, entry: CatalogRow, column: CatalogColumn, field: string, read: EntityDetails) {
    const value = fieldsOf(read)[field] ?? ''
    details = read
    hint.value = undefined
    cell.value = {
      row,
      entityId: entry.entityId,
      key: column.key,
      field,
      label: column.label,
      entityName: read.name,
      base: value,
      value,
      mapping: mappings.get(read.metatype.id)?.find((mapping) => mapping.propertyDefinition.id === field),
      selectedLabel: shownOf(read.properties.find((property) => property.propertyDefId === field)) || undefined,
    }
  }

  /** F2 or Enter on a cell: opens it, or says why it cannot be edited. */
  async function start(row: number, key: string): Promise<void> {
    if (opening.value || (cell.value?.row === row && cell.value.key === key)) return
    if (!(await save())) return
    const entry = options.rows()[row]
    if (!entry) return
    const reason = columnReason(entry, key)
    if (reason) return tell(row, key, reason)
    if (!selectRow(entry)) return
    const column = options.columns().find((candidate) => candidate.key === key)!
    const field = fieldOf(column)!
    const current = ++generation
    opening.value = true
    try {
      const read = await load(entry.entityId)
      if (current !== generation) return
      if (typeof read === 'string') return tell(row, key, read)
      const locked = fieldReason(read, field)
      if (locked) return tell(row, key, locked)
      show(row, entry, column, field, read)
    } finally {
      if (current === generation) opening.value = false
    }
  }

  function setValue(value: string | undefined) {
    if (!cell.value) return
    cell.value.value = value ?? ''
    cell.value.message = undefined
  }

  function close() {
    cell.value = undefined
  }

  /** The stored value shows in every row of the entity at once. */
  function store(open: OpenCell, value: string) {
    for (const row of options.rows()) if (row.entityId === open.entityId) row.values[open.key] = value === '' ? null : value
    const selected = selectionState.current
    // the title of the panel follows, unless another object was selected meanwhile
    if (open.field === 'name' && selected?.kind === 'entity' && selected.entityId === open.entityId && !selected.solution) select({ ...selected, name: value })
  }

  function reject(message: string): false {
    if (cell.value) cell.value.message = message
    return false
  }

  /** After a stale version: reads again. `again` sends once more, a boolean ends the save. */
  async function readAgain(open: OpenCell): Promise<'again' | boolean> {
    const read = await load(open.entityId)
    if (typeof read === 'string') return reject(read)
    details = read
    const locked = fieldReason(read, open.field)
    if (locked) return reject(locked)
    const theirs = fieldsOf(read)[open.field] ?? ''
    if (theirs === open.value) {
      // somebody else stored the same value
      store(open, theirs)
      close()
      return true
    }
    if (theirs === open.base) return 'again'
    // the row shows what is stored when the person takes it over or presses Esc
    store(open, theirs)
    open.base = theirs
    const property = read.properties.find((candidate) => candidate.propertyDefId === open.field)
    open.notice = { shown: open.mapping ? (theirs === '' ? undefined : shownOf(property)) : theirs }
    return false
  }

  async function send(): Promise<boolean> {
    const open = cell.value
    if (!open) return true
    announcement.value = ''
    for (let attempt = 0; attempt < CELL_SAVE_ATTEMPTS; attempt++) {
      if (open.value === open.base) {
        close()
        return true
      }
      const value = open.value
      const patch = patchOf({ [open.field]: open.base }, { [open.field]: value }, () => true, true)!
      const outcome = await patchEntity(open.entityId, patch.body, details!.version, options.fetchFn())
      if (outcome.ok) {
        store(open, value)
        emitLive({ type: 'changes', entities: [{ id: open.entityId, metatypeId: details!.metatype.id }], catalogs: [], dashboards: [], solutions: [], all: false })
        if (open.value !== value) {
          // typed while the save was on its way: that is a change of its own
          details = { ...details!, version: outcome.value.version }
          open.base = value
          attempt = -1
          continue
        }
        announcement.value = t('catalog.cell.saved', { column: open.label, name: open.field === 'name' ? value : open.entityName })
        close()
        return true
      }
      if (outcome.rejection.status === 404) return reject(t('catalog.cell.gone'))
      if (outcome.rejection.status !== 412) {
        const messages = messagesOf(outcome.rejection, patch.sent, rejectionTexts(outcome.rejection))
        return reject(messages.fields[open.field] ?? messages.general ?? t('mainWindow.properties.edit.failed'))
      }
      const next = await readAgain(open)
      if (next !== 'again') return next
    }
    return reject(t('mainWindow.properties.edit.changedAgain'))
  }

  /** Saves the open cell and closes it; true when nothing is left open. Several callers at once share one save. */
  function save(): Promise<boolean> {
    if (running) return running
    if (!cell.value) return Promise.resolve(true)
    saving.value = true
    running = send()
      .catch(() => reject(t('common.backendUnreachable')))
      .finally(() => {
        running = undefined
        saving.value = false
      })
    return running
  }

  /** A click or the focus elsewhere: saves. A rejected input and a notice wait for the person: every further click would send again. */
  function leave() {
    if (cell.value && !cell.value.message && !cell.value.notice) void save()
  }

  /** Enter: saves and selects the cell. */
  async function finish(): Promise<void> {
    const open = cell.value
    if (open && (await save())) options.focus(open.row, open.key)
  }

  /** Tab and Shift+Tab: saves and opens the next or previous cell the person can change; without one the cell is selected. */
  async function move(direction: 1 | -1): Promise<void> {
    const open = cell.value
    if (!open || !(await save())) return
    const columns = options.columns()
    const current = ++generation
    opening.value = true
    try {
      // the details of a joined row are those of its first one: every entity is visited once
      const visited = new Set([open.entityId])
      let from = columns.findIndex((column) => column.key === open.key) + direction
      for (let row = open.row; row >= 0 && row < options.rows().length; row += direction) {
        const entry = options.rows()[row]!
        if (row === open.row || (!visited.has(entry.entityId) && !entry.deleted)) {
          visited.add(entry.entityId)
          const fields = columns.map((column, index) => ({ column, index, field: fieldOf(column) })).filter((candidate) => candidate.field !== undefined && (direction > 0 ? candidate.index >= from : candidate.index <= from))
          if (direction < 0) fields.reverse()
          if (fields.length > 0) {
            const read = await load(entry.entityId)
            if (current !== generation) return
            if (typeof read === 'string') {
              options.focus(open.row, open.key)
              return tell(row, fields[0]!.column.key, read)
            }
            const next = fields.find((candidate) => fieldReason(read, candidate.field!) === undefined)
            if (next) {
              if (selectRow(entry)) show(row, entry, next.column, next.field!, read)
              return
            }
          }
        }
        from = direction > 0 ? 0 : columns.length - 1
      }
      options.focus(open.row, open.key)
    } finally {
      if (current === generation) opening.value = false
    }
  }

  /** Esc: the old value returns. A save on its way is not taken back. */
  function cancel() {
    const open = cell.value
    if (!open || saving.value) return
    close()
    options.focus(open.row, open.key)
  }

  function takeOver() {
    const open = cell.value
    if (!open?.notice) return
    open.value = open.base
    open.notice = undefined
  }

  function keepMine() {
    if (cell.value) cell.value.notice = undefined
  }

  /** The catalog or its rows are others: nothing is open any more. */
  function forget() {
    generation++
    opening.value = false
    hint.value = undefined
    close()
  }

  /** The metamodel changed: the inputs are read again with the next cell. */
  function forgetTypes() {
    mappings.clear()
  }

  return { cell, hint, announcement, saving, dirty, busy, start, setValue, save, leave, finish, move, cancel, takeOver, keepMine, forget, forgetTypes, selectRow, subjectOf, clearHint: () => (hint.value = undefined) }
}

export type CellEdit = ReturnType<typeof useCellEdit>
