import { defineConfig } from 'vite'
import { svelte } from '@sveltejs/vite-plugin-svelte'
import tailwindcss from '@tailwindcss/vite'

const backend = {
  target: 'http://localhost:8080',
  changeOrigin: true,
}

export default defineConfig({
  plugins: [
    svelte(),
    tailwindcss(),
  ],
  server: {
    proxy: {
      '/api': backend,
      '/login': backend,
      '/logout': backend,
      '/oauth2': backend,
    },
  },
})