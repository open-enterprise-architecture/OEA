import { createMemoryHistory, createRouter, type Router } from 'vue-router'

/** Test helper: a router with placeholder pages for the routes the pages navigate to. */
export function testRouter(): Router {
  const placeholder = { template: '<div />' }
  return createRouter({
    history: createMemoryHistory(),
    routes: ['/', '/login', '/me', '/me/second-factor', '/me/password', '/catalogs', '/catalogs/:id', '/dashboards', '/dashboards/:id', '/diagrams', '/diagrams/:id', '/portal', '/portal/catalogs/:id', '/portal/dashboards/:id', '/portal/diagrams/:id', '/portal/entities/:id', '/metamodel/:section?/:id?', '/admin/property-visibility', '/admin/override-roles', '/admin/roles', '/admin/approval-requests', '/admin/persons', '/admin/persons/:id', '/admin/audit-log', '/solutions', '/solutions/:id', '/solutions/:id/diff', '/solutions/:id/documentation-conflicts', '/documentation/kept-texts', '/solutions/:solutionId/entities/:id/documentation/:collectionId', '/solutions/:solutionId/deltas/:deltaId/documentation/:collectionId', '/entities/:id/history', '/solutions/:solutionId/deltas/:deltaId/history', '/entities/:id/documentation/:collectionId', '/entities/deleted', '/lineage', '/continuum', '/continuum/analysis', '/continuum/trm', '/continuum/import'].map((path) => ({ path, component: placeholder })),
  })
}
