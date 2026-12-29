import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';
import { VitePWA } from 'vite-plugin-pwa';

export default defineConfig({
  base: '/write/',
  plugins: [
    react(),
    VitePWA({
      registerType: 'prompt',
      injectRegister: false,
      includeAssets: ['icons/icon-192.png', 'icons/icon-512.png', 'icons/maskable-512.png', 'icons/apple-touch-icon.png'],
      manifest: {
        name: '写作台',
        short_name: '写作台',
        description: '本地优先的私有写作应用：打开即写，不丢稿，手机和电脑共用数据',
        lang: 'zh-CN',
        start_url: '/write/',
        scope: '/write/',
        display: 'standalone',
        orientation: 'portrait-primary',
        theme_color: '#2f6656',
        background_color: '#f6f3ea',
        icons: [
          { src: '/write/icons/icon-192.png', sizes: '192x192', type: 'image/png', purpose: 'any' },
          { src: '/write/icons/icon-512.png', sizes: '512x512', type: 'image/png', purpose: 'any' },
          { src: '/write/icons/maskable-512.png', sizes: '512x512', type: 'image/png', purpose: 'maskable' },
        ],
      },
      workbox: {
        globPatterns: ['**/*.{js,css,html,png,svg,webmanifest}'],
        navigateFallback: '/write/index.html',
        navigateFallbackDenylist: [/^\/write\/api\//, /^\/api\//],
        cleanupOutdatedCaches: true,
        clientsClaim: true,
        runtimeCaching: [
          {
            urlPattern: ({ url }) => url.pathname.startsWith('/write/api/') || url.pathname.startsWith('/api/'),
            handler: 'NetworkOnly',
          },
        ],
      },
      devOptions: { enabled: false },
    }),
  ],
  server: {
    host: '127.0.0.1',
    port: 5173,
    strictPort: true,
    proxy: {
      '/write/api': { target: 'http://127.0.0.1:3090', changeOrigin: false },
      '/api': { target: 'http://127.0.0.1:3090', changeOrigin: false },
    },
  },
  build: {
    target: 'es2022',
    outDir: 'dist',
    emptyOutDir: true,
  },
});
