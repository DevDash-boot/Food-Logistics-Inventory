---
name: backend
description: Use when designing, implementing, testing, reviewing, or documenting backend APIs, domain logic, persistence, authentication, or integrations.
---

# Backend

백엔드를 프로젝트의 핵심 실행 경로로 보고 API 계약, 도메인 규칙, 데이터 일관성, 테스트를 우선한다.

## 작업 순서

1. 요구사항과 API 계약을 확인한다.
2. 도메인·데이터 모델과 실패 조건을 정한다.
3. 테스트 가능한 단위로 구현한다.
4. 입력 검증, 인증·인가, 트랜잭션, 오류 응답을 점검한다.
5. API 문서와 운영 문서를 갱신한다.

## 확인 항목

- 정상·실패·경계 조건
- 중복 요청과 동시성
- 인증·인가와 민감 정보
- 데이터베이스 인덱스와 마이그레이션
- 로그·헬스체크·관측성
- 프론트엔드가 사용할 API 예시

세부 라이브러리와 명령은 실제 백엔드 스택을 정한 뒤 프로젝트 규칙에 맞춰 추가한다.
