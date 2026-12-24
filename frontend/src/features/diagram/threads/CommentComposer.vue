<script setup lang="ts">
import { computed, onBeforeUnmount, ref, useId, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { usePageInView } from '../../../shared/workspace/inView'
import { useUnsavedInputs } from '../../../shared/workspace/unsaved'
import { codePoints, validText } from '../notes/noteModel'
import { searchMentionable, THREAD_LIMITS, type MentionablePerson } from './threadApi'

// The text field of a comment (US-165, design D4 and D7 of us-165-diagram-notes-and-threads; SCR-021): 1 to 4000 characters with a counter
// that blocks the send above the limit, and mention suggestions after "@" (debounced, at most 20 persons, chosen with the arrow keys,
// Enter or Tab; Escape closes the list). The mentioned persons are sent as IDs, at most 20.
const props = defineProps<{
  diagramId: string
  fetchFn?: typeof fetch
  /** the action is not possible now (no connection, or a request is running) */
  disabled?: boolean
  /** the text the field starts with (an edit) and the mentions it already has */
  initialText?: string
  initialMentions?: MentionablePerson[]
  label: string
  submitLabel: string
  /** the message of the last refusal */
  error?: string
  testid: string
}>()
const emit = defineEmits<{ submit: [text: string, mentions: number[]]; cancel: [] }>()
const { t } = useI18n()

const DEBOUNCE_MS = 250
const text = ref(props.initialText ?? '')
const mentioned = ref(new Map<number, string>((props.initialMentions ?? []).map((person) => [person.id, person.displayName])))
const suggestions = ref<MentionablePerson[]>([])
const active = ref(0)
const listId = `mentions-${useId()}`
const area = ref<HTMLTextAreaElement>()
let timer: ReturnType<typeof setTimeout> | undefined
let asked = 0

// a comment that is written and not sent is an input a closing tab would lose; the list of suggestions closes with the page (US-173, D6, D7)
useUnsavedInputs({ dirty: () => text.value !== (props.initialText ?? ''), names: () => [t('tabs.inputs.comment')] })
const inView = usePageInView()
watch(inView, (shown) => {
  if (!shown) suggestions.value = []
})

const length = computed(() => codePoints(text.value))
const valid = computed(() => validText(text.value))

/** The name part after the last "@" before the caret, when the "@" starts a word. */
function query(): { start: number; part: string } | undefined {
  const caret = area.value?.selectionStart ?? text.value.length
  const before = text.value.slice(0, caret)
  const match = /(^|\s)@([^\s@]{1,100})$/u.exec(before)
  return match ? { start: before.length - match[2].length - 1, part: match[2] } : undefined
}

function typed() {
  clearTimeout(timer)
  const found = query()
  if (!found) {
    suggestions.value = []
    return
  }
  const ticket = ++asked
  timer = setTimeout(async () => {
    try {
      const persons = await searchMentionable(props.diagramId, found.part, props.fetchFn)
      if (ticket === asked) {
        suggestions.value = persons.slice(0, THREAD_LIMITS.suggestions)
        active.value = 0
      }
    } catch {
      if (ticket === asked) suggestions.value = []
    }
  }, DEBOUNCE_MS)
}

function choose(person: MentionablePerson) {
  const found = query()
  if (!found) return
  if (!mentioned.value.has(person.id) && mentioned.value.size >= THREAD_LIMITS.mentions) {
    suggestions.value = []
    return
  }
  const caret = area.value?.selectionStart ?? text.value.length
  text.value = `${text.value.slice(0, found.start)}@${person.displayName} ${text.value.slice(caret)}`
  mentioned.value.set(person.id, person.displayName)
  suggestions.value = []
}

function keydown(event: KeyboardEvent) {
  if (suggestions.value.length > 0) {
    if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
      event.preventDefault()
      const step = event.key === 'ArrowDown' ? 1 : -1
      active.value = (active.value + step + suggestions.value.length) % suggestions.value.length
    } else if (event.key === 'Enter' || event.key === 'Tab') {
      event.preventDefault()
      choose(suggestions.value[active.value])
    } else if (event.key === 'Escape') {
      event.preventDefault()
      event.stopPropagation()
      suggestions.value = []
    }
    return
  }
  if (event.key === 'Enter' && (event.ctrlKey || event.metaKey)) {
    event.preventDefault()
    send()
  } else if (event.key === 'Escape') {
    emit('cancel')
  }
}

/** The IDs of the mentioned persons whose "@name" is still in the text. */
function mentions(): number[] {
  return [...mentioned.value].filter(([, name]) => text.value.includes(`@${name}`)).map(([id]) => id)
}

function send() {
  if (!valid.value || props.disabled) return
  emit('submit', text.value, mentions())
}

onBeforeUnmount(() => clearTimeout(timer))

defineExpose({ clear: () => { text.value = ''; mentioned.value = new Map() } })
</script>

<template>
  <form class="flex flex-col gap-1" :data-testid="`${testid}-form`" @submit.prevent="send">
    <label class="text-xs font-medium text-muted" :for="`${listId}-input`">{{ label }}</label>
    <div class="relative">
      <textarea
        :id="`${listId}-input`"
        ref="area"
        v-model="text"
        rows="3"
        class="w-full rounded-md border border-accented bg-default p-2 text-sm"
        aria-autocomplete="list"
        :aria-controls="suggestions.length > 0 ? listId : undefined"
        :aria-activedescendant="suggestions.length > 0 ? `${listId}-${active}` : undefined"
        :aria-invalid="!valid && text.length > 0"
        :aria-describedby="`${listId}-counter`"
        :disabled="disabled"
        :data-testid="`${testid}-input`"
        @input="typed"
        @keydown="keydown"
      />
      <ul v-if="suggestions.length > 0" :id="listId" role="listbox" :aria-label="t('diagrams.threads.mentions')" class="absolute inset-x-0 top-full z-30 max-h-48 overflow-auto rounded-md border border-accented bg-default p-1 shadow-lg" :data-testid="`${testid}-suggestions`">
        <li v-for="(person, index) in suggestions" :id="`${listId}-${index}`" :key="person.id" role="option" :aria-selected="index === active" class="cursor-pointer rounded-sm px-2 py-1 text-sm" :class="index === active ? 'bg-elevated' : ''" :data-testid="`${testid}-suggestion-${person.id}`" @mousedown.prevent="choose(person)">
          {{ person.displayName }}
        </li>
      </ul>
    </div>
    <div class="flex flex-wrap items-center gap-2">
      <span :id="`${listId}-counter`" class="text-xs" :class="length > THREAD_LIMITS.text ? 'font-semibold text-error' : 'text-muted'" role="status" :data-testid="`${testid}-counter`">{{ length }} / {{ THREAD_LIMITS.text }}</span>
      <span v-if="error" class="text-xs text-error" role="alert" :data-testid="`${testid}-error`">{{ error }}</span>
      <div class="ms-auto flex gap-1">
        <UButton type="button" size="xs" color="neutral" variant="ghost" :label="t('diagrams.threads.cancel')" :data-testid="`${testid}-cancel`" @click="emit('cancel')" />
        <UButton type="submit" size="xs" :disabled="!valid || disabled" :label="submitLabel" :data-testid="`${testid}-submit`" />
      </div>
    </div>
  </form>
</template>
