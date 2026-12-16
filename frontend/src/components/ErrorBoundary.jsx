import { Component } from 'react'

// 화면을 그리다 예상하지 못한 오류가 나면 빈 화면 대신 안내를 보여 준다.
// (API 호출 오류는 각 화면에서 처리하고, 여기는 렌더링 중 던져진 오류만 잡는다.)
class ErrorBoundary extends Component {
  state = { hasError: false }

  static getDerivedStateFromError() {
    return { hasError: true }
  }

  componentDidCatch(error) {
    console.error(error)
  }

  render() {
    if (this.state.hasError) {
      return (
        <>
          <h1>문제가 생겼어요</h1>
          <p>화면을 표시하는 중에 오류가 났습니다. 새로 고침해도 같으면 관리자에게 알려 주세요.</p>
          <button type="button" onClick={() => window.location.reload()}>
            새로 고침
          </button>
        </>
      )
    }
    return this.props.children
  }
}

export default ErrorBoundary
