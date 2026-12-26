// The tabs of the work area and their coupling with the application router (US-173, design D1, D2, D4 and D6 of
// us-173-work-area-tabs). One controller per router: the state of the tabs, the route and router of each tab, the rules for
// every navigation that does not come from a page, the storage, and the question about unsaved inputs.
import { computed, ref, shallowRef, watch, type ComputedRef, type Ref, type ShallowRef } from 'vue'
import type { NavigationFailure, RouteLocationNormalized, RouteLocationResolved, Router } from 'vue-router'
import { passwordChangeTarget, portalTarget } from '../../router/guards'
import { principalKey } from '../../shared/live/applicationLive'
import { isPortalSession, session } from '../../shared/state/session'
import { i18n } from '../../i18n'
import { setSelectionBlock } from '../../shared/state/selection'
import { onLoggedOut, panelInputsHandle, setInputsConfirmer } from '../../shared/workspace/unsaved'
import type { TabContext, UnsavedHandle } from '../../shared/workspace/tabContext'
import { isFramelessPath } from '../frame'
import { clear, read, WRITE_DELAY_MS, write } from './tabStorage'
import { createTabRouter, tabRoute } from './tabRouter'
import {
  activateTab,
  activeTab,
  becomePage,
  closeTab,
  closeTabs,
  emptyState,
  findTab,
  isLastStart,
  moveTab,
  namesOnlyKey,
  openTab,
  setAddress,
  setRatio,
  setTitle,
  tabKey,
  tabOfKey,
  type OpenInput,
  type Side,
  type Tab,
  type TabsState,
} from './tabs'

const START: OpenInput = { key: '/', address: '/' }
/** The start page of a portal session: the page "Portal" (design D3 of us-175-portal-frame). */
const PORTAL_START: OpenInput = { key: '/portal', address: '/portal' }

/** Whether a modal dialog covers the window: it keeps bar, menu and history out of reach (design D6). */
function modalDialogOpen(): boolean {
  return typeof document !== 'undefined' && document.querySelector('[role="dialog"][data-state="open"], dialog[open], [aria-modal="true"]') !== null
}

/** What the question about unsaved inputs shows (design D6). */
export interface InputsQuestion {
  /** the names of the tabs and what is not saved in them */
  entries: { tab: string; names: string[] }[]
  /** whether every dirty page can save */
  canSave: boolean
  answer: (choice: 'save' | 'discard' | 'stay') => void
}

export interface TabEnv {
  route: ShallowRef<RouteLocationResolved>
  router: Router
  context: TabContext
}

export interface TabsController {
  state: ShallowRef<TabsState>
  question: Ref<InputsQuestion | undefined>
  /** the key of the start page of the session: the page that stays when the last tab closes */
  startKey: ComputedRef<string>
  /** whether the tabs may show: a person is known */
  person: Ref<string | undefined>
  activeId: ComputedRef<string | undefined>
  env: (id: string) => TabEnv
  isActive: (id: string) => boolean
  isDirty: (id: string) => boolean
  titleOf: (tab: Tab) => string | undefined
  activate: (id: string) => void
  activateSide: (side: Side) => void
  close: (id: string) => Promise<boolean>
  closeOthers: (id: string) => Promise<void>
  move: (id: string, side: Side, index?: number) => void
  setRatio: (ratio: number) => void
  /** asks about all tabs with unsaved inputs; true to go ahead (design D6) */
  confirmLeave: () => Promise<boolean>
  /** forget everything of the tabs: logout */
  forget: () => void
  /** for the tests and the manual `restore` after the session is known */
  sync: () => void
  dispose: () => void
}

const controllers = new WeakMap<Router, TabsController>()

/** The controller of a router; created on first use. */
export function tabsController(router: Router): TabsController {
  let controller = controllers.get(router)
  if (!controller) {
    controller = createController(router)
    controllers.set(router, controller)
  }
  return controller
}

function createController(router: Router): TabsController {
  const state = shallowRef<TabsState>(emptyState())
  const question = ref<InputsQuestion>()
  const person = ref<string | undefined>()
  const envs = new Map<string, TabEnv>()
  const registries = new Map<string, Set<UnsavedHandle>>()
  const dirtyTick = ref(0)
  let clock = 0
  const now = () => ++clock
  let restored = false
  let popping = false
  let pending: { target: string; tabId: string; replace: boolean } | undefined
  let writeTimer: ReturnType<typeof setTimeout> | undefined
  const stopFns: (() => void)[] = []

  const keyOf = (address: string): string | undefined => {
    const resolved = router.resolve(address)
    if (resolved.matched.length === 0 || isFramelessPath(resolved.path)) return undefined
    return tabKey(resolved)
  }
  const framedRoute = (route: { path: string; matched: unknown[] }) => route.matched.length > 0 && !isFramelessPath(route.path)
  const start = (): OpenInput => (isPortalSession(session.me) ? PORTAL_START : START)
  const startKey = computed(() => start().key)
  const activeId = computed(() => state.value.active[state.value.activeSide])
  const isActive = (id: string) => state.value.active[state.value.activeSide] === id

  // ---- state and storage ----

  function commit(next: TabsState) {
    if (next === state.value) return
    state.value = next
    for (const tab of next.tabs) {
      const env = envs.get(tab.id)
      if (env && env.route.value.fullPath !== tab.address) env.route.value = router.resolve(tab.address)
    }
    for (const id of [...envs.keys()]) {
      if (!findTab(next, id)) {
        envs.delete(id)
        registries.delete(id)
      }
    }
    schedulePersist()
  }

  function persistNow() {
    clearTimeout(writeTimer)
    writeTimer = undefined
    if (person.value && restored) write(state.value, person.value)
  }
  function schedulePersist() {
    clearTimeout(writeTimer)
    writeTimer = setTimeout(persistNow, WRITE_DELAY_MS)
  }
  const onPageHide = () => persistNow()
  if (typeof window !== 'undefined') window.addEventListener('pagehide', onPageHide)

  // ---- the environment of a tab ----

  function env(id: string): TabEnv {
    let existing = envs.get(id)
    if (existing) return existing
    const tab = findTab(state.value, id)
    const route = shallowRef<RouteLocationResolved>(router.resolve(tab?.address ?? '/'))
    const host = {
      route,
      navigate: (target: RouteLocationResolved, replace: boolean) => navigateFrom(id, target, replace),
      back: () => {
        if (isActive(id)) router.back()
      },
      forward: () => {
        if (isActive(id)) router.forward()
      },
      go: (delta: number) => {
        if (isActive(id)) router.go(delta)
      },
    }
    const context: TabContext = {
      register(handle) {
        const set = registries.get(id) ?? new Set()
        registries.set(id, set)
        set.add(handle)
        dirtyTick.value += 1
        return () => {
          set.delete(handle)
          dirtyTick.value += 1
        }
      },
      setTitle(title) {
        commit(setTitle(state.value, id, title))
      },
      isOpen(address) {
        const key = keyOf(address)
        return key !== undefined && tabOfKey(state.value, key) !== undefined
      },
      hasUnsavedInputs: () => isDirty(id),
    }
    existing = { route, router: createTabRouter(router, host), context }
    // the route object the page injects is made in `TabPage` from `route`
    envs.set(id, existing)
    return existing
  }

  /** The address a tab that is open is activated with when a navigation names nothing beyond its page: its own, with `from` taken in. */
  function activatedAddress(address: string, to: RouteLocationResolved | RouteLocationNormalized): string {
    const own = router.resolve(address)
    const from = to.query.from
    return from === undefined ? own.fullPath : router.resolve({ path: own.path, query: { ...own.query, from }, hash: own.hash }).fullPath
  }

  /** a navigation that a page of tab `id` starts (design D2, table) */
  async function navigateFrom(id: string, target: RouteLocationResolved, replace: boolean): Promise<NavigationFailure | void | undefined> {
    const tab = findTab(state.value, id)
    if (!tab) {
      // the tabs were forgotten (logout): a page without the frame is reached by the application router
      return framedRoute(target) ? undefined : replace ? router.replace(target.fullPath) : router.push(target.fullPath)
    }
    if (!framedRoute(target)) {
      // a page without the frame: the application router, after the question for all tabs
      if (!isActive(id)) return undefined
      if (!(await confirmLeave())) return undefined
      return replace ? router.replace(target.fullPath) : router.push(target.fullPath)
    }
    const key = tabKey(target)
    if (!isActive(id)) {
      // in the background the guards are asked without a navigation
      if (passwordChangeTarget(target.path, session.me) !== true || portalTarget(target.path, session.me, target.query) !== true) return undefined
      const other = tabOfKey(state.value, key)
      if (key === tab.key) {
        commit(setAddress(state.value, id, target.fullPath))
      } else if (replace) {
        if (other) commit(closeTab(setAddress(state.value, other.id, target.fullPath), id, now(), start()))
        else commit(becomePage(setAddress(state.value, id, target.fullPath), id, { key, address: target.fullPath }))
      } else {
        commit(openTab(state.value, { key, address: target.fullPath }, now(), { activate: false, side: tab.side, after: id }))
      }
      return undefined
    }
    // a link of a page to a page that is open and names nothing beyond its key (e.g. "Back to the catalog"): the tab is activated as it is
    const open = tabOfKey(state.value, key)
    if (open && open.id !== id && namesOnlyKey(target)) {
      const own = activatedAddress(open.address, target)
      if (own !== target.fullPath) target = router.resolve(own)
    }
    pending = { target: target.fullPath, tabId: id, replace }
    return replace ? router.replace(target.fullPath) : router.push(target.fullPath)
  }

  // ---- arrivals: every navigation of the application router ----

  function arrive(to: RouteLocationNormalized) {
    if (!person.value || !framedRoute(to)) return
    ensureRestored()
    const key = tabKey(to)
    const intent = pending
    pending = undefined
    let next = state.value
    const caller = intent ? findTab(next, intent.tabId) : undefined
    if (intent?.replace && caller && caller.key !== key) {
      const other = tabOfKey(next, key)
      if (other) {
        next = closeTab(next, caller.id, now(), start())
        next = openTab(next, { key, address: to.fullPath }, now())
      } else {
        next = becomePage(next, caller.id, { key, address: to.fullPath })
        next = activateTab(next, caller.id, now())
      }
    } else {
      next = openTab(next, { key, address: to.fullPath }, now())
    }
    commit(next)
  }

  function ensureRestored() {
    if (restored || !person.value) return
    restored = true
    // a stored address of the work area that a portal session leaves for the portal is replaced by its target, without its title
    const stored = read(person.value, keyOf, (address) => {
      const resolved = router.resolve(address)
      const target = portalTarget(resolved.path, session.me, resolved.query)
      return target === true ? address : target
    })
    if (stored) commit({ ...stored, seq: stored.seq })
  }

  /** after the session is known: restore the tabs and open or activate the page of the address */
  function sync() {
    const me = session.me
    const key = me ? principalKey(me) : undefined
    if (key && key !== person.value) {
      if (person.value) {
        // another person in the same browser tab: nothing of the former stays
        clear()
        commit(emptyState())
        envs.clear()
        registries.clear()
      }
      person.value = key
      restored = false
    }
    if (person.value) arrive(router.currentRoute.value as RouteLocationNormalized)
  }

  stopFns.push(
    router.beforeEach((to, _from) => {
      // "Back" and "Forward" keep page and dialog while a modal dialog is open: the entry is restored by the router (design D6)
      if (popping && modalDialogOpen()) return false
      if (!person.value || !framedRoute(to)) return true
      if (pending && pending.target === to.fullPath) return true
      if (popping) return true
      ensureRestored()
      const key = tabKey(to)
      const open = tabOfKey(state.value, key)
      if (!open || !namesOnlyKey(to)) return true
      if (open.address === to.fullPath) return true
      // the address names nothing beyond its page: the tab is activated as it is; `from` alone is taken in
      const target = activatedAddress(open.address, to)
      return target === to.fullPath ? true : target
    }),
    router.afterEach((to, _from, failure) => {
      popping = false
      if (failure) {
        pending = undefined
        return
      }
      arrive(to)
    }),
  )
  // the browser's "Back" and "Forward" are never redirected: recognized before the guards run
  const history = router.options.history
  const stopListen = history.listen((_to, _from, information) => {
    if (information.type === 'pop') popping = true
  })
  stopFns.push(stopListen)

  /**
   * A session that loses `entity:read` keeps no page of the work area: every tab whose address the portal replaces becomes that
   * portal page (design D3 of us-175-portal-frame); a tab that the portal page already has in another tab is closed.
   */
  function redirectTabs() {
    let next = state.value
    for (const tab of state.value.tabs) {
      const target = portalTarget(router.resolve(tab.address).path, session.me, router.resolve(tab.address).query)
      if (target === true) continue
      const key = keyOf(target)
      if (key === undefined) continue
      const other = tabOfKey(next, key)
      next = other && other.id !== tab.id ? closeTab(next, tab.id, now(), start()) : becomePage(next, tab.id, { key, address: target })
    }
    commit(next)
  }
  stopFns.push(
    watch(
      () => isPortalSession(session.me),
      (portal) => {
        if (portal && person.value && restored) redirectTabs()
      },
    ),
  )

  // ---- user actions ----

  function activate(id: string) {
    const tab = findTab(state.value, id)
    if (!tab) return
    commit(activateTab(state.value, id, now()))
    if (router.currentRoute.value.fullPath !== tab.address) void router.push(tab.address)
  }

  function activateSide(side: Side) {
    if (state.value.activeSide === side) return
    const id = state.value.active[side]
    const tab = findTab(state.value, id)
    if (!tab) return
    commit({ ...state.value, activeSide: side })
    if (router.currentRoute.value.fullPath !== tab.address) void router.replace(tab.address)
  }

  const dirtyHandles = (id: string) => [...(registries.get(id) ?? [])].filter((handle) => handle.dirty())
  const isDirty = (id: string) => {
    void dirtyTick.value
    return dirtyHandles(id).length > 0
  }

  function nameOf(tab: Tab): string {
    return tab.title || titleOf(tab) || tab.key
  }
  let titleResolver: (key: string) => string | undefined = () => undefined
  function titleOf(tab: Tab): string | undefined {
    const meta = router.resolve(tab.address).meta as { title?: string }
    return meta.title ? titleResolver(meta.title) : undefined
  }

  /**
   * asks about the given tabs and, for a logout or a page without the frame, about the properties panel (US-174, design D7);
   * `stay` and `discard` end the question, `save` saves every page that can and asks again for the rest
   */
  function ask(ids: string[], includePanel = false): Promise<'ok' | 'stay'> {
    const settling = ids.flatMap(dirtyHandles).flatMap((handle) => (handle.settle ? [handle.settle()] : []))
    return settling.length > 0 ? Promise.all(settling).then(() => askNow(ids, includePanel)) : askNow(ids, includePanel)
  }

  function askNow(ids: string[], includePanel: boolean): Promise<'ok' | 'stay'> {
    const entries = ids.filter((id) => findTab(state.value, id)).map((id) => ({ id, tab: nameOf(findTab(state.value, id)!), handles: dirtyHandles(id) })).filter((entry) => entry.handles.length > 0)
    const panel = includePanel && panelInputsHandle()?.dirty() ? panelInputsHandle() : undefined
    if (entries.length === 0 && !panel) return Promise.resolve('ok')
    // one question at a time: a second one is refused, so that the first keeps its answer and no promise stays unsettled
    if (question.value) return Promise.resolve('stay')
    return new Promise((resolve) => {
      question.value = {
        entries: [
          ...entries.map((entry) => ({ tab: entry.tab, names: entry.handles.flatMap((handle) => handle.names()) })),
          ...(panel ? [{ tab: i18n.global.t('mainWindow.properties.panelName'), names: [panel.label()] }] : []),
        ],
        canSave: entries.every((entry) => entry.handles.every((handle) => handle.save !== undefined)),
        answer: (choice) => {
          question.value = undefined
          if (choice === 'stay') return resolve('stay')
          if (choice === 'discard') {
            panel?.discard()
            return resolve('ok')
          }
          void (async () => {
            for (const entry of entries) {
              for (const handle of entry.handles) {
                if (handle.save && !(await handle.save())) return resolve('stay')
              }
            }
            if (panel && !(await panel.save())) return resolve('stay')
            resolve('ok')
          })()
        },
      }
    })
  }

  async function close(id: string): Promise<boolean> {
    const tab = findTab(state.value, id)
    if (!tab || isLastStart(state.value, id, startKey.value)) return false
    if ((await ask([id])) === 'stay') return false
    const wasActive = isActive(id)
    commit(closeTab(state.value, id, now(), start()))
    const next = activeTab(state.value)
    if (wasActive && next && router.currentRoute.value.fullPath !== next.address) await router.replace(next.address)
    return true
  }

  async function closeOthers(id: string) {
    const others = state.value.tabs.filter((tab) => tab.id !== id).map((tab) => tab.id)
    const clean = others.filter((other) => !isDirty(other))
    commit(closeTabs(state.value, new Set(clean), id))
    for (const other of others.filter((entry) => isDirty(entry))) {
      if ((await ask([other])) === 'ok') commit(closeTabs(state.value, new Set([other]), id))
    }
    const next = activeTab(state.value)
    if (next && router.currentRoute.value.fullPath !== next.address) await router.replace(next.address)
  }

  function move(id: string, side: Side, index?: number) {
    commit(moveTab(state.value, id, side, index, now()))
    const next = activeTab(state.value)
    if (next && router.currentRoute.value.fullPath !== next.address) void router.replace(next.address)
  }

  async function confirmLeave(): Promise<boolean> {
    const ids = state.value.tabs.filter((tab) => isDirty(tab.id)).map((tab) => tab.id)
    return (await ask(ids, true)) === 'ok'
  }
  setInputsConfirmer(confirmLeave)
  // while the question of the tabs is open, a click on another object with unsaved inputs of the panel leaves the selection as it is
  setSelectionBlock(() => question.value !== undefined)
  stopFns.push(onLoggedOut(() => forget()))

  function forget() {
    clearTimeout(writeTimer)
    clear()
    restored = false
    person.value = undefined
    envs.clear()
    registries.clear()
    commit(emptyState())
  }

  function dispose() {
    stopFns.forEach((stop) => stop())
    if (typeof window !== 'undefined') window.removeEventListener('pagehide', onPageHide)
    clearTimeout(writeTimer)
    setInputsConfirmer(undefined)
    setSelectionBlock(undefined)
    controllers.delete(router)
  }

  const controller: TabsController = {
    state,
    question,
    startKey,
    person,
    activeId,
    env,
    isActive,
    isDirty,
    titleOf: (tab) => tab.title || titleOf(tab),
    activate,
    activateSide,
    close,
    closeOthers,
    move,
    setRatio: (ratio) => commit(setRatio(state.value, ratio)),
    confirmLeave,
    forget,
    sync,
    dispose,
  }
  Object.defineProperty(controller, 'setTitleResolver', { value: (fn: typeof titleResolver) => (titleResolver = fn) })
  return controller
}

export type TitleResolvable = TabsController & { setTitleResolver: (fn: (key: string) => string | undefined) => void }
export { tabRoute }
