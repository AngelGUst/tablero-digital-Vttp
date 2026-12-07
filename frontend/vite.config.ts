import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';
import tailwindcss from '@tailwindcss/vite';

// BACKEND permite apuntar el proxy a otra instancia (p. ej. para pruebas en otro puerto).
const backend = process.env.BACKEND ?? 'http://localhost:8080';

export default defineConfig({
  plugins: [react(), tailwindcss()],
  server: {
    // Mismo origen en dev: sin CORS ni cookies cross-site (PLAN-V2 §10.1)
    proxy: {
      '/api': backend,
      // Archivos públicos (Garage, modo website). En producción los sirve Caddy en files.<dominio>.
      '/files': {
        target: 'http://localhost:3902',
        rewrite: (path) => path.replace(/^\/files/, ''),
        headers: { Host: `${process.env.S3_BUCKET ?? 'vtt-assets'}.web.garage` },
      },
      '/ws': { target: backend.replace(/^http/, 'ws'), ws: true },
    },
  },
});
