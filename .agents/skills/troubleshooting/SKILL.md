---
name: troubleshooting
description: Use when a build, test, container, deployment, API, database, or runtime problem occurs and the cause must be investigated and documented.
---

# Troubleshooting

증상을 임의로 추측하지 않고 재현·범위 축소·원인 검증 순서로 해결한다.

## 기록 형식

1. 문제 요약
2. 발생 환경과 재현 조건
3. 기대 동작과 실제 동작
4. 로그·에러·메트릭
5. 확인한 가설과 제외한 원인
6. 근본 원인
7. 수정 내용과 검증 결과
8. 재발 방지 조치

## 규칙

- 원인과 증거를 구분한다.
- 로그에 비밀번호·토큰·개인정보를 남기거나 문서에 복사하지 않는다.
- 수정 전에 재현 가능한 테스트 또는 확인 절차를 만든다.
- 해결 후 관련 Issue, PR, Wiki 문서를 연결한다.
- 같은 문제가 반복되면 자동화 또는 모니터링 개선 작업으로 전환한다.
