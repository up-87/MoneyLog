import { createHash } from 'node:crypto'
import { readFileSync } from 'node:fs'
import { createRequire } from 'node:module'
import path from 'node:path'
import { defineConfig, type Plugin } from 'vite'
import vue from '@vitejs/plugin-vue'
import tailwindcss from '@tailwindcss/vite'
import { features } from './features'

/**
 * Writes the service worker into the build, with the build's files to keep offline. Its version
 * comes from their hashed names, so each release that changes them replaces the cached copies.
 */
function serviceWorker(): Plugin {
  return {
    name: 'moneylog-service-worker',
    apply: 'build',
    generateBundle(_, bundle) {
      // The receipt reader's files are large and loaded only when scanning, so they are not kept offline.
      const files = Object.keys(bundle).filter(file => file !== 'index.html' && !file.startsWith('ocr/')).map(file => `/${file}`).sort()
      const version = createHash('sha256').update(files.join('\n')).digest('hex').slice(0, 12)
      this.emitFile({
        type: 'asset',
        fileName: 'sw.js',
        source: `const VERSION = '${version}'\nconst PRECACHE = ${JSON.stringify(['/', ...files])}\n\n`
          + readFileSync(path.resolve(__dirname, 'src/sw.js'), 'utf8'),
      })
    },
  }
}

/**
 * The receipt reader's program and language files under /ocr/, from the installed packages: served
 * by the dev server, written into the build. MoneyLog loads them from itself, never from a CDN,
 * so a receipt is read on the device without anything leaving it (lib/receiptOcr.ts).
 */
function selfHostedOcr(): Plugin {
  const require = createRequire(import.meta.url)
  const core = path.dirname(require.resolve('tesseract.js-core/package.json', { paths: [path.dirname(require.resolve('tesseract.js/package.json'))] }))
  const files: Record<string, string> = {
    'ocr/worker.min.js': path.join(path.dirname(require.resolve('tesseract.js/package.json')), 'dist/worker.min.js'),
    ...Object.fromEntries(['lstm', 'simd-lstm', 'relaxedsimd-lstm'].map(variant =>
      [`ocr/core/tesseract-core-${variant}.wasm.js`, path.join(core, `tesseract-core-${variant}.wasm.js`)])),
    ...Object.fromEntries(['deu', 'eng'].map(language =>
      [`ocr/lang/${language}.traineddata.gz`, path.join(path.dirname(require.resolve(`@tesseract.js-data/${language}/package.json`)), '4.0.0_best_int', `${language}.traineddata.gz`)])),
  }
  return {
    name: 'moneylog-ocr',
    configureServer(server) {
      server.middlewares.use((request, response, next) => {
        const file = files[(request.url ?? '').split('?')[0]!.slice(1)]
        if (!file) return next()
        response.setHeader('Content-Type', file.endsWith('.js') ? 'text/javascript' : 'application/octet-stream')
        response.end(readFileSync(file))
      })
    },
    generateBundle() {
      for (const [fileName, file] of Object.entries(files)) this.emitFile({ type: 'asset', fileName, source: readFileSync(file) })
    },
  }
}

export default defineConfig({
  plugins: [vue(), tailwindcss(), serviceWorker(), selfHostedOcr()],
  define: features,
  build: {
    rolldownOptions: {
      treeshake: {
        moduleSideEffects: id => !id.replaceAll('\\', '/').includes('/node_modules/@up-87/loglib/'),
      },
      output: {
        // A language's texts are named after its folder, e.g. de-<hash>.js, not all messages-<hash>.js,
        // and a part of them or a page after both, e.g. csvHelp-de-<hash>.js and help-de-<hash>.js.
        chunkFileNames: chunk => {
          const [, language, file, type] = chunk.facadeModuleId?.match(/\/src\/i18n\/([^/]+)\/([^/.]+)\.(json|md)/) ?? []
          const name = !language ? '[name]' : type === 'json' && file === 'messages' ? language : `${file}-${language}`
          return `assets/${name}-[hash].js`
        },
      },
    },
  },
  resolve: {
    alias: { '@': path.resolve(__dirname, './src') },
  },
  server: {
    host: '0.0.0.0',
    // Away from the usual 5173, so MoneyLog runs beside other apps on this machine.
    port: 5175,
    strictPort: true,
    proxy: {
      '/auth': process.env.VITE_API_PROXY_TARGET ?? 'http://localhost:8082',
      '/api': process.env.VITE_API_PROXY_TARGET ?? 'http://localhost:8082',
      '/public': process.env.VITE_API_PROXY_TARGET ?? 'http://localhost:8082',
    },
  },
})
