---
name: frontend-agent
description: Use when delegating frontend implementation to an agent and integrating its UI, API usage, tests, or documentation with the backend-led project.
---

# Frontend Agent Handoff

프론트엔드 에이전트가 백엔드 계약을 정확히 사용하도록 작업 범위와 인수 조건을 명확히 한다.

## 위임 내용

- 화면·사용자 흐름과 제외 범위
- 사용할 API, 요청·응답 예시, 오류 규칙
- 인증 상태와 로딩·빈 상태·실패 상태
- 디자인·접근성·브라우저 범위
- 테스트 방법과 완료 조건

## 인수 기준

- API 계약과 실제 동작이 일치한다.
- 성공·로딩·빈 값·오류 상태가 구현되어 있다.
- 실행 방법과 변경 파일이 보고되어 있다.
- 백엔드 변경이 필요하면 별도 Issue로 연결한다.
- 사용자에게 보여 줄 시연 흐름이 문서화되어 있다.
