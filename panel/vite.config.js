import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

// Plain JavaScript, not TypeScript: one less toolchain concern for a
// four-screen panel, and the API shapes are already pinned down by the
// backend's integration tests.
export default defineConfig({
  plugins: [react()],
})
