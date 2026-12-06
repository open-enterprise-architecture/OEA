import { watch } from 'vue'
import { createRouter, createWebHistory } from 'vue-router'
import CatalogPage from '../pages/CatalogPage.vue'
import CatalogsPage from '../pages/CatalogsPage.vue'
import DashboardPage from '../pages/DashboardPage.vue'
import DashboardsPage from '../pages/DashboardsPage.vue'
import DeletedEntitiesPage from '../pages/DeletedEntitiesPage.vue'
import DiagramPage from '../pages/DiagramPage.vue'
import DiagramsPage from '../pages/DiagramsPage.vue'
import DocumentationConflictsPage from '../pages/DocumentationConflictsPage.vue'
import EntityDocumentationPage from '../pages/EntityDocumentationPage.vue'
import EntityHistoryPage from '../pages/EntityHistoryPage.vue'
import ChangePasswordPage from '../pages/ChangePasswordPage.vue'
import LineagePage from '../pages/LineagePage.vue'
import LoginPage from '../pages/LoginPage.vue'
import MetamodelPage from '../pages/MetamodelPage.vue'
import PropertyVisibilityPage from '../pages/PropertyVisibilityPage.vue'
import OverrideRolesPage from '../pages/OverrideRolesPage.vue'
import AuthorizationRolesPage from '../pages/AuthorizationRolesPage.vue'
import ServiceAccountsPage from '../pages/ServiceAccountsPage.vue'
import SolutionDiffPage from '../pages/SolutionDiffPage.vue'
import SolutionPage from '../pages/SolutionPage.vue'
import SolutionsPage from '../pages/SolutionsPage.vue'
import PlateausPage from '../pages/PlateausPage.vue'
import PortalCatalogPage from '../pages/PortalCatalogPage.vue'
import PortalDashboardPage from '../pages/PortalDashboardPage.vue'
import PortalPage from '../pages/PortalPage.vue'
import ProfilePage from '../pages/ProfilePage.vue'
import SecondFactorPage from '../pages/SecondFactorPage.vue'
import SetupPage from '../pages/SetupPage.vue'
import SystemSettingsPage from '../pages/SystemSettingsPage.vue'
import StartPage from '../pages/StartPage.vue'
import { session } from '../session/store'
import { passwordChangeTarget, portalTarget } from './guards'

export const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', name: 'start', component: StartPage },
    { path: '/setup', name: 'setup', component: SetupPage },
    { path: '/login', name: 'login', component: LoginPage },
    { path: '/me', name: 'profile', component: ProfilePage },
    { path: '/me/second-factor', name: 'second-factor', component: SecondFactorPage },
    { path: '/me/password', name: 'change-password', component: ChangePasswordPage },
    { path: '/catalogs', name: 'catalogs', component: CatalogsPage },
    { path: '/catalogs/:id', name: 'catalog', component: CatalogPage, props: true },
    // dashboards with their widgets (SCR-056, SCR-024, us-055-dashboards)
    { path: '/dashboards', name: 'dashboards', component: DashboardsPage },
    { path: '/dashboards/:id', name: 'dashboard', component: DashboardPage, props: true },
    // diagrams as objects (SCR-067, us-074-diagrams); the canvas follows with SCR-021
    { path: '/diagrams', name: 'diagrams', component: DiagramsPage },
    { path: '/diagrams/:id', name: 'diagram', component: DiagramPage, props: true },
    // the web portal for readers with portal:read (SCR-050, s9-portal-catalogs)
    { path: '/portal', name: 'portal', component: PortalPage },
    { path: '/portal/catalogs/:id', name: 'portal-catalog', component: PortalCatalogPage, props: true },
    // a dashboard read-only (SCR-053, us-061-portal-dashboards)
    { path: '/portal/dashboards/:id', name: 'portal-dashboard', component: PortalDashboardPage, props: true },
    // one record, so that switching sections and metatypes keeps the page (design D3 of scr-030)
    { path: '/metamodel/:section?/:id?', name: 'metamodel', component: MetamodelPage, props: true },
    { path: '/admin/property-visibility', name: 'property-visibility', component: PropertyVisibilityPage },
    { path: '/admin/override-roles', name: 'override-roles', component: OverrideRolesPage },
    { path: '/admin/roles', name: 'authorization-roles', component: AuthorizationRolesPage },
    { path: '/admin/service-accounts', name: 'service-accounts', component: ServiceAccountsPage },
    // the system settings with the section "Diagram rendering" (SCR-038, us-078-plantuml-drawio)
    { path: '/admin/settings', name: 'system-settings', component: SystemSettingsPage },
    // the plateaus of plateau mode (SCR-065, us-084-plateaus)
    { path: '/plateaus', name: 'plateaus', component: PlateausPage },
    { path: '/solutions', name: 'solutions', component: SolutionsPage },
    { path: '/solutions/:id', name: 'solution', component: SolutionPage, props: true },
    // the comparison of current and target state of a solution (SCR-062, us-043-diff-view)
    { path: '/solutions/:id/diff', name: 'solution-diff', component: SolutionDiffPage, props: true },
    // the change history of an entity, opened from a catalog row (SCR-026, us-098-entity-history)
    { path: '/entities/:id/history', name: 'entity-history', component: EntityHistoryPage, props: true },
    // the documentation of an entity in one document collection (SCR-069, us-071-entity-documentation)
    { path: '/entities/:id/documentation/:collectionId', name: 'entity-documentation', component: EntityDocumentationPage, props: true },
    // the same page in the state of a solution (SCR-069, us-071-solution-documentation)
    {
      path: '/solutions/:solutionId/entities/:id/documentation/:collectionId',
      name: 'solution-entity-documentation',
      component: EntityDocumentationPage,
      props: true,
    },
    {
      path: '/solutions/:solutionId/deltas/:deltaId/documentation/:collectionId',
      name: 'solution-delta-documentation',
      component: EntityDocumentationPage,
      props: true,
    },
    // a solution document by its ID, for a document without a subject in the baseline (SCR-069, us-071-plateau-documentation)
    {
      path: '/solutions/:solutionId/documents/:documentId',
      name: 'solution-document',
      component: EntityDocumentationPage,
      props: true,
    },
    // the merge window for the documentation conflicts of a go-live (SCR-070, us-071-solution-documentation)
    { path: '/solutions/:id/documentation-conflicts', name: 'documentation-conflicts', component: DocumentationConflictsPage, props: true },
    // the data lineage of a data object or a system (SCR-023, us-066-lineage-view)
    { path: '/lineage', name: 'lineage', component: LineagePage },
    // the deleted entities with their restore (SCR-068, s17-deleted-entities)
    { path: '/entities/deleted', name: 'deleted-entities', component: DeletedEntitiesPage },
  ],
})

// A session created with a temporary password only leads to the password change (REQ-173 AC2)
router.beforeEach((to) => passwordChangeTarget(to.path, session.me))

// A reader without entity:read uses the portal (design D7 of s9-portal-catalogs); the session may
// load after the first navigation, so the redirect also follows the session
router.beforeEach((to) => portalTarget(to.path, session.me))
watch(
  () => session.me,
  (me) => {
    const target = portalTarget(router.currentRoute.value.path, me)
    if (target !== true) {
      void router.replace(target)
    }
  },
)
