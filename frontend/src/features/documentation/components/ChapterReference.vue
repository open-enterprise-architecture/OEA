<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute } from 'vue-router'
import type { ChapterReferenceTarget } from '../../../shared/state/chapterReference'

// A chapter cross-reference in the read view (design D3 of us-131-chapter-cross-references; US-131 AC2 and AC3): the
// current title of the chapter as a link that selects it on SCR-069, or "[deleted chapter]" in red without a link when
// the chapter is gone, belongs to another document or the view has no chapters. The title is set as text, the link
// target is the same page with `?chapter=<id>`, never an address from the Markdown.
const props = defineProps<{ target?: ChapterReferenceTarget }>()
const emit = defineEmits<{ navigate: [chapterId: string] }>()
const { t } = useI18n()
const route = useRoute()
const href = computed(() => (props.target ? { query: { ...route.query, chapter: props.target.id } } : undefined))
</script>

<template>
  <RouterLink v-if="target && href" :to="href" class="text-primary underline" data-testid="chapter-reference" @click.prevent="emit('navigate', target.id)">{{ target.title }}</RouterLink>
  <span v-else class="text-error" data-testid="chapter-reference-deleted">{{ t('documentation.reference.deleted') }}</span>
</template>
