import path from 'node:path'
import { defineConfig } from 'vitest/config'
import vue from '@vitejs/plugin-vue'
import { features } from './features'

export default defineConfig({
  plugins: [vue()],
  define: features,
  resolve: {
    alias: { '@': path.resolve(__dirname, './src') },
  },
  // Component tests read the seeded genres from the backend's migration.
  server: { fs: { allow: ['..'] } },
  test: {
    environment: 'happy-dom',
    globals: true,
    // Tests live apart from the code, in tests/, mirroring the layout of src/.
    include: ['tests/**/*.spec.ts'],
    setupFiles: ['./tests/setup.ts'],
  },
})
