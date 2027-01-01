import { defineConfig } from 'vitest/config'
import react from '@vitejs/plugin-react'

const proxyPaths = [
  '/me',
  '/consumers',
  '/restaurants',
  '/orders',
  '/payments',
  '/couriers',
  '/deliveries',
  '/tracking',
  '/reviews',
  '/reports',
  '/notifications',
  '/oauth2',
  '/login',
  '/logout',
  '/swagger-ui',
  '/v3',
]

const proxy = Object.fromEntries(
  proxyPaths.map((path) => [
    path,
    {
      target: 'http://localhost:8094',
      changeOrigin: false,
    },
  ]),
)

export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    proxy,
  },
  build: {
    outDir: 'dist',
    assetsDir: 'assets',
  },
  test: {
    environment: 'jsdom',
    setupFiles: ['./src/test/setup.ts'],
    include: ['src/**/*.test.{ts,tsx}'],
    exclude: ['e2e/**', 'node_modules/**'],
    globals: true,
  },
})
