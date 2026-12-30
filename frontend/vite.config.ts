/// <reference types="vitest/config" />
import { fileURLToPath } from 'node:url'
import ui from '@nuxt/ui/vite'
import { storybookTest } from '@storybook/addon-vitest/vitest-plugin'
import vue from '@vitejs/plugin-vue'
import { playwright } from '@vitest/browser-playwright'
import { existsSync, readFileSync } from 'node:fs'
import { createServer } from 'node:http'
import type { AddressInfo } from 'node:net'
import { build, defineConfig, type Plugin } from 'vite'
import { checkBundledIcons } from './bundled-icons.ts'
import { thirdPartyLicenses } from './third-party-licenses.ts'

const VIEWER_SCRIPT = '.viewer-build/viewer.js'

/**
 * The Draw.io viewer script (design D5 of us-078-plantuml-drawio): the build copies the script of `vite.viewer.config.ts`
 * into `drawio-viewer/`; the dev server and Storybook build it once in memory and serve it from the same path.
 */
function drawioViewer(): Plugin {
  let built: Promise<string> | undefined
  return {
    name: 'oea-drawio-viewer',
    configureServer(server) {
      server.middlewares.use('/drawio-viewer/viewer.js', (_request, response) => {
        built ??= build({ configFile: 'vite.viewer.config.ts', logLevel: 'silent', build: { write: false } }).then((result) => {
          const outputs = (Array.isArray(result) ? result : [result]).flatMap((entry) => ('output' in entry ? entry.output : []))
          const chunk = outputs.find((output) => output.type === 'chunk')
          return chunk && 'code' in chunk ? chunk.code : ''
        })
        void built.then((code) => {
          response.setHeader('Content-Type', 'text/javascript')
          response.end(code)
        })
      })
    },
    generateBundle() {
      if (existsSync(VIEWER_SCRIPT)) {
        this.emitFile({ type: 'asset', fileName: 'drawio-viewer/viewer.js', source: readFileSync(VIEWER_SCRIPT) })
      }
    },
  }
}

/** A stand-in for the Draw.io editor (design D6 of us-078-plantuml-drawio): says `init`, and on `load` saves the model with one more shape. */
const STUB_EDITOR = `<!doctype html><meta charset="utf-8"><title>Draw.io stub</title><script>
window.addEventListener('message', (event) => {
  if (event.source !== parent) return
  let message
  try { message = JSON.parse(event.data) } catch { return }
  if (message.action !== 'load') return
  const cell = '<mxCell id="stub" value="Added in the editor" style="html=1" vertex="1" parent="1"><mxGeometry x="40" y="120" width="140" height="40" as="geometry"/></mxCell>'
  const xml = message.xml.includes('</root>') ? message.xml.replace('</root>', cell + '</root>')
    : '<mxGraphModel><root><mxCell id="0"/><mxCell id="1" parent="0"/>' + cell + '</root></mxGraphModel>'
  setTimeout(() => parent.postMessage(JSON.stringify({ event: 'save', xml, exit: true }), '*'), 50)
})
parent.postMessage(JSON.stringify({ event: 'init' }), '*')
</script>`

/**
 * The stub editor on an origin of its own (a second port on the loopback address), for the stories; the dev server and Storybook
 * answer `/__drawio-stub` with its origin. Never part of a build.
 */
function drawioStub(): Plugin {
  return {
    name: 'oea-drawio-stub',
    apply: 'serve',
    configureServer(server) {
      const stub = createServer((_request, response) => {
        response.setHeader('Content-Type', 'text/html; charset=utf-8')
        response.end(STUB_EDITOR)
      }).listen(0, '127.0.0.1')
      server.httpServer?.once('close', () => stub.close())
      server.middlewares.use('/__drawio-stub', (_request, response) => {
        response.setHeader('Content-Type', 'application/json')
        response.end(JSON.stringify({ origin: `http://127.0.0.1:${(stub.address() as AddressInfo).port}` }))
      })
    },
  }
}

// OEA frontend (ADR-011, ADR-040). Nuxt UI runs as a Vite plugin without Nuxt.
export default defineConfig({
  plugins: [
    vue(),
    ui({
      ui: {
        colors: { primary: 'blue', neutral: 'slate' },
      },
      // Offline at runtime (REQ-075): icons are bundled at build time, never fetched from the Iconify API
      // The scan also reads the TypeScript of src/ (not specs and stories), as the check of the bundled icons does
      icon: {
        clientBundle: {
          scan: {
            globInclude: ['**/*.{vue,jsx,tsx,md,mdc,mdx,yml,yaml}', 'src/**/*.ts'],
            globExclude: ['node_modules', 'dist', 'build', 'coverage', 'test', 'tests', '.*', '**/*.spec.ts', '**/*.browser.test.ts', '**/*.stories.ts', 'src/test/**', 'src/api/generated/**'],
          },
        },
      },
    }),
    // ADR-043: list and license texts of the bundled third-party packages
    drawioViewer(),
    drawioStub(),
    thirdPartyLicenses({ also: '.viewer-build/third-party-packages.full.json' }),
    // Every icon used in src/ must be in the bundle; the CSP blocks the Iconify API fallback (#62)
    checkBundledIcons(),
  ],
  // Nuxt UI is not pre-bundled, so the editor packages it imports are found and bundled one by one while the stories run:
  // the page then reloads in the middle of a test and the editor ends up with two copies of ProseMirror ("Adding different
  // instances of a keyed plugin"). Bundling them together up front keeps one copy.
  optimizeDeps: {
    include: [
      '@tiptap/core',
      '@tiptap/extension-code',
      '@tiptap/extension-collaboration',
      '@tiptap/extension-horizontal-rule',
      '@tiptap/extension-image',
      '@tiptap/extension-mention',
      '@tiptap/extension-placeholder',
      '@tiptap/extension-table',
      '@tiptap/markdown',
      '@tiptap/pm/model',
      '@tiptap/pm/state',
      '@tiptap/pm/view',
      '@tiptap/starter-kit',
      '@tiptap/suggestion',
      '@tiptap/vue-3',
      '@tiptap/y-tiptap',
      'node-diff3',
      'y-protocols/awareness',
      'yjs',
    ],
  },
  server: {
    proxy: {
      // Backend in compose.dev.yaml (service "backend") or a local ./mvnw spring-boot:run
      // ws: true passes the WebSocket upgrade of the collaboration session (US-161)
      '/api': { target: process.env.OEA_API_PROXY_TARGET ?? 'http://localhost:8080', ws: true },
    },
  },
  test: {
    projects: [
      // Unit tests (npm test); the inline setting of the Nuxt UI plugin reaches only the root config
      {
        extends: true,
        test: {
          name: 'unit',
          environment: 'jsdom',
          include: ['src/**/*.spec.ts', 'bundled-icons.spec.ts', 'third-party-licenses.spec.ts', 'scripts/**/*.spec.ts'],
          setupFiles: ['src/test/setup.ts'],
          server: { deps: { inline: ['@nuxt/ui'] } },
        },
      },
      // Tests that need a real layout, a real mouse or a second browser (npm run test:browser): the tabs of the work area (US-173)
      {
        extends: true,
        test: {
          name: 'browser',
          include: ['src/**/*.browser.test.ts'],
          browser: {
            enabled: true,
            headless: true,
            provider: playwright(),
            instances: [{ browser: 'chromium' }, { browser: 'firefox' }],
            commands: {
              // A real drag with the mouse of the browser: the target is looked for after the drag has started, because a drop area
              // appears only then (Playwright's own `dragAndDrop` wants both elements before it starts). `cancel` presses Escape
              // before the mouse is released, the way a person abandons a drag.
              // A real drag of a stencil onto the canvas: from the middle of the source to the point `dx`, `dy` right of and below the top
              // left corner of the target (px), with the mouse of the browser; the browser fires dragstart, dragover and drop itself.
              dragTo: async (context, source: string, target: string, dx: number, dy: number) => {
                const { page, iframe } = context as unknown as { page: import('playwright').Page; iframe: import('playwright').FrameLocator }
                const from = await iframe.locator(source).first().boundingBox()
                const to = await iframe.locator(target).first().boundingBox()
                if (!from || !to) throw new Error(`no box for ${source} or ${target}`)
                await page.mouse.move(from.x + from.width / 2, from.y + from.height / 2)
                await page.mouse.down()
                await page.mouse.move(from.x + from.width / 2 + 12, from.y + from.height / 2 + 12, { steps: 4 })
                await page.mouse.move(to.x + dx, to.y + dy, { steps: 12 })
                await page.mouse.up()
              },
              // A real drag with the mouse on the page (pointer events, no HTML drag and drop): from the middle of the source to the point
              // `dx`, `dy` px right of and below where it started (US-121).
              dragBy: async (context, source: string, dx: number, dy: number) => {
                const { page, iframe } = context as unknown as { page: import('playwright').Page; iframe: import('playwright').FrameLocator }
                const box = await iframe.locator(source).first().boundingBox()
                if (!box) throw new Error(`no box for ${source}`)
                const x = box.x + box.width / 2
                const y = box.y + box.height / 2
                await page.mouse.move(x, y)
                await page.mouse.down()
                await page.mouse.move(x + Math.sign(dx) * 3, y + Math.sign(dy) * 3, { steps: 2 })
                await page.mouse.move(x + dx, y + dy, { steps: 12 })
                await page.mouse.up()
              },
              dragTab: async (context, source: string, target: string, cancel = false) => {
                const { page, iframe } = context as unknown as { page: import('playwright').Page; iframe: import('playwright').FrameLocator }
                const from = await iframe.locator(source).boundingBox()
                if (!from) throw new Error(`no box for ${source}`)
                await page.mouse.move(from.x + from.width / 2, from.y + from.height / 2)
                await page.mouse.down()
                await page.mouse.move(from.x + from.width / 2 + 12, from.y + from.height / 2 + 12, { steps: 4 })
                const place = iframe.locator(target).first()
                await place.waitFor({ state: 'attached', timeout: 5000 })
                const to = await place.boundingBox()
                if (!to) throw new Error(`no box for ${target}`)
                await page.mouse.move(to.x + to.width / 2, to.y + to.height / 2, { steps: 12 })
                if (cancel) await page.keyboard.press('Escape')
                await page.mouse.up()
              },
            },
          },
        },
      },
      // Every story as a test: rendering, play function and accessibility check (ADR-031, npm run test:stories)
      {
        extends: true,
        plugins: [storybookTest({ configDir: fileURLToPath(new URL('./.storybook', import.meta.url)) })],
        test: {
          name: 'storybook',
          browser: { enabled: true, headless: true, provider: playwright(), instances: [{ browser: 'chromium' }] },
        },
      },
    ],
  },
})
