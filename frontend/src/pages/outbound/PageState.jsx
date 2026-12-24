// 출고 화면에서 같은 모양으로 쓰는 오류, 불러오는 중, 빈 목록 표시

// 내용이 없으면 아무것도 그리지 않는다
export function ErrorText({ children, className = '' }) {
  return children ? (
    <p className={`form-error ${className}`} role="alert">
      {children}
    </p>
  ) : null
}

export function Loading() {
  return (
    <p className="ob-muted" role="status">
      불러오는 중...
    </p>
  )
}

export function Empty({ children }) {
  return <p className="ob-empty">{children}</p>
}
