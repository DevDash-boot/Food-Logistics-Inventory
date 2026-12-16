import { Link } from 'react-router'

// 로그인은 했지만 이 화면을 볼 권한이 없을 때 보여 준다(주소: /forbidden).
function ForbiddenPage() {
  return (
    <>
      <h1>접근 권한이 없어요</h1>
      <p>이 화면을 볼 수 있는 권한이 없습니다. 필요하면 조직 관리자에게 문의해 주세요.</p>
      <Link to="/">첫 화면으로</Link>
    </>
  )
}

export default ForbiddenPage
