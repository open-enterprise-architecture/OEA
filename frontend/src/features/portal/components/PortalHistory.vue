<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import type { HistoryFilter } from '../../entity/api/history'
import EntityHistoryView from '../../entity/components/EntityHistoryView.vue'
import { portalHistoryReader } from '../api/portal'
import { tabQueryWriter } from '../state/tabQuery'

// The tab "History" of SCR-051 (design D3 of us-071-portal-entity-lineage-history): the timeline of SCR-026 read-only: no restore and no
// open issues, restore markers as text. The filters and the expanded version are kept in the URL (`from` and `to` as days
// `YYYY-MM-DD`, `actor`, `version`) and restored from it; an invalid value is ignored. Only the portal operations are called.
const props = defineProps<{ entityId: number; fetchFn?: typeof fetch }>()
const { t } = useI18n()
const route = useRoute()
const router = useRouter()

const reader = computed(() => portalHistoryReader(props.fetchFn))

function text(value: unknown): string | undefined {
  return typeof value === 'string' ? value : undefined
}

/** A day `YYYY-MM-DD` that exists, else `undefined`. */
function dayOf(value: unknown): string | undefined {
  const day = text(value)
  if (day === undefined || !/^\d{4}-\d{2}-\d{2}$/.test(day)) return undefined
  const date = new Date(`${day}T00:00:00Z`)
  return !Number.isNaN(date.getTime()) && date.toISOString().startsWith(day) ? day : undefined
}

/** A positive whole number, else `undefined`. */
function positive(value: unknown): number | undefined {
  const digits = text(value)
  return digits !== undefined && /^[1-9]\d*$/.test(digits) && Number.isSafeInteger(Number(digits)) ? Number(digits) : undefined
}

// the URL gives the start; from then on the filter and the version are held here and written to the URL
const filter = ref<HistoryFilter>({
  actor: String(positive(route.query.actor) ?? '-'),
  from: dayOf(route.query.from) ?? '',
  to: dayOf(route.query.to) ?? '',
})
const version = ref<number | undefined>(positive(route.query.version))
const write = tabQueryWriter(router)

watch([filter, version], () =>
  write({
    actor: filter.value.actor === '-' ? undefined : filter.value.actor,
    from: filter.value.from,
    to: filter.value.to,
    version: version.value === undefined ? undefined : String(version.value),
  }),
)
</script>

<template>
  <section role="tabpanel" :aria-label="t('portal.entity.history.panel')" class="flex flex-col gap-6" data-testid="portal-entity-history">
    <EntityHistoryView
      :entity-id="entityId"
      :reader="reader"
      :actions="false"
      v-model:filter="filter"
      v-model:expanded-version="version"
    />
  </section>
</template>
