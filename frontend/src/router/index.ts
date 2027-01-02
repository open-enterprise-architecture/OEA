import { watch } from 'vue'
import { createRouter, createWebHistory, type RouteRecordRaw } from 'vue-router'
import CatalogPage from '../features/catalog/pages/CatalogPage.vue'
import CatalogsPage from '../features/catalog/pages/CatalogsPage.vue'
import DashboardPage from '../features/dashboard/pages/DashboardPage.vue'
import DashboardsPage from '../features/dashboard/pages/DashboardsPage.vue'
import DeletedEntitiesPage from '../features/entity/pages/DeletedEntitiesPage.vue'
import DiagramPage from '../features/diagram/pages/DiagramPage.vue'
import DiagramsPage from '../features/diagram/pages/DiagramsPage.vue'
import DocumentationConflictsPage from '../features/documentation/pages/DocumentationConflictsPage.vue'
import KeptTextsPage from '../features/documentation/pages/KeptTextsPage.vue'
import EntityDocumentationPage from '../features/documentation/pages/EntityDocumentationPage.vue'
import ProposedEntityHistoryPage from '../features/entity/pages/ProposedEntityHistoryPage.vue'
import EntityHistoryPage from '../features/entity/pages/EntityHistoryPage.vue'
import ContinuumAnalysisPage from '../features/continuum/pages/ContinuumAnalysisPage.vue'
import ContinuumLibraryPage from '../features/continuum/pages/ContinuumLibraryPage.vue'
import ContinuumImportPage from '../features/continuum/pages/ContinuumImportPage.vue'
import TrmPage from '../features/continuum/pages/TrmPage.vue'
import ChangePasswordPage from '../features/identity/pages/ChangePasswordPage.vue'
import LineagePage from '../features/lineage/pages/LineagePage.vue'
import LoginPage from '../features/identity/pages/LoginPage.vue'
import MetamodelPage from '../features/metamodel/pages/MetamodelPage.vue'
import PropertyVisibilityPage from '../features/access/pages/PropertyVisibilityPage.vue'
import OverrideRolesPage from '../features/access/pages/OverrideRolesPage.vue'
import ApprovalRequestsPage from '../features/access/pages/ApprovalRequestsPage.vue'
import AuthorizationRolesPage from '../features/access/pages/AuthorizationRolesPage.vue'
import PersonPage from '../features/access/pages/PersonPage.vue'
import PersonsPage from '../features/access/pages/PersonsPage.vue'
import ServiceAccountsPage from '../features/access/pages/ServiceAccountsPage.vue'
import AuditLogPage from '../features/audit/pages/AuditLogPage.vue'
import SolutionDiffPage from '../features/solution/pages/SolutionDiffPage.vue'
import SolutionPage from '../features/solution/pages/SolutionPage.vue'
import SolutionsPage from '../features/solution/pages/SolutionsPage.vue'
import PlateausPage from '../features/solution/pages/PlateausPage.vue'
import PortalCatalogPage from '../features/portal/pages/PortalCatalogPage.vue'
import PortalEntityPage from '../features/portal/pages/PortalEntityPage.vue'
import PortalDashboardPage from '../features/portal/pages/PortalDashboardPage.vue'
import PortalDiagramPage from '../features/portal/pages/PortalDiagramPage.vue'
import PortalPage from '../features/portal/pages/PortalPage.vue'
import ProfilePage from '../features/identity/pages/ProfilePage.vue'
import SecondFactorPage from '../features/identity/pages/SecondFactorPage.vue'
import SetupPage from '../features/identity/pages/SetupPage.vue'
import SystemSettingsPage from '../features/system/pages/SystemSettingsPage.vue'
import StartPage from '../features/system/pages/StartPage.vue'
import { session } from '../shared/state/session'
import { passwordChangeTarget, portalTarget } from './guards'

// `meta.title`: the key of the translation that names the tab of a page until the page knows its own name (US-173, design D3 of
// us-173-work-area-tabs). Every object has its own tab, so no route remounts its page for another object any more.
export const ROUTE_TITLES: Record<string, string> = {
  'start': 'tabs.route.start',
  'setup': 'tabs.route.setup',
  'login': 'tabs.route.login',
  'profile': 'tabs.route.profile',
  'second-factor': 'tabs.route.secondFactor',
  'change-password': 'tabs.route.changePassword',
  'catalogs': 'catalogs.title',
  'catalog': 'tabs.route.catalog',
  'dashboards': 'dashboards.title',
  'dashboard': 'tabs.route.dashboard',
  'diagrams': 'diagrams.title',
  'diagram': 'tabs.route.diagram',
  'portal': 'portal.title',
  'portal-catalog': 'tabs.route.portalCatalog',
  'portal-dashboard': 'tabs.route.portalDashboard',
  'portal-diagram': 'tabs.route.portalDiagram',
  'portal-entity': 'tabs.route.portalEntity',
  'metamodel': 'metamodel.title',
  'property-visibility': 'visibility.title',
  'override-roles': 'override.title',
  'authorization-roles': 'roles.title',
  'approval-requests': 'approvals.title',
  'persons': 'persons.title',
  'person': 'person.title',
  'service-accounts': 'serviceAccounts.title',
  'audit-log': 'auditLog.title',
  'system-settings': 'systemSettings.title',
  'plateaus': 'plateaus.title',
  'solutions': 'solutions.title',
  'solution': 'tabs.route.solution',
  'solution-diff': 'tabs.route.solutionDiff',
  'entity-history': 'tabs.route.entityHistory',
  'delta-history': 'tabs.route.deltaHistory',
  'entity-documentation': 'tabs.route.entityDocumentation',
  'solution-entity-documentation': 'tabs.route.entityDocumentation',
  'solution-delta-documentation': 'tabs.route.entityDocumentation',
  'solution-document': 'tabs.route.entityDocumentation',
  'documentation-conflicts': 'tabs.route.documentationConflicts',
  'kept-texts': 'tabs.route.keptTexts',
  'lineage': 'lineage.title',
  'continuum': 'continuum.title',
  'continuum-analysis': 'tabs.route.continuumAnalysis',
  'continuum-trm': 'tabs.route.continuumTrm',
  'continuum-import': 'tabs.route.continuumImport',
  'deleted-entities': 'deletedEntities.title',
}

export const router = createRouter({
  history: createWebHistory(),
  routes: ([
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
    // a diagram read-only (SCR-052, us-187-portal-diagrams)
    { path: '/portal/diagrams/:id', name: 'portal-diagram', component: PortalDiagramPage, props: true },
    // one entity read-only (SCR-051, us-071-portal-entity-view)
    { path: '/portal/entities/:id', name: 'portal-entity', component: PortalEntityPage, props: true },
    // one record, so that switching sections and metatypes keeps the page (design D3 of scr-030)
    { path: '/metamodel/:section?/:id?', name: 'metamodel', component: MetamodelPage, props: true },
    { path: '/admin/property-visibility', name: 'property-visibility', component: PropertyVisibilityPage },
    { path: '/admin/override-roles', name: 'override-roles', component: OverrideRolesPage },
    { path: '/admin/roles', name: 'authorization-roles', component: AuthorizationRolesPage },
    { path: '/admin/approval-requests', name: 'approval-requests', component: ApprovalRequestsPage },
    // the accounts of people and the export of personal data (SCR-075, us-185-export-personal-data)
    { path: '/admin/persons', name: 'persons', component: PersonsPage },
    // one person with status, identities, password, second factors and element (SCR-076, us-191-administer-persons)
    { path: '/admin/persons/:id', name: 'person', component: PersonPage, props: true },
    { path: '/admin/service-accounts', name: 'service-accounts', component: ServiceAccountsPage },
    // the audit log for readers with audit:read, in the client and in the portal (SCR-074, us-182-read-audit-log)
    { path: '/admin/audit-log', name: 'audit-log', component: AuditLogPage },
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
    // the history of an entity that a solution proposes: one entry, its current content (SCR-026, us-170-main-window)
    { path: '/solutions/:solutionId/deltas/:deltaId/history', name: 'delta-history', component: ProposedEntityHistoryPage, props: true },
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
    // the texts written offline that were not applied (SCR-073, us-179-offline-document-text)
    { path: '/documentation/kept-texts', name: 'kept-texts', component: KeptTextsPage },
    // the data lineage of a data object or a system (SCR-023, us-066-lineage-view)
    { path: '/lineage', name: 'lineage', component: LineagePage },
    // the library of the Enterprise Continuum: ABB and SBB by continuum level (SCR-034, us-107-continuum-building-blocks)
    { path: '/continuum', name: 'continuum', component: ContinuumLibraryPage },
    // the conformance analysis of the Enterprise Continuum: ABB coverage and standards drift (SCR-036, us-118-abb-coverage); not in the portal
    { path: '/continuum/analysis', name: 'continuum-analysis', component: ContinuumAnalysisPage },
    // the Technical Reference Model: the tree of the TRM categories with their standards (SCR-033, us-115-trm-categories); not in the portal
    { path: '/continuum/trm', name: 'continuum-trm', component: TrmPage },
    // import of content packages: the shipped TRM and uploaded files (SCR-035, us-112-continuum-content-import)
    { path: '/continuum/import', name: 'continuum-import', component: ContinuumImportPage },
    // the deleted entities with their restore (SCR-068, s17-deleted-entities)
    { path: '/entities/deleted', name: 'deleted-entities', component: DeletedEntitiesPage },
  ] as RouteRecordRaw[]).map((route) => ({ ...route, meta: { ...route.meta, title: ROUTE_TITLES[route.name as string] } })),
})

// A session created with a temporary password only leads to the password change (REQ-173 AC2)
router.beforeEach((to) => passwordChangeTarget(to.path, session.me))

// A reader without entity:read uses the portal (design D7 of s9-portal-catalogs); the session may
// load after the first navigation, so the redirect also follows the session
router.beforeEach((to) => portalTarget(to.path, session.me, to.query))
watch(
  () => session.me,
  (me) => {
    const target = portalTarget(router.currentRoute.value.path, me, router.currentRoute.value.query)
    if (target !== true) {
      void router.replace(target)
    }
  },
)
