<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { checkSpelling, type SpellCheckLanguage } from '../api/spellChecking'
import { capabilities, ensureCapabilities } from '../state/rendering/capabilities'
import { spellCheckLanguage, spellPreferences } from '../state/spellPreferences'
import { batchesOf, SPELL_PAUSE_MS, spellScheduler, textUnits, type SpellCategory, type SpellMatch, type SpellUnit } from '../state/spellScheduler'
import SpellSuggestionPanel from './SpellSuggestionPanel.vue'

// A text field with the spell checking of the chapter editor (design D1, D4 and D6 of us-082-spell-checking-text-fields;
// US-082, REQ-080): a `UTextarea` with a mirror layer over its content that draws the underlines of the LanguageTool
// matches by category, a suggestion panel inside the field, and the icon of an unavailable check. The mirror is built
// with text interpolation only; the field text, the messages and the suggestions never become markup. The browser keeps
// checking the field by itself (`spellcheck`, `lang`).

defineOptions({ inheritAttrs: false })

const props = defineProps<{
  /** the `maxlength` of the field; a suggestion never makes the text longer */
  maxlength?: number | string
  disabled?: boolean
  fetchFn?: typeof fetch
}>()
const model = defineModel<string>()

interface Segment {
  text: string
  /** the index in `underlines` of a match */
  index?: number
}

interface Underline {
  from: number
  to: number
  match: SpellMatch
  ignoreKey: string
}

const { t } = useI18n()
const wrapper = ref<HTMLElement>()
const mirror = ref<HTMLElement>()
const panel = ref<InstanceType<typeof SpellSuggestionPanel>>()
const text = computed(() => model.value ?? '')
const maxLength = computed(() => (props.maxlength === undefined || props.maxlength === '' ? undefined : Number(props.maxlength)))
const preferences = computed(() => spellPreferences())
const language = computed(() => spellCheckLanguage())
const active = computed(() => !props.disabled && capabilities.spellChecking && preferences.value.enabled)

const revision = ref(0)
const ignored = reactive(new Set<string>())
const failed = ref(false)
const attempted = ref(false)
const focused = ref(false)
const scrollTop = ref(0)
const mirrorStyle = ref<Record<string, string>>({})
const opened = ref<{ underline: Underline; original: string; left: number; top: number; caret: [number, number] }>()

const client = spellScheduler.client(
  async (value, languageOfRequest, signal) => {
    try {
      const outcome = await checkSpelling(value, languageOfRequest as SpellCheckLanguage, props.fetchFn, signal)
      return outcome.ok ? { ok: true, matches: outcome.value.matches } : { ok: false }
    } catch {
      return { ok: false }
    }
  },
  (value) => (failed.value = value),
)

let timer: ReturnType<typeof setTimeout> | undefined
function schedule(delay: number) {
  clearTimeout(timer)
  timer = setTimeout(() => void pass(), delay)
}

/** Sends the text if it is not cached yet; the underlines follow from the answer. */
async function pass() {
  client.abort()
  revision.value++
  if (!active.value) return
  const wait = spellScheduler.retryIn()
  if (wait > 0) {
    schedule(wait)
    return
  }
  const lang = language.value
  const pending = textUnits(text.value, lang).filter((unit) => !spellScheduler.cache.has(unit.key))
  if (pending.length === 0) return
  attempted.value = true
  await client.run(batchesOf(pending), lang, () => revision.value++)
}

/** The matches of the current text that are drawn, in order and without overlaps. */
const underlines = computed<Underline[]>(() => {
  void revision.value
  if (!active.value) return []
  const value = text.value
  const result: Underline[] = []
  for (const unit of textUnits(value, language.value) as SpellUnit[]) {
    for (const match of spellScheduler.cache.get(unit.key) ?? []) {
      if (match.category === 'style' && !preferences.value.styleHints) continue
      const from = unit.offset + match.offset
      const to = from + match.length
      if (match.length < 1 || to > value.length || to > unit.offset + unit.text.length) continue
      const ignoreKey = `${unit.key}\u0000${match.offset}\u0000${match.length}`
      if (ignored.has(ignoreKey)) continue
      result.push({ from, to, match, ignoreKey })
    }
  }
  result.sort((a, b) => a.from - b.from)
  return result.filter((underline, index) => index === 0 || underline.from >= result[index - 1]!.to)
})

const segments = computed<Segment[]>(() => {
  const value = text.value
  const list: Segment[] = []
  let at = 0
  underlines.value.forEach((underline, index) => {
    if (underline.from > at) list.push({ text: value.slice(at, underline.from) })
    list.push({ text: value.slice(underline.from, underline.to), index })
    at = underline.to
  })
  if (at < value.length) list.push({ text: value.slice(at) })
  return list
})

const categoryClass = (category: SpellCategory) => `oea-spell oea-spell-${category}`

function textarea(): HTMLTextAreaElement | null {
  return wrapper.value?.querySelector('textarea') ?? null
}

/** Copies what decides the line breaks and the position of the text from the textarea to the mirror. */
function measure() {
  if (disposed) return
  const element = textarea()
  const box = wrapper.value
  if (!element || !box) return
  const computed = getComputedStyle(element)
  const px = (value: string) => Number.parseFloat(value) || 0
  const own = element.getBoundingClientRect()
  const outer = box.getBoundingClientRect()
  mirrorStyle.value = {
    left: `${own.left - outer.left}px`,
    top: `${own.top - outer.top}px`,
    width: `${element.clientWidth + px(computed.borderLeftWidth) + px(computed.borderRightWidth)}px`,
    height: `${element.clientHeight + px(computed.borderTopWidth) + px(computed.borderBottomWidth)}px`,
    boxSizing: 'border-box',
    fontFamily: computed.fontFamily,
    fontSize: computed.fontSize,
    fontWeight: computed.fontWeight,
    fontStyle: computed.fontStyle,
    lineHeight: computed.lineHeight,
    letterSpacing: computed.letterSpacing,
    wordSpacing: computed.wordSpacing,
    textTransform: computed.textTransform,
    textIndent: computed.textIndent,
    tabSize: computed.tabSize,
    direction: computed.direction,
    paddingTop: computed.paddingTop,
    paddingRight: computed.paddingRight,
    paddingBottom: computed.paddingBottom,
    paddingLeft: computed.paddingLeft,
    borderTop: `${computed.borderTopWidth} solid transparent`,
    borderRight: `${computed.borderRightWidth} solid transparent`,
    borderBottom: `${computed.borderBottomWidth} solid transparent`,
    borderLeft: `${computed.borderLeftWidth} solid transparent`,
  }
  scrollTop.value = element.scrollTop
}

function closePanel() {
  opened.value = undefined
}

function underlineAt(position: number): { underline: Underline; index: number } | undefined {
  const index = underlines.value.findIndex((underline) => position >= underline.from && position <= underline.to)
  return index < 0 ? undefined : { underline: underlines.value[index]!, index }
}

/** Opens the panel below the match; the focus goes to its first button. */
async function open(found: { underline: Underline; index: number }) {
  const element = textarea()
  const box = wrapper.value
  if (!element || !box) return
  const span = mirror.value?.querySelector(`[data-spell-index="${found.index}"]`)
  const own = box.getBoundingClientRect()
  const rect = span?.getBoundingClientRect()
  const left = Math.max(0, Math.min((rect?.left ?? own.left) - own.left, Math.max(0, own.width - 288)))
  const top = (rect?.bottom ?? own.top) - own.top + 4
  opened.value = { underline: found.underline, original: text.value.slice(found.underline.from, found.underline.to), left, top, caret: [element.selectionStart, element.selectionEnd] }
  await nextTick()
  panel.value?.focusFirst()
}

function onClick() {
  const element = textarea()
  if (!element || !active.value) return
  const found = element.selectionStart === element.selectionEnd ? underlineAt(element.selectionStart) : undefined
  if (found) void open(found)
  else closePanel()
}

function onKeydown(event: KeyboardEvent) {
  if (event.key === 'Escape' && opened.value) {
    event.preventDefault()
    event.stopPropagation()
    dismiss()
    return
  }
  if (!active.value || event.key !== '.' || !(event.ctrlKey || event.metaKey)) return
  const element = textarea()
  const found = element && element.selectionStart === element.selectionEnd ? underlineAt(element.selectionStart) : undefined
  if (!found) return
  event.preventDefault()
  void open(found)
}

/** Closes the panel and returns the focus to the textarea with the caret where it was. */
function dismiss() {
  const caret = opened.value?.caret
  closePanel()
  const element = textarea()
  if (element) {
    element.focus()
    if (caret) element.setSelectionRange(caret[0], caret[1])
  }
}

/** Whether the suggestion fits into the field: it never makes the text longer than `maxlength`. */
function allowed(suggestion: string): boolean {
  const current = opened.value?.underline
  if (!current || maxLength.value === undefined) return true
  return text.value.length - (current.to - current.from) + suggestion.length <= maxLength.value
}

function apply(suggestion: string) {
  const current = opened.value?.underline
  const element = textarea()
  if (!current || !element) return
  // the text changed since it was checked: nothing is replaced
  if (text.value.slice(current.from, current.to) !== opened.value?.original || !allowed(suggestion)) return
  element.focus()
  element.setSelectionRange(current.from, current.to)
  let done = false
  try {
    // keeps the undo stack of the browser: one undo reverts the replacement
    done = typeof document.execCommand === 'function' && document.execCommand('insertText', false, suggestion)
  } catch {
    done = false
  }
  if (!done) {
    element.setRangeText(suggestion, current.from, current.to, 'end')
    element.dispatchEvent(new Event('input', { bubbles: true }))
  }
  closePanel()
}

function ignore() {
  const current = opened.value?.underline
  if (current) ignored.add(current.ignoreKey)
  dismiss()
}

const panelState = computed(() => {
  const current = opened.value?.underline
  return current ? { category: current.match.category, message: current.match.message, suggestions: current.match.suggestions, ignore } : undefined
})

function onFocusout(event: FocusEvent) {
  const next = event.relatedTarget
  if (!(next instanceof Node) || !wrapper.value?.contains(next)) closePanel()
}

const onScroll = () => (scrollTop.value = textarea()?.scrollTop ?? 0)
const onFocus = () => (focused.value = true)
const onBlur = () => (focused.value = false)

let observer: ResizeObserver | undefined
let disposed = false
onMounted(() => {
  void ensureCapabilities(props.fetchFn)
  const element = textarea()
  if (element) {
    element.addEventListener('scroll', onScroll)
    element.addEventListener('click', onClick)
    element.addEventListener('keydown', onKeydown)
    element.addEventListener('focus', onFocus)
    element.addEventListener('blur', onBlur)
    observer = new ResizeObserver(measure)
    observer.observe(element)
  }
  measure()
  schedule(SPELL_PAUSE_MS)
})
onBeforeUnmount(() => {
  disposed = true
  clearTimeout(timer)
  observer?.disconnect()
  const element = textarea()
  element?.removeEventListener('scroll', onScroll)
  element?.removeEventListener('click', onClick)
  element?.removeEventListener('keydown', onKeydown)
  element?.removeEventListener('focus', onFocus)
  element?.removeEventListener('blur', onBlur)
  client.dispose()
})

// a changed text drops its underlines until the next answer, and the ignored matches
watch(text, () => {
  closePanel()
  ignored.clear()
  revision.value++
  schedule(SPELL_PAUSE_MS)
})
watch([active, language], () => schedule(SPELL_PAUSE_MS))
watch(underlines, () => void nextTick(measure))
</script>

<template>
  <div ref="wrapper" class="relative w-full" data-testid="spell-textarea" @focusout="onFocusout">
    <UTextarea
      v-bind="$attrs"
      v-model="model"
      :maxlength="maxLength"
      :disabled="disabled"
      :spellcheck="preferences.enabled ? 'true' : 'false'"
      :lang="language"
    />
    <div
      v-if="segments.length > 0 && underlines.length > 0"
      ref="mirror"
      class="pointer-events-none absolute overflow-hidden"
      :style="mirrorStyle"
      aria-hidden="true"
      data-testid="spell-mirror"
    >
      <div class="whitespace-pre-wrap break-words text-transparent" :style="{ transform: `translateY(${-scrollTop}px)` }"><template v-for="(segment, index) in segments" :key="index"><span v-if="segment.index !== undefined" :class="categoryClass(underlines[segment.index]!.match.category)" :data-spell-index="segment.index" :data-spell-category="underlines[segment.index]!.match.category">{{ segment.text }}</span><template v-else>{{ segment.text }}</template></template></div>
    </div>
    <div v-if="failed && (focused || attempted)" class="pointer-events-none absolute end-2 top-1.5">
      <UIcon name="i-lucide-triangle-alert" class="pointer-events-auto size-4 text-warning" role="img" :aria-label="t('documentation.spell.unavailable')" :title="t('documentation.spell.unavailable')" data-testid="spell-unavailable" />
    </div>
    <SpellSuggestionPanel
      v-if="opened && panelState"
      ref="panel"
      class="absolute"
      :state="panelState"
      :allowed="allowed"
      :style="{ left: `${opened.left}px`, top: `${opened.top}px` }"
      @apply="apply"
      @close="dismiss"
    />
  </div>
</template>
