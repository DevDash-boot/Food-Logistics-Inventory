import { Link } from 'react-router'

function NotFoundPage() {
  return (
    <>
      <h1>없는 주소예요</h1>
      <Link to="/">첫 화면으로</Link>
    </>
  )
}

export default NotFoundPage
