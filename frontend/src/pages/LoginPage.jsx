// 로그인 화면의 틀. 인증 연결(#66) 전이라 입력은 비활성화해 둔다.
function LoginPage() {
  return (
    <>
      <title>로그인 - Food Logistics WMS</title>
      <form className="card mx-auto mt-12 max-w-sm border border-base-300 bg-base-100">
        <div className="card-body gap-4">
          <h1 className="card-title">로그인</h1>
          <label className="flex flex-col gap-1 text-sm">
            아이디
            <input type="text" className="input w-full" autoComplete="username" disabled />
          </label>
          <label className="flex flex-col gap-1 text-sm">
            비밀번호
            <input type="password" className="input w-full" autoComplete="current-password" disabled />
          </label>
          <button type="submit" className="btn btn-primary" disabled>
            로그인
          </button>
        </div>
      </form>
    </>
  )
}

export default LoginPage
