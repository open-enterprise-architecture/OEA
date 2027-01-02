<script setup lang="ts">
import UButton from '@nuxt/ui/components/Button.vue'
import UIcon from '@nuxt/ui/components/Icon.vue'
import type { TableColumn } from '@nuxt/ui'
import { computed, h } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import type { CatalogColumn, CatalogQueryResult, CatalogRow, CatalogSort, JoinMode } from '../api/catalogs'
import UBadge from '@nuxt/ui/components/Badge.vue'
import { currentLanguage } from '../../../i18n'
import EntityName from '../../../shared/components/EntityName.vue'
import { session } from '../../../shared/state/session'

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
const props = defineProps<{ result: CatalogQueryResult; loading?: boolean; primaryLabel?: string; readOnly?: boolean; placeable?: boolean; restorable?: boolean; highlighted?: ReadonlySet<string>; /** a new row is open (US-069): the slot `new-row` shows it at the top, also without entries */ capturing?: boolean; /** what to do in an empty catalog */ emptyHint?: string }>()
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
    cell: ({ row }: { row: { original: CatalogRow } }) => cell(row.original, row.original.values[column.key] ?? '', index === 0, column.key),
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
        cell: ({ row }: { row: { original: CatalogRow } }) => {
          const results = row.original.joinResults?.[join.id] ?? []
          // the name of a joined entity opens "Show details" too
          const shown = results.map((result) => {
            const value = result.values[column.key] ?? ''
            return column.key === 'name' && value !== '' ? h(EntityName, { entityId: result.entityId, name: value }) : value
          })
          return join.mode === 'rows' ? (shown[0] ?? '') : h('ul', { 'data-testid': 'join-cell' }, shown.map((value) => h('li', [value])))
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
  <div v-else class="flex flex-col gap-4">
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
