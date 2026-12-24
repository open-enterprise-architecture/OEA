<script setup lang="ts">
import { useI18n } from 'vue-i18n'
import EntityName from '../../../shared/components/EntityName.vue'
import { currentLanguage } from '../../../i18n'
import type { TrmCategory, TrmSbbRef } from '../api/trm'

// The detail of the selected category on SCR-033 (US-116, US-117): description, evaluation criteria, the preferred standard, the accepted
// alternatives and the deprecated options with their governance status, the classified entities and the review date. Actions follow
// the permissions: "Edit", "Mark as reviewed" and "New subcategory" need entity:write, "Delete" entity:delete (never for an imported category).
defineProps<{ category: TrmCategory; canWrite: boolean; canDelete: boolean; canAddBelow: boolean; reviewing?: boolean }>()
const emit = defineEmits<{ edit: []; review: []; addBelow: []; delete: [] }>()
const { t } = useI18n()

function date(value: string | null | undefined): string {
  return value ? new Date(`${value}T00:00:00`).toLocaleDateString(currentLanguage(), { dateStyle: 'medium' }) : t('trm.review.never')
}

function status(ref: TrmSbbRef): string {
  return ref.governanceStatusRestricted ? t('trm.review.restricted') : (ref.governanceStatus ?? '')
}
</script>

<template>
  <section class="flex flex-col gap-4" data-testid="trm-detail" :aria-label="category.name">
    <div class="flex flex-wrap items-start justify-between gap-2">
      <div class="flex flex-col gap-1">
        <h2 class="text-lg font-semibold text-highlighted" data-testid="trm-detail-name">{{ category.name }}</h2>
        <div class="flex flex-wrap items-center gap-2 text-sm text-muted">
          <span>{{ t('trm.level', { level: category.level }) }}</span>
          <UBadge v-if="category.sourcePackage" size="sm" color="neutral" variant="outline" :label="t('trm.imported', { name: category.sourcePackage.name })" data-testid="trm-detail-imported" />
          <UBadge v-if="category.stale" size="sm" color="warning" variant="subtle" icon="i-lucide-clock-alert" :label="t('trm.review.due')" data-testid="trm-detail-stale" />
        </div>
      </div>
      <div v-if="canWrite || canDelete" class="flex flex-wrap gap-2">
        <UButton v-if="canWrite" color="neutral" variant="outline" size="sm" icon="i-lucide-pencil" :label="t('trm.detail.edit')" data-testid="trm-edit" @click="emit('edit')" />
        <UButton v-if="canWrite" color="neutral" variant="outline" size="sm" icon="i-lucide-check-check" :loading="reviewing" :label="t('trm.detail.markReviewed')" data-testid="trm-review" @click="emit('review')" />
        <UButton v-if="canWrite && canAddBelow" color="neutral" variant="outline" size="sm" icon="i-lucide-plus" :label="t('trm.newSub')" data-testid="trm-add-below" @click="emit('addBelow')" />
        <UButton v-if="canDelete && !category.sourcePackage" color="error" variant="outline" size="sm" icon="i-lucide-trash-2" :label="t('trm.detail.delete')" data-testid="trm-delete" @click="emit('delete')" />
      </div>
    </div>
    <UAlert v-if="category.sourcePackage" color="info" variant="subtle" icon="i-lucide-lock" data-testid="trm-detail-imported-hint" :description="t('trm.importedHint')" />
    <dl class="grid gap-3 @md:grid-cols-2">
      <div class="@md:col-span-2">
        <dt class="text-xs font-medium uppercase text-muted">{{ t('trm.detail.description') }}</dt>
        <dd class="whitespace-pre-wrap text-sm" data-testid="trm-detail-description">{{ category.description || '–' }}</dd>
      </div>
      <div class="@md:col-span-2">
        <dt class="text-xs font-medium uppercase text-muted">{{ t('trm.detail.criteria') }}</dt>
        <dd v-if="category.evaluationCriteriaRestricted" class="text-sm text-muted" data-testid="trm-detail-criteria-restricted">{{ t('trm.review.restricted') }}</dd>
        <dd v-else class="whitespace-pre-wrap text-sm" data-testid="trm-detail-criteria">{{ category.evaluationCriteria || t('trm.detail.criteriaEmpty') }}</dd>
      </div>
      <div>
        <dt class="text-xs font-medium uppercase text-muted">{{ t('trm.detail.preferred') }}</dt>
        <dd class="text-sm" data-testid="trm-detail-preferred">
          <span v-if="category.preferredStandard" class="inline-flex flex-wrap items-center gap-2">
            <EntityName :entity-id="category.preferredStandard.entityId" :name="category.preferredStandard.name" class="font-medium" />
            <span class="text-muted">{{ status(category.preferredStandard) }}</span>
          </span>
          <span v-else class="text-muted">{{ t('trm.detail.none') }}</span>
        </dd>
      </div>
      <div>
        <dt class="text-xs font-medium uppercase text-muted">{{ t('trm.review.lastReviewed') }}</dt>
        <dd class="text-sm" data-testid="trm-detail-reviewed">
          <span v-if="category.lastReviewedRestricted" class="text-muted">{{ t('trm.review.restricted') }}</span>
          <span v-else>{{ date(category.lastReviewed) }}</span>
        </dd>
      </div>
      <div>
        <dt class="text-xs font-medium uppercase text-muted">{{ t('trm.detail.accepted') }}</dt>
        <dd class="text-sm" data-testid="trm-detail-accepted">
          <ul v-if="category.acceptedAlternatives.length > 0" class="flex flex-col gap-1">
            <li v-for="ref in category.acceptedAlternatives" :key="ref.entityId" class="inline-flex flex-wrap items-center gap-2">
              <EntityName :entity-id="ref.entityId" :name="ref.name" class="font-medium" />
              <span class="text-muted">{{ status(ref) }}</span>
            </li>
          </ul>
          <span v-else class="text-muted">{{ t('trm.detail.none') }}</span>
        </dd>
      </div>
      <div>
        <dt class="text-xs font-medium uppercase text-muted">{{ t('trm.detail.deprecated') }}</dt>
        <dd class="text-sm" data-testid="trm-detail-deprecated">
          <ul v-if="category.deprecatedOptions.length > 0" class="flex flex-col gap-1">
            <li v-for="ref in category.deprecatedOptions" :key="ref.entityId" class="inline-flex flex-wrap items-center gap-2">
              <EntityName :entity-id="ref.entityId" :name="ref.name" class="font-medium" />
              <span class="text-muted">{{ status(ref) }}</span>
            </li>
          </ul>
          <span v-else class="text-muted">{{ t('trm.detail.none') }}</span>
        </dd>
      </div>
      <div>
        <dt class="text-xs font-medium uppercase text-muted">{{ t('trm.detail.classified') }}</dt>
        <dd class="text-sm" data-testid="trm-detail-classified">{{ category.classifiedEntityCount }}</dd>
      </div>
    </dl>
  </section>
</template>
