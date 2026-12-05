import { defineConfig } from 'vite'
import { thirdPartyLicenses } from './third-party-licenses.ts'

// The Draw.io viewer (design D5 of us-078-plantuml-drawio) is a build of its own: one classic script
// `viewer.js` (format `iife`, no code splitting), which `public/drawio-viewer/index.html` loads with
// `<script src="viewer.js">`. A module script would be a CORS request from the opaque origin of the sandboxed frame.
// It builds into `.viewer-build/`; the main build copies the script into `dist/drawio-viewer/` and lists its packages.
export default defineConfig({
  publicDir: false,
  plugins: [thirdPartyLicenses({ full: true })],
  build: {
    outDir: '.viewer-build',
    emptyOutDir: true,
    sourcemap: false,
    cssCodeSplit: false,
    lib: { entry: 'src/drawio-viewer/viewer.ts', name: 'OeaDrawioViewer', formats: ['iife'], fileName: () => 'viewer.js' },
    rollupOptions: { output: { inlineDynamicImports: true } },
  },
})
