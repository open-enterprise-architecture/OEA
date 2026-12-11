<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import EntityName from './EntityName.vue'

// The two notices of the continuum on an entity (US-108 AC2, AC3; design D1 to D3 of us-108-sbb-governance-protection): "Product in
// use is prohibited – migration required" with the names of the prohibited products and "+n" beyond the listed ones, and the
// warning for an SBB without ABB reference and the one for a reference architecture without ABBs and patterns. Neither blocks anything; the server derives both when it reads the entity.
const props = defineProps<{
  products?: { id: number; name: string }[]
  count?: number
  withoutAbb?: boolean
  /** a reference architecture without ABBs and patterns (change us-109-patterns-reference-architectures) */
  withoutComposition?: boolean
}>()
const { t } = useI18n()

const beyond = computed(() => Math.max((props.count ?? 0) - (props.products?.length ?? 0), 0))
</script>

<template>
  <div v-if="(count ?? 0) > 0 || withoutAbb || withoutComposition" class="flex flex-col gap-2">
    <UAlert
      v-if="(count ?? 0) > 0"
      color="error"
      variant="subtle"
      icon="i-lucide-ban"
      data-testid="prohibited-notice"
      :title="t('governance.prohibited')"
    >
      <template #description>
        <span class="flex flex-wrap items-center gap-x-2 gap-y-1" data-testid="prohibited-products">
          <span>{{ t('governance.prohibitedProducts') }}:</span>
          <EntityName v-for="product in products" :key="product.id" :entity-id="product.id" :name="product.name" class="font-medium" />
          <span v-if="beyond > 0" data-testid="prohibited-more">{{ t('governance.more', { count: beyond }) }}</span>
        </span>
      </template>
    </UAlert>
    <UAlert
      v-if="withoutAbb"
      color="warning"
      variant="subtle"
      icon="i-lucide-triangle-alert"
      data-testid="without-abb-warning"
      :title="t('governance.withoutAbb')"
    />
    <UAlert
      v-if="withoutComposition"
      color="warning"
      variant="subtle"
      icon="i-lucide-triangle-alert"
      data-testid="without-composition-warning"
      :title="t('governance.withoutComposition')"
    />
  </div>
</template>
