<script setup lang="ts">
import UButton from '@nuxt/ui/components/Button.vue'
import UIcon from '@nuxt/ui/components/Icon.vue'
import type { TableColumn } from '@nuxt/ui'
import { computed, h, nextTick, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import type { CatalogColumn, CatalogQueryResult, CatalogRow, CatalogSort, JoinMode } from '../api/catalogs'
import UBadge from '@nuxt/ui/components/Badge.vue'
import { currentLanguage } from '../../../i18n'
import EntityName from '../../../shared/components/EntityName.vue'
import { session } from '../../../shared/state/session'
import { historyTarget, select } from '../../../shared/state/selection'
import type { CellEdit } from '../state/cellEdit'
import CatalogCellEditor from './CatalogCellEditor.vue'

// The rows of a catalog (US-049, SCR-020; design D6 of us-049-show-catalog-data). Renders the
// columns the query returns; a header click cycles ascending → descending → default order. Every
// join adds a column group with a "Compact / Rows" switch (US-048, US-050; design D5 of
// us-048-catalog-joins): compact cells list one value per result, rows cells the single value.
// readOnly: the join headers show the name without the mode switch (portal, s9-portal-catalogs D7)
// Every entity row has the action "History" to its change history (SCR-026; design D5 of
// us-098-entity-history), with this catalog as the page to return to; it needs entity:read.
// With `placeable` every row of elements has "Place in navigation" (US-095; design D5 of
// us-095-navigation-tree-items), which the page opens the dialog for.
// A deleted row (query with includeDeleted, design D3 of s17-deleted-entities) is greyed and marked
// "Deleted" with its deletion time as text; with `restorable` it has the action "Restore" instead
// of the other row actions.
// With `edit` the cells can be edited (US-190, design D2 and D6 of us-190-edit-rows-in-catalog): every cell takes the focus, the name by
// its own control, the others with the arrow keys; F2 or Enter opens a cell, a click selects the entity, a double click opens its history.
// The handlers stand once at the table, and the cells carry their row and column.
const props = defineProps<{ result: CatalogQueryResult; loading?: boolean; primaryLabel?: string; readOnly?: boolean; placeable?: boolean; restorable?: boolean; highlighted?: ReadonlySet<string>; /** a new row is open (US-069): the slot `new-row` shows it at the top, also without entries */ capturing?: boolean; /** what to do in an empty catalog */ emptyHint?: string; /** the editing in the cells; absent for readers and in the portal */ edit?: CellEdit; fetchFn?: typeof fetch }>()
const emit = defineEmits<{ place: [entityId: number, name: string]; restore: [row: CatalogRow]; sort: [sort: CatalogSort | undefined]; page: [page: number]; mode: [joinId: string, mode: JoinMode] }>()
const { t } = useI18n()
const route = useRoute()
const router = useRouter()

const canReadHistory = computed(() => (session.me?.permissions ?? []).some((entry) => entry.permission === 'entity:read'))

// A plain link rather than a button or RouterLink component: one per row, so it must stay cheap to
// render; a plain click navigates within the application, a modified click opens a new tab.
function historyAction(row: CatalogRow) {
  const href = `/entities/${row.entityId}/history?from=${encodeURIComponent(route?.fullPath ?? '/catalogs')}`
  const link = h(
    'a',
    {
      href,
      'data-testid': `history-${row.entityId}`,
      class: 'inline-flex items-center gap-1.5 rounded-md px-2 py-1 text-sm text-default hover:bg-elevated focus-visible:outline-2 focus-visible:outline-primary',
      onClick: (event: MouseEvent) => {
        if (event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return
        event.preventDefault()
        void router.push(href)
      },
    },
    [h(UIcon, { name: 'i-lucide-history', class: 'size-4 shrink-0', 'aria-hidden': 'true' }), t('catalog.history')],
  )
  if (!row.openIssues && !row.prohibitedProductInUse && !row.trmDeviation) return link
  // an entity with open issues of a solution is blocked until they are resolved (US-153 AC5); its
  // change history names them with the solution
  // an entity that uses a prohibited product carries the notice of the continuum as a marker (US-108 AC2)
  return h('span', { class: 'inline-flex items-center gap-1' }, [
    row.openIssues
      ? h(
          'span',
          {
            role: 'img',
            class: 'inline-flex',
            'data-testid': `open-issues-${row.entityId}`,
            'aria-label': t('catalog.openIssues'),
            title: t('catalog.openIssues'),
          },
          [h(UIcon, { name: 'i-lucide-triangle-alert', class: 'size-4 shrink-0 text-warning', 'aria-hidden': 'true' })],
        )
      : null,
    row.prohibitedProductInUse
      ? h(
          'span',
          {
            role: 'img',
            class: 'inline-flex',
            'data-testid': `prohibited-product-${row.entityId}`,
            'aria-label': t('catalog.prohibitedProduct'),
            title: t('catalog.prohibitedProduct'),
          },
          [h(UIcon, { name: 'i-lucide-ban', class: 'size-4 shrink-0 text-error', 'aria-hidden': 'true' })],
        )
      : null,
    // an entity that deviates from the standard of a TRM category carries the notice as a marker (US-117 AC3)
    row.trmDeviation
      ? h(
          'span',
          {
            role: 'img',
            class: 'inline-flex',
            'data-testid': `trm-deviation-${row.entityId}`,
            'aria-label': t('catalog.trmDeviation'),
            title: t('catalog.trmDeviation'),
          },
          [h(UIcon, { name: 'i-lucide-split', class: 'size-4 shrink-0 text-warning', 'aria-hidden': 'true' })],
        )
      : null,
    link,
  ].filter((child) => child !== null))
}

function restoreAction(row: CatalogRow) {
  const name = row.values.name ?? `#${row.entityId}`
  return h(
    'button',
    {
      type: 'button',
      'data-testid': `restore-${row.entityId}`,
      'aria-label': t('catalog.restoreAction', { name }),
      class: 'inline-flex items-center gap-1.5 rounded-md px-2 py-1 text-sm text-default hover:bg-elevated focus-visible:outline-2 focus-visible:outline-primary',
      onClick: () => emit('restore', row),
    },
    [h(UIcon, { name: 'i-lucide-undo-2', class: 'size-4 shrink-0', 'aria-hidden': 'true' }), t('catalog.restore')],
  )
}

/** The text of a cell; a deleted row is greyed, and its first cell carries the marker as text, not by colour only. */
function cell(row: CatalogRow, value: string, first: boolean, key?: string) {
  // the name opens "Show details" (us-066-lineage-view D2); the rows of a connection catalog are connections
  const named = key === 'name' && value !== '' ? h(EntityName, { entityId: row.entityId, name: value, connection: connectionCatalog.value }) : value
  if (!row.deleted) return named
  const grey = h('span', { class: 'text-muted' }, [named])
  if (!first) return grey
  const at = row.deletedAt ? new Date(row.deletedAt).toLocaleString(currentLanguage(), { dateStyle: 'medium', timeStyle: 'short' }) : ''
  return h('span', { class: 'inline-flex flex-wrap items-center gap-2' }, [
    grey,
    h(UBadge, { color: 'neutral', variant: 'subtle', label: t('catalog.deletedMarker'), 'data-testid': `deleted-${row.entityId}` }),
    h('span', { class: 'text-xs text-muted', 'data-testid': `deleted-at-${row.entityId}` }, t('catalog.deletedAt', { date: at })),
  ])
}

// ---- editing in the cells (US-190) ----

const root = ref<HTMLElement>()

/** A cell that takes the focus, with the input while it is open and the reason when it cannot be edited. */
function editable(index: number, key: string, label: string, text: string, content: unknown, named: boolean) {
  const edit = props.edit
  if (!edit) return content
  const open = edit.cell.value
  if (open?.row === index && open.key === key) return h(CatalogCellEditor, { key: `${open.entityId}-${key}`, edit, open, fetchFn: props.fetchFn })
  const hint = edit.hint.value?.row === index && edit.hint.value.key === key ? edit.hint.value.text : undefined
  return h(
    'div',
    {
      'data-row': index,
      'data-cell': key,
      class: 'min-h-6 min-w-6 rounded-sm focus:outline-2 focus:outline-primary',
      // an entity name inside is the control of the cell
      ...(named ? {} : { tabindex: -1, role: 'group', 'aria-label': t('catalog.cell.value', { column: label, value: text || t('catalog.cell.noValue') }) }),
    },
    [content as never, hint ? h('p', { role: 'alert', class: 'mt-1 whitespace-normal text-xs text-warning', 'data-testid': 'cell-hint' }, hint) : null],
  )
}

/** The cell an event belongs to; none for the input of an open cell. */
function cellAt(target: EventTarget | null) {
  const element = target instanceof Element ? target.closest<HTMLElement>('[data-cell]') : null
  const row = element ? props.result.rows[Number(element.dataset.row)] : undefined
  return element && row ? { element, row, index: Number(element.dataset.row), key: element.dataset.cell! } : undefined
}

function focusElement(element: HTMLElement | null | undefined) {
  ;(element?.querySelector<HTMLElement>('[data-testid="entity-name"]') ?? element)?.focus()
}

/** Puts the focus on a cell, after the table has drawn it. */
async function focusCell(index: number, key: string) {
  await nextTick()
  focusElement(root.value?.querySelector<HTMLElement>(`[data-row="${index}"][data-cell="${CSS.escape(key)}"]`))
}

function onKeydown(event: KeyboardEvent) {
  const at = props.edit ? cellAt(event.target) : undefined
  if (!at || !props.edit || event.altKey || event.ctrlKey || event.metaKey || event.shiftKey) return
  const onName = (event.target as Element).closest('[data-testid="entity-name"]') !== null
  if (event.key === 'F2' || event.key === 'Enter') {
    // the name of a joined or of a deleted entity keeps its Enter: the change history
    if (event.key === 'Enter' && onName && (at.key !== 'name' || at.row.deleted)) return
    event.preventDefault()
    event.stopPropagation()
    void props.edit.start(at.index, at.key)
    return
  }
  if (event.key === ' ' && !onName) {
    event.preventDefault()
    select(props.edit.subjectOf(at.row))
    return
  }
  const line = { ArrowUp: -1, ArrowDown: 1 }[event.key]
  const step = { ArrowLeft: -1, ArrowRight: 1 }[event.key]
  if (line === undefined && step === undefined) return
  event.preventDefault()
  props.edit.clearHint()
  if (line !== undefined) void focusCell(at.index + line, at.key)
  else {
    const cells = [...root.value!.querySelectorAll<HTMLElement>(`[data-row="${at.index}"][data-cell]`)]
    focusElement(cells[cells.indexOf(at.element) + step!])
  }
}

/** A click or double click beside a control of the cell; an entity name handles its own. */
function besideControl(event: MouseEvent) {
  if (!props.edit || event.button !== 0 || event.defaultPrevented) return undefined
  if ((event.target as Element).closest('button, a, input, textarea, [data-testid="entity-name"]')) return undefined
  return cellAt(event.target)
}

function onClick(event: MouseEvent) {
  const at = besideControl(event)
  if (!at) return
  props.edit!.clearHint()
  focusElement(at.element)
  select(props.edit!.subjectOf(at.row))
}

function onDblclick(event: MouseEvent) {
  const at = besideControl(event)
  const target = at ? historyTarget(props.edit!.subjectOf(at.row), route?.fullPath ?? '/catalogs') : undefined
  if (target) void router.push(target)
}

// the rows were read again: the focus stays on the cell of its entity, also when the row moved
watch(
  () => props.result.rows,
  async (rows, before) => {
    const focused = document.activeElement?.closest<HTMLElement>('[data-cell]')
    if (!props.edit || !focused || !root.value?.contains(focused)) return
    const entityId = before[Number(focused.dataset.row)]?.entityId
    const key = focused.dataset.cell!
    await nextTick()
    // somebody moved on meanwhile
    if (document.activeElement !== document.body && !(document.activeElement && root.value?.contains(document.activeElement))) return
    const index = rows.findIndex((row) => row.entityId === entityId)
    if (index >= 0) await focusCell(index, key)
  },
)

defineExpose({ focusCell })

function placeAction(row: CatalogRow) {
  const name = row.values.name ?? ''
  return h(
    'button',
    {
      type: 'button',
      'data-testid': `place-${row.entityId}`,
      'aria-label': `${t('navigation.place')}: ${name || `#${row.entityId}`}`,
      class: 'inline-flex items-center gap-1.5 rounded-md px-2 py-1 text-sm text-default hover:bg-elevated focus-visible:outline-2 focus-visible:outline-primary',
      onClick: () => emit('place', row.entityId, name || `#${row.entityId}`),
    },
    [h(UIcon, { name: 'i-lucide-folder-tree', class: 'size-4 shrink-0', 'aria-hidden': 'true' }), t('navigation.place')],
  )
}

/** The rows of a connection catalog are connections: they have no lineage. */
const connectionCatalog = computed(() => props.result.columns.some((column) => column.key.startsWith('source.') || column.key.startsWith('target.')))

const sort = computed(() => props.result.sort ?? undefined)

// the table only shows the server's order; aria-sort follows from this state
const sorting = computed(() => (sort.value ? [{ id: sort.value.column, desc: sort.value.direction === 'desc' }] : []))

function nextSort(key: string): CatalogSort | undefined {
  if (sort.value?.column !== key) {
    return { column: key, direction: 'asc' }
  }
  return sort.value.direction === 'asc' ? { column: key, direction: 'desc' } : undefined
}

function arrow(key: string): string {
  if (sort.value?.column !== key) {
    return ''
  }
  return sort.value.direction === 'asc' ? '↑' : '↓'
}

function header(column: CatalogColumn, key: string) {
  if (column.readable === false) {
    // the reader may not see the values of this column (us-126-role-restricted-enforcement D6)
    return () =>
      h('span', { class: 'inline-flex items-center gap-1', 'data-testid': `restricted-${key}`, title: t('catalog.restrictedColumn') }, [
        column.label,
        h(UIcon, { name: 'i-lucide-lock', class: 'size-3.5 text-muted', 'aria-label': t('catalog.restrictedColumn') }),
      ])
  }
  return () =>
    column.sortable
      ? h(
          UButton,
          {
            'data-testid': `sort-${key}`,
            color: 'neutral',
            variant: 'ghost',
            class: '-mx-2.5',
            onClick: () => emit('sort', nextSort(key)),
          },
          () => [column.label, h('span', { 'aria-hidden': 'true', class: 'w-3' }, arrow(key))],
        )
      : column.label
}

function modeSwitch(joinId: string, name: string, mode: JoinMode) {
  if (props.readOnly) {
    return () => h('span', { class: 'font-semibold text-highlighted', 'data-testid': `join-header-${joinId}` }, name)
  }
  const option = (value: JoinMode, text: string) =>
    h(UButton, {
      'data-testid': `join-mode-${value}`,
      size: 'xs',
      color: mode === value ? 'primary' : 'neutral',
      variant: mode === value ? 'solid' : 'outline',
      'aria-pressed': mode === value,
      label: text,
      onClick: () => mode !== value && emit('mode', joinId, value),
    })
  return () =>
    h('div', { class: 'flex flex-wrap items-center gap-2', 'data-testid': `join-header-${joinId}` }, [
      h('span', { class: 'font-semibold text-highlighted' }, name),
      h('div', { class: 'flex gap-1', role: 'group', 'aria-label': t('catalog.joins.modeOf', { name }) }, [
        option('aggregate', t('catalog.joins.compact')),
        option('rows', t('catalog.joins.rows')),
      ]),
    ])
}

const columns = computed<TableColumn<CatalogRow>[]>(() => {
  const primary: TableColumn<CatalogRow>[] = props.result.columns.map((column, index) => ({
    id: column.key,
    accessorFn: (row: CatalogRow) => row.values[column.key] ?? '',
    enableSorting: column.sortable,
    header: header(column, column.key),
    cell: ({ row }: { row: { index: number; original: CatalogRow } }) => {
      const text = row.original.values[column.key] ?? ''
      return editable(row.index, column.key, column.label, text, cell(row.original, text, index === 0, column.key), column.key === 'name' && text !== '')
    },
  }))
  if (canReadHistory.value || props.restorable) {
    primary.push({
      id: 'actions',
      enableSorting: false,
      header: () => h('span', { class: 'sr-only' }, t('catalog.actions')),
      cell: ({ row }: { row: { original: CatalogRow } }) => {
        const entry = row.original
        if (entry.deleted) {
          // a deleted entity has no history page and no place in the navigation; it can be restored
          return props.restorable && !props.readOnly ? restoreAction(entry) : ''
        }
        if (!canReadHistory.value) return ''
        return props.placeable ? h('span', { class: 'inline-flex items-center gap-1' }, [historyAction(entry), placeAction(entry)]) : historyAction(entry)
      },
    })
  }
  const joins = props.result.joins ?? []
  if (joins.length === 0) {
    return primary
  }
  // with joins the header has two rows; the primary columns get a group too, so no header is empty
  return [
    { id: 'primary', header: props.primaryLabel ?? '', columns: primary },
    ...joins.map((join) => ({
    id: `join-${join.id}`,
    header: modeSwitch(join.id, join.name, join.mode),
    columns: join.columns.map((column) => {
      const key = `${join.id}.${column.key}`
      return {
        id: key,
        enableSorting: column.sortable,
        header: header(column, key),
        cell: ({ row }: { row: { index: number; original: CatalogRow } }) => {
          const results = row.original.joinResults?.[join.id] ?? []
          // the name of a joined entity opens "Show details" too
          const shown = results.map((result) => {
            const value = result.values[column.key] ?? ''
            return column.key === 'name' && value !== '' ? h(EntityName, { entityId: result.entityId, name: value }) : value
          })
          const content = join.mode === 'rows' ? (shown[0] ?? '') : h('ul', { 'data-testid': 'join-cell' }, shown.map((value) => h('li', [value])))
          const texts = results.map((result) => result.values[column.key] ?? '').filter((value) => value !== '')
          return editable(row.index, key, `${join.name}: ${column.label}`, texts.join(', '), content, column.key === 'name' && texts.length > 0)
        },
      }
    }),
  })),
  ]
})

/** The number of columns of the table, for the cells of the new row. */
const columnCount = computed(() => columns.value.reduce((count, column) => count + ('columns' in column && column.columns ? column.columns.length : 1), 0))

const page = computed(() => props.result.page)
</script>

<template>
  <UEmpty
    v-if="page.totalElements === 0 && !capturing"
    data-testid="catalog-empty"
    icon="i-lucide-table-2"
    :title="t('catalog.noEntries')"
    :description="emptyHint ?? t('catalog.noEntriesHint')"
  />
  <div v-else ref="root" class="flex flex-col gap-4" @keydown.capture="onKeydown" @click="onClick" @dblclick="onDblclick">
    <UTable
      data-testid="catalog-table"
      :data="props.result.rows"
      :columns="columns"
      :sorting="sorting"
      :sorting-options="{ manualSorting: true }"
      :loading="props.loading"
      :meta="{ class: { tr: (row: { original: CatalogRow }) => (props.highlighted?.has(String(row.original.entityId)) ? 'oea-live-changed' : '') } }"
      :get-row-id="(row: CatalogRow, index: number) => `${row.entityId}-${index}`"
      :empty="t('catalog.noEntries')"
      class="rounded-lg border border-default"
    >
      <template v-if="capturing" #body-top><slot name="new-row" :column-count="columnCount" /></template>
    </UTable>
    <template v-if="edit">
      <p class="text-xs text-muted" data-testid="cell-keys">{{ t('catalog.cell.keys') }}</p>
      <p role="status" class="sr-only" data-testid="cell-saved">{{ edit.announcement.value }}</p>
    </template>
    <div v-if="page.totalElements > 0" class="flex items-center justify-between gap-4">
      <p data-testid="catalog-page-info" class="text-sm text-muted">
        {{ t('catalog.pageInfo', { page: page.page + 1, pages: page.totalPages, entries: page.totalElements }) }}
      </p>
      <UPagination
        v-if="page.totalPages > 1"
        data-testid="catalog-pagination"
        :page="page.page + 1"
        :items-per-page="page.pageSize"
        :total="page.totalElements"
        @update:page="(next: number) => emit('page', next - 1)"
      />
    </div>
  </div>
</template>
