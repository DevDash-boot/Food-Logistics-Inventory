import { Route, Routes } from 'react-router'
import { menuGroups } from './config/pages.js'
import Layout from './layouts/Layout.jsx'
import HomePage from './pages/HomePage.jsx'
import ListPage from './pages/ListPage.jsx'
import LoginPage from './pages/LoginPage.jsx'
import NotFoundPage from './pages/NotFoundPage.jsx'

function App() {
  return (
    <Routes>
      <Route element={<Layout />}>
        <Route index element={<HomePage />} />
        {menuGroups
          .flatMap((group) => group.items)
          .map((item) => (
            <Route key={item.path} path={item.path} element={<ListPage {...item} />} />
          ))}
        <Route path="login" element={<LoginPage />} />
        <Route path="*" element={<NotFoundPage />} />
      </Route>
    </Routes>
  )
}

export default App
