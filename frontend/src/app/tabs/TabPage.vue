<script setup lang="ts">
import { computed, provide, toRef, type ShallowRef } from 'vue'
import { routeLocationKey, routerKey, routerViewLocationKey, type RouteLocationNormalizedLoaded } from 'vue-router'
import { PAGE_ACTIVE, PAGE_IN_VIEW, TAB_CONTEXT } from '../../shared/workspace/tabContext'
import { pageOf, tabRoute } from './tabRouter'
import type { TabEnv } from './tabController'
import type { Tab } from './tabs'

// One page of the work area in its tab (US-173, design D1 and D2 of us-173-work-area-tabs): it resolves the component and props of
// the matched record, gives the page the route and router of the tab, and hides it without unmounting it while it is not in view.
// `display: none` would lose the measures of a canvas, so the page keeps its size and gets `visibility`, `content-visibility` and
// `inert` instead; the nodes of the canvas set `visibility` themselves, hence both. The browser keeps the scroll position.
const props = defineProps<{ tab: Tab; env: TabEnv; inView: boolean; active: boolean; labelledBy: string; column: number }>()

const route = tabRoute(props.env.route)
provide(routerKey, props.env.router)
provide(routeLocationKey, route)
provide(routerViewLocationKey, props.env.route as unknown as ShallowRef<RouteLocationNormalizedLoaded>)
provide(TAB_CONTEXT, props.env.context)
provide(PAGE_IN_VIEW, toRef(props, 'inView'))
provide(PAGE_ACTIVE, toRef(props, 'active'))

const page = computed(() => pageOf(props.env.route.value))
// another page of the tab (a `replace`) or another section of the continuum mounts the page anew; a change within the route keeps it
const pageKey = computed(() => `${props.tab.key}|${String(props.env.route.value.matched[props.env.route.value.matched.length - 1]?.name ?? '')}`)
</script>

<template>
  <div
    :id="`tabpanel-${tab.id}`"
    role="tabpanel"
    tabindex="-1"
    :aria-labelledby="labelledBy"
    :inert="inView ? undefined : true"
    :aria-hidden="inView ? undefined : 'true'"
    :data-testid="`tab-page-${tab.id}`"
    data-tab-page
    :data-in-view="inView ? 'true' : 'false'"
    class="@container col-start-1 row-start-2 min-h-0 min-w-0 overflow-y-auto outline-none"
    :class="inView ? '' : 'invisible'"
    :style="{ gridColumn: column, contentVisibility: inView ? 'visible' : 'hidden' }"
  >
    <component :is="page.component" v-if="page.component" :key="pageKey" v-bind="page.props" />
  </div>
</template>
