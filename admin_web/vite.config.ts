import {defineConfig, loadEnv} from 'vite';
import react from '@vitejs/plugin-react';

export default defineConfig(({mode}) => {
  const env = loadEnv(mode, process.cwd(), 'ADMIN_');
  const target = process.env.ADMIN_API_TARGET || env.ADMIN_API_TARGET || 'http://127.0.0.1:8081';
  const origin = new URL(target);
  if (!['http:', 'https:'].includes(origin.protocol) || origin.username || origin.password ||
      origin.search || origin.hash || origin.pathname !== '/') {
    throw new Error('ADMIN_API_TARGET must be an HTTP(S) origin without credentials or a path.');
  }
  const proxy = {'/api': {target: origin.origin, changeOrigin: true}};
  return {
    plugins: [react()],
    server: {host: '127.0.0.1', port: 5173, strictPort: true, proxy},
    preview: {host: '127.0.0.1', port: 4173, strictPort: true, proxy},
    build: {sourcemap: false},
  };
});
