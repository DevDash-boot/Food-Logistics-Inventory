import { lazy, Suspense } from 'react'
import { useAuth } from '../../auth/useAuth.js'
import HubIntro from './HubIntro.jsx'
import './hub.css'

// 3D 코드는 로그인한 뒤에만 내려받는다
const HubLive = lazy(() => import('./HubLive.jsx'))

// 로그인 전에는 소개 화면, 로그인 후에는 서버 값을 보여 주는 메인 화면
function HubPage() {
  const { isLoggedIn } = useAuth()
  if (!isLoggedIn) {
    return <HubIntro />
  }
  return (
    <Suspense fallback={null}>
      <HubLive />
    </Suspense>
  )
}

export default HubPage
