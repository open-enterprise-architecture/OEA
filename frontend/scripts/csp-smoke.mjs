// Browser smoke test of the built web portal under its content security policy (spec
// platform/portal-delivery "Portal runs under the policy"; design D6 of s9-portal-catalogs).
// Serves dist/ through `vite preview` with the policy the backend sends (read from the backend's
// resource, so the two cannot drift), answers the API with canned responses for a portal reader,
// opens the login, the portal, a shared catalog and the entity view in Chromium and fails on any policy violation. It also opens the
// documentation of an entity (SCR-069; us-071-entity-documentation) with a Mermaid block and an embedded OEA diagram,
// which runs Mermaid under the policy: no `eval`, no inline script, the SVG styled by `style-src`, and with a Draw.io block
// (us-078-plantuml-drawio), whose preview runs in a sandboxed frame of the viewer page under the viewer policy the backend
// sends for `/drawio-viewer/**` (SecurityConfiguration, PortalContentSecurityPolicy). The portal policy is the base policy
// plus `frame-src`, as the backend appends it with and without a Draw.io origin.
// Usage: npm run build && npm run test:csp
import { readFileSync } from 'node:fs'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'
import { chromium } from 'playwright'
import { preview } from 'vite'

const frontend = join(dirname(fileURLToPath(import.meta.url)), '..')
const basePolicy = readFileSync(join(frontend, '../backend/src/main/resources/portal/content-security-policy.txt'), 'utf8').trim()
// the portal policy of the backend: the base policy plus the frame sources, with the stored Draw.io origin if there is one
const portalPolicy = (drawioOrigin) => `${basePolicy}; frame-src 'self'${drawioOrigin ? ` ${drawioOrigin}` : ''}`
// the viewer page: scripts, styles and images only from the origin of the instance, framed only by it
const viewerPolicy = (origin) =>
  `default-src 'none'; script-src ${origin}; style-src ${origin} 'unsafe-inline'; img-src ${origin} data:; base-uri 'none'; form-action 'none'; frame-ancestors ${origin}`
let drawioOrigin = null
const catalogId = 'c0000000-0000-4000-8000-000000000001'

const me = {
  principal: { principalType: 'person', id: 9, displayName: 'Petra' },
  mfaSatisfied: true,
  roles: [],
  permissions: [{ permission: 'portal:read', grantedBy: [] }],
  csrfToken: 'csrf-smoke',
}
// a reader of the repository for the documentation page
const reader = { ...me, permissions: [{ permission: 'portal:read', grantedBy: [] }, { permission: 'entity:read', grantedBy: [] }] }
const collectionId = 'e1000000-0000-4000-8000-000000000001'
const chapterId = 'f1000000-0000-4000-8000-000000000001'
const diagramId = 'a1000000-0000-4000-8000-000000000001'
const drawioModel =
  '<mxGraphModel><root><mxCell id="0"/><mxCell id="1" parent="0"/>' +
  '<mxCell id="a" value="&lt;b&gt;Alice&lt;/b&gt;" style="html=1" vertex="1" parent="1"><mxGeometry x="20" y="20" width="80" height="40" as="geometry"/></mxCell>' +
  '<mxCell id="b" value="Bob" style="html=1" vertex="1" parent="1"><mxGeometry x="200" y="20" width="80" height="40" as="geometry"/></mxCell>' +
  '<mxCell id="e" edge="1" source="a" target="b" parent="1"><mxGeometry relative="1" as="geometry"/></mxCell></root></mxGraphModel>'
const chapterText = ['The CRM exchanges data with the ERP.', '', '```mermaid', 'graph LR', '  CRM --> ERP', '  ERP --> DWH', '```', '', '```oea-diagram', diagramId, '```', '', '```drawio', drawioModel, '```'].join('\n')
const diagram = {
  id: diagramId,
  name: 'CRM Context',
  description: null,
  viewpoint: { id: 'b1000000-0000-4000-8000-000000000001', name: 'Landscape', notation: 'generic' },
  version: 1,
  createdBy: { principalType: 'person', id: 7, displayName: 'Anna' },
  createdAt: '2026-11-19T09:00:00Z',
  updatedAt: '2026-11-19T09:00:00Z',
}
const documentation = {
  entityId: 1,
  collectionId,
  collectionName: 'Arc42 Architecture',
  version: 1,
  readOnly: false,
  readOnlyReason: null,
  progress: { written: 1, total: 1 },
  chapters: [{ id: chapterId, parentId: null, position: 0, title: 'Context and Scope', alias: null, written: true, version: 1, templateId: null, prompt: null }],
  availableTemplates: [],
}
const entityDetails = {
  id: 1, name: 'CRM', description: '', metatype: { id: '5a000000-0000-4000-8000-000000000001', name: 'Application Component', abbreviation: 'AC' },
  connection: false, version: 1, changedAt: '2026-11-19T09:00:00Z', properties: [], missingMandatory: [], deleted: false, deletedAt: null, source: null, target: null, connectionCounts: [], diagramCount: 1,
}
const diagramView = {
  diagram,
  viewpoint: { id: diagram.viewpoint.id, name: 'Landscape', description: null, notation: 'generic', viewpointType: 'user-defined', sourcePackage: null, mappings: [], sizes: [], effectiveMappings: [], allowedMetatypes: [], allowedRelations: [], diagramCount: 1, version: 1, createdAt: '2026-11-19T09:00:00Z', createdBy: { id: 7, name: 'Anna' } },
  shapes: [], edges: [], hierarchyLines: [], askNewParent: false, conflictCount: 0,
}
// the history and the lineage of the entity in the portal (SCR-051, us-071-portal-entity-lineage-history)
const kurt = { id: 22, name: 'Kurt' }
const historyVersions = [
  { version: 2, changedAt: '2026-11-19T10:00:00Z', changedBy: kurt, changes: [{ field: 'description', label: 'Description', isSystemField: true, restricted: false }], restoredFromVersion: 1, reason: 'Back to the start', restoredFields: null },
  { version: 1, changedAt: '2026-11-19T09:00:00Z', changedBy: kurt, changes: [], restoredFromVersion: null, reason: null, restoredFields: null },
]
const portalHistory = {
  entityId: 1, entityName: 'CRM', openIssues: [], currentVersion: 2, created: { changedAt: '2026-11-19T09:00:00Z', changedBy: kurt }, actors: [kurt],
  versions: historyVersions, page: { page: 0, pageSize: 50, totalElements: 2, totalPages: 1 }, nextCursor: null,
}
const portalDiff = { entityId: 1, from: 1, to: 2, changes: [{ field: 'description', label: 'Description', isSystemField: true, dataType: 'system', oldValue: null, newValue: 'Core CRM', redacted: false }] }
const lineageNode = (id, name, depth) => ({ id, name, metatypeId: entityDetails.metatype.id, roles: depth === 0 ? ['origin'] : ['sink'], depth, impact: false })
const portalLineage = {
  start: { id: 1, name: 'CRM', metatypeId: entityDetails.metatype.id },
  direction: 'both', cycleDetected: false, truncated: false,
  nodes: [lineageNode(2, 'ERP', 1)],
  edges: [{ id: 9, kind: 'data-flow', metatypeId: entityDetails.metatype.id, sourceId: 1, targetId: 2, carriedBy: [], carriedByTruncated: false, transformationRestricted: false }],
  paths: [[1, 2]],
}
const catalogs = [
  {
    id: catalogId,
    name: 'Application Inventory',
    primaryMetatypeId: '5a000000-0000-4000-8000-000000000001',
    primaryMetatypeName: 'Application Component',
    scope: 'instance',
    createdBy: { principalType: 'person', id: 7, displayName: 'Kurt' },
    createdAt: '2026-10-19T10:00:00Z',
  },
]
const query = {
  columns: [
    { key: 'name', label: 'Name', sortable: true, filterType: 'text' },
    { key: 'status', label: 'Status', sortable: true, filterType: 'enum', enumValues: ['active', 'planned'] },
  ],
  rows: [
    { entityId: 1, values: { name: 'CRM System', status: 'active' }, joinResults: {} },
    { entityId: 2, values: { name: 'ERP', status: 'planned' }, joinResults: {} },
  ],
  joins: [],
  page: { page: 0, pageSize: 50, totalElements: 2, totalPages: 1 },
  sort: null,
}

/** The canned answer of an API path; everything else is a 404 problem. */
function answer(path) {
  if (path === '/api/v1/me') return { body: currentMe }
  if (path === '/api/v1/entities/1/details') return { body: entityDetails }
  if (path === `/api/v1/entities/1/documentation/${collectionId}`) return { body: documentation }
  if (path === `/api/v1/entities/1/documentation/${collectionId}/chapters/${chapterId}`) {
    return { body: { ...documentation.chapters[0], documentVersion: 1, content: chapterText } }
  }
  if (path === '/api/v1/rendering/capabilities') return { body: { plantuml: false, drawioEditorUrl: drawioOrigin, drawioEntitySearch: false } }
  // the documentation in the portal (SCR-051, us-071-portal-entity-documentation): the same document through the portal operations
  if (path === '/api/v1/portal/entities/1/documentation') {
    return { body: { entityId: 1, documents: [{ collectionId, collectionName: documentation.collectionName, progress: documentation.progress, readOnly: false, readOnlyReason: null }], offered: [] } }
  }
  if (path === `/api/v1/portal/entities/1/documentation/${collectionId}`) return { body: { ...documentation, readOnly: false, revisedIn: [] } }
  if (path === `/api/v1/portal/entities/1/documentation/${collectionId}/chapters/${chapterId}`) {
    return { body: { ...documentation.chapters[0], documentVersion: 1, content: chapterText } }
  }
  if (path === `/api/v1/portal/diagrams/${diagramId}`) return { body: diagramView }
  if (path === `/api/v1/diagrams/${diagramId}`) return { body: diagram }
  if (path === `/api/v1/views/diagrams/${diagramId}`) return { body: diagramView }
  // the portal view of an entity (SCR-051, us-071-portal-entity-view): one connection group with one connection
  if (path === '/api/v1/portal/entities/1') {
    const flow = { id: 7, name: 'Data Flow' }
    return { body: { ...entityDetails, connectionCounts: [{ metatype: { ...entityDetails.metatype, ...flow }, direction: 'outgoing', count: 1 }] } }
  }
  if (path === '/api/v1/portal/entities/1/connections') {
    const other = { id: 2, name: 'ERP', metatype: entityDetails.metatype, connection: false, lifecycle: 'active' }
    return { body: { items: [{ id: 9, name: 'CRM to ERP', version: 1, metatype: entityDetails.metatype, lifecycle: 'active', otherEnd: other }], page: { page: 0, pageSize: 50, totalElements: 1, totalPages: 1 }, nextCursor: null } }
  }
  if (path === '/api/v1/portal/entities/1/history') return { body: portalHistory }
  if (path === '/api/v1/portal/entities/1/diff') return { body: portalDiff }
  if (path === '/api/v1/portal/entities/1/lineage') return { body: portalLineage }
  if (path === '/api/v1/portal/catalogs') return { body: catalogs }
  if (path.startsWith(`/api/v1/portal/catalogs/${catalogId}/query`)) return { body: query }
  return { status: 404, body: { type: 'about:blank', title: 'Not found', status: 404 }, contentType: 'application/problem+json' }
}

let currentMe = me

// the policy of every response, as the backend sends it: the viewer page its own policy and SAMEORIGIN, the rest the portal policy
const server = await preview({
  root: frontend,
  logLevel: 'warn',
  preview: { port: 0, strictPort: false, host: '127.0.0.1' },
  plugins: [
    {
      name: 'oea-csp-smoke',
      configurePreviewServer(preview) {
        preview.middlewares.use((request, response, next) => {
          const viewer = (request.url ?? '').startsWith('/drawio-viewer/')
          response.setHeader('Content-Security-Policy', viewer ? viewerPolicy(`http://${request.headers.host}`) : portalPolicy(drawioOrigin))
          response.setHeader('X-Frame-Options', viewer ? 'SAMEORIGIN' : 'DENY')
          next()
        })
      },
    },
  ],
})
const base = server.resolvedUrls.local[0].replace(/\/$/, '')
const browser = await chromium.launch()
const violations = []
try {
  const page = await browser.newPage()
  await page.addInitScript(() => {
    document.addEventListener('securitypolicyviolation', (event) => {
      console.error(`CSP violation: ${event.violatedDirective} ${event.blockedURI} ${event.sourceFile}:${event.lineNumber}`)
    })
  })
  page.on('console', (message) => {
    if (/Content Security Policy|CSP violation/i.test(message.text())) violations.push(`${page.url()}: ${message.text()}`)
  })
  page.on('pageerror', (error) => violations.push(`${page.url()}: page error ${error.message}`))
  await page.route('**/api/**', (route) => {
    const { status = 200, body, contentType = 'application/json' } = answer(new URL(route.request().url()).pathname)
    return route.fulfill({ status, contentType, body: JSON.stringify(body) })
  })
  for (const [path, text] of [['/login', null], ['/portal', 'Application Inventory'], [`/portal/catalogs/${catalogId}`, 'CRM System'], ['/portal/entities/1', 'CRM'], ['/portal/entities/1?tab=connections', 'CRM to ERP']]) {
    const response = await page.goto(base + path)
    if (response?.headers()['content-security-policy'] !== portalPolicy(null)) {
      violations.push(`${path}: the preview did not send the portal policy`)
    }
    await page.waitForLoadState('networkidle')
    if (text) await page.getByText(text).first().waitFor({ timeout: 10_000 })
    console.log(`✓ ${path}`)
  }
  // the presence of an object (US-168, design D8): the portal opens its WebSocket on its own host under `connect-src 'self'`;
  // the stub answers the handshake with a participant, whose avatar must show, and a violation would be recorded above
  const presence = []
  await page.routeWebSocket('**/api/v1/entities/1/presence', (ws) => {
    presence.push(ws.url())
    ws.send(JSON.stringify({ type: 'welcome', self: { participantId: 'a0000000-0000-4000-8000-000000000001', personId: 9, displayName: 'Petra', colour: 0, focus: null }, participants: [{ participantId: 'a0000000-0000-4000-8000-000000000002', personId: 7, displayName: 'Anna Meier', colour: 1, focus: null }] }))
  })
  await page.goto(base + '/portal/entities/1')
  await page.getByTestId('presence-person:7').waitFor({ timeout: 10_000 })
  if (presence.length === 0) violations.push('/portal/entities/1: the presence did not open its WebSocket')
  console.log('✓ /portal/entities/1 (presence over the WebSocket of the own host)')
  // the tabs "History" (with the diff of an expanded version) and "Lineage" (the graph) of the portal view
  await page.goto(base + '/portal/entities/1?tab=history')
  await page.waitForLoadState('networkidle')
  await page.getByTestId('history-restored-from-2').waitFor({ timeout: 10_000 })
  await page.getByTestId('history-toggle-2').click()
  await page.getByTestId('history-diff-description').waitFor({ timeout: 10_000 })
  console.log('✓ /portal/entities/1?tab=history (with the diff of a version)')
  await page.goto(base + '/portal/entities/1?tab=lineage')
  await page.waitForLoadState('networkidle')
  await page.getByTestId('lineage-graph').waitFor({ timeout: 10_000 })
  await page.getByTestId('lineage-node-2').waitFor({ timeout: 10_000 })
  console.log('✓ /portal/entities/1?tab=lineage (with the graph)')
  // the tab "Documentation" of the portal view: Mermaid, the Draw.io preview and the embedded OEA diagram (read through the portal) under the policy
  const portalDocumentation = '/portal/entities/1?tab=documentation'
  await page.goto(base + portalDocumentation)
  await page.waitForLoadState('networkidle')
  await page.locator('[data-testid="mermaid-svg"] svg').first().waitFor({ timeout: 20_000 })
  await page.getByTestId('oea-diagram-name').waitFor({ timeout: 10_000 })
  await page.getByTestId('drawio-preview').waitFor({ timeout: 10_000 })
  if (await page.locator('[data-testid="mermaid-error"]').count() > 0) {
    violations.push(`${portalDocumentation}: Mermaid did not render under the policy`)
  }
  console.log(`✓ ${portalDocumentation} (with Mermaid, the Draw.io preview and an OEA diagram)`)
  // the documentation of an entity: Mermaid is loaded lazily and draws its SVG, the OEA diagram is embedded read-only
  currentMe = reader
  // the portal pages stay open in tabs of the work area (US-175): without them only the page under test is in the document. The
  // application stores its tabs when a page is left, so they are cleared once before the next page starts
  await page.addInitScript(() => {
    if (window !== window.top || sessionStorage.getItem('csp-smoke-reader')) return
    sessionStorage.clear()
    sessionStorage.setItem('csp-smoke-reader', 'true')
  })
  const documentationPath = `/entities/1/documentation/${collectionId}`
  await page.goto(base + documentationPath)
  await page.waitForLoadState('networkidle')
  await page.locator('[data-testid="mermaid-svg"] svg').first().waitFor({ timeout: 20_000 })
  await page.getByTestId('oea-diagram-name').waitFor({ timeout: 10_000 })
  if (await page.locator('[data-testid="mermaid-error"]').count() > 0) {
    violations.push(`${documentationPath}: Mermaid did not render under the policy: ${await page.locator('[data-testid="mermaid-error"]').first().innerText()}`)
  }
  // the Draw.io preview: the viewer page runs in a sandboxed frame under its own policy and draws the two shapes
  await page.getByTestId('drawio-preview').waitFor({ timeout: 10_000 })
  const viewerFrame = page.frames().find((frame) => frame.url().endsWith('/drawio-viewer/index.html'))
  if (!viewerFrame) {
    violations.push(`${documentationPath}: the Draw.io viewer frame was not loaded`)
  } else {
    await viewerFrame.locator('svg rect').first().waitFor({ timeout: 10_000 })
    const shapes = await viewerFrame.locator('svg rect').count()
    if (shapes !== 2) violations.push(`${documentationPath}: the Draw.io preview drew ${shapes} shapes instead of 2`)
    if (!(await viewerFrame.content()).includes('Alice')) violations.push(`${documentationPath}: the Draw.io label is missing`)
  }
  console.log(`✓ ${documentationPath} (with the Draw.io preview)`)
  // with a Draw.io origin stored, the policy of the portal frames it in addition: the page loads under the longer policy as well
  drawioOrigin = 'https://drawio.example.org'
  const withEditor = await page.goto(base + documentationPath)
  if (withEditor?.headers()['content-security-policy'] !== portalPolicy(drawioOrigin)) {
    violations.push(`${documentationPath}: the preview did not send the policy with the Draw.io origin`)
  }
  await page.waitForLoadState('networkidle')
  await page.getByTestId('drawio-preview').waitFor({ timeout: 10_000 })
  console.log(`✓ ${documentationPath} (policy with the Draw.io origin)`)
} finally {
  await browser.close()
  await server.close()
}
if (violations.length > 0) {
  console.error('✗ content security policy violations:')
  for (const violation of violations) console.error(`  ${violation}`)
  process.exit(1)
}
console.log('✓ the built portal runs under its content security policy')
