import { createContext } from 'react'

// 로그인 상태를 담는 Context. 화면에서는 useAuth()로 꺼내 쓴다.
export const AuthContext = createContext(null)
