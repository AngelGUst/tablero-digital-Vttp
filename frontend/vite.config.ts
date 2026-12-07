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
      '/ws': { target: backend.replace(/^http/, 'ws'), ws: true },
    },
  },
});
