// 모든 화면이 같은 모양으로 쓰는 오류, 불러오는 중, 빈 목록 표시

// 내용이 없으면 아무것도 그리지 않는다. onRetry를 주면 다시 시도 버튼을 함께 보여 준다
export function ErrorText({ children, className = '', onRetry }) {
  return children ? (
    <div className={`page-error ${className}`} role="alert">
      <p className="form-error">{children}</p>
      {onRetry && (
        <button type="button" onClick={onRetry}>
          다시 시도
        </button>
      )}
    </div>
  ) : null
}

export function Loading() {
  return (
    <p className="page-loading" role="status">
      불러오는 중...
    </p>
  )
}

export function Empty({ children }) {
  return (
    <p className="page-empty" role="status">
      {children}
    </p>
  )
}
