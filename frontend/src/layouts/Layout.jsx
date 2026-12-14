import { Link, Outlet } from 'react-router'

function Layout() {
  return (
    <>
      <header>
        <Link to="/">Food Logistics WMS</Link>
      </header>
      <main>
        <Outlet />
      </main>
    </>
  )
}

export default Layout
