import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// https://vite.dev/config/
export default defineConfig(({ command, isPreview }) => ({
  // GitHub Pages는 저장소 이름 아래에서 열린다. 개발 서버 주소는 그대로 둔다.
  base: command === 'build' || isPreview ? '/Food-Logistics-Inventory/' : '/',
  plugins: [react()],
  build: {
    // 3D 라이브러리는 나눠도 500KB를 넘는다. 로그인한 뒤 메인 화면에서만 받는다
    chunkSizeWarningLimit: 750,
    rolldownOptions: {
      output: {
        // 화면을 고쳐도 라이브러리는 다시 받지 않게 분리
        codeSplitting: {
          groups: [
            { name: 'react', test: /node_modules[\\/](react|react-dom|react-router|scheduler)[\\/]/ },
            { name: 'three', test: /node_modules[\\/]three[\\/]/ },
          ],
        },
      },
    },
  },
}))
