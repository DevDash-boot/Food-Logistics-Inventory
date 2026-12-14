import tailwindcss from '@tailwindcss/vite'
import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// https://vite.dev/config/
export default defineConfig(({ command, isPreview }) => ({
  // GitHub Pages는 저장소 이름 아래에서 열린다. 개발 서버 주소는 그대로 둔다.
  base: command === 'build' || isPreview ? '/Food-Logistics-Inventory/' : '/',
  plugins: [react(), tailwindcss()],
}))
