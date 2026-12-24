// The router and the route a page sees inside its tab (US-173, design D2 of us-173-work-area-tabs). `TabPage` provides it with `routerKey`,
// `routeLocationKey` and `routerViewLocationKey`. Injection follows the component tree, so content that
// a modal, popover, menu or `<Teleport>` puts into the body keeps the router of its page.
import { computed, reactive, type Component, type ShallowRef } from 'vue'
import {
  type NavigationFailure,
  type RouteLocationNormalizedLoaded,
  type RouteLocationRaw,
  type RouteLocationResolved,
  type Router,
} from 'vue-router'

/** What a tab router needs from the controller. */
export interface TabHost {
  /** the route of the tab */
  route: ShallowRef<RouteLocationResolved>
  /** a navigation of the page: the controller applies the rules of design D2 */
  navigate: (target: RouteLocationResolved, replace: boolean) => Promise<NavigationFailure | void | undefined>
  /** only the active tab may use the history */
  back: () => void
  forward: () => void
  go: (delta: number) => void
}

const ROUTE_FIELDS = ['fullPath', 'path', 'name', 'params', 'query', 'hash', 'meta', 'matched', 'redirectedFrom', 'href'] as const

/** The reactive route of a tab, shaped like the one `useRoute` returns. */
export function tabRoute(route: ShallowRef<RouteLocationResolved>): RouteLocationNormalizedLoaded {
  const fields: Record<string, unknown> = {}
  for (const field of ROUTE_FIELDS) fields[field] = computed(() => (route.value as unknown as Record<string, unknown>)[field])
  return reactive(fields) as unknown as RouteLocationNormalizedLoaded
}

/** The router of a tab: the application router with the route of the tab, relative locations resolved against it, and its own `push`, `replace` and history calls. */
export function createTabRouter(router: Router, host: TabHost): Router {
  const resolve: Router['resolve'] = ((to: RouteLocationRaw, current?: RouteLocationNormalizedLoaded) =>
    router.resolve(to as never, (current ?? host.route.value) as never)) as Router['resolve']
  const overrides: Record<string | symbol, unknown> = {
    currentRoute: host.route,
    resolve,
    push: (to: RouteLocationRaw) => host.navigate(resolve(to), false),
    replace: (to: RouteLocationRaw) => host.navigate(resolve(to), true),
    back: () => host.back(),
    forward: () => host.forward(),
    go: (delta: number) => host.go(delta),
  }
  return new Proxy(router, {
    get(target, property) {
      if (property in overrides) return overrides[property]
      const value = Reflect.get(target, property) as unknown
      return typeof value === 'function' ? (value as (...args: unknown[]) => unknown).bind(target) : value
    },
  })
}

/** The component and the props of the matched record of a route, as `RouterView` takes them. */
export function pageOf(route: RouteLocationResolved): { component: Component | undefined; props: Record<string, unknown> } {
  const record = route.matched[route.matched.length - 1]
  const component = record?.components?.default as Component | undefined
  const given = record?.props?.default
  const props = given === true ? { ...route.params } : typeof given === 'function' ? (given as (r: unknown) => Record<string, unknown>)(route) : typeof given === 'object' && given !== null ? { ...given } : {}
  return { component, props }
}
