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
  optimizeDeps: {
    include: [
      'ol/Map.js',
      'ol/View.js',
      'ol/Feature.js',
      'ol/Overlay.js',
      'ol/layer/Tile.js',
      'ol/layer/Vector.js',
      'ol/source/OSM.js',
      'ol/source/Vector.js',
      'ol/geom/Point.js',
      'ol/geom/Polygon.js',
      'ol/geom/LineString.js',
      'ol/style/Style.js',
      'ol/style/Fill.js',
      'ol/style/Stroke.js',
      'ol/style/Circle.js',
      'ol/style/RegularShape.js',
      'ol/style/Text.js',
      'ol/proj.js',
    ],
  },
  server: {
    proxy: {
      '/api': backend,
      '/login': backend,
      '/logout': backend,
      '/oauth2': backend,
    },
  },
})