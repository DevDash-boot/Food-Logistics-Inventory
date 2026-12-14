import { Link } from 'react-router'

function NotFoundPage() {
  return (
    <>
      <title>없는 주소 - Food Logistics WMS</title>
      <h1 className="text-2xl font-bold">없는 주소예요</h1>
      <Link to="/" className="btn btn-primary mt-4">
        대시보드로 가기
      </Link>
    </>
  )
}

export default NotFoundPage
