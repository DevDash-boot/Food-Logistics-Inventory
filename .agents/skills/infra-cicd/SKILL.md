---
name: infra-cicd
description: Use when configuring Docker images, local containers, GitHub Actions CI/CD, AWS environments, deployment, secrets, monitoring, or rollback.
---

# Infrastructure and CI/CD

로컬·CI·AWS 환경의 차이를 줄이고 안전하게 배포·복구할 수 있게 한다.

## 관리 대상

- Dockerfile과 compose 설정
- 빌드·테스트·정적 점검 Workflow
- 이미지 태그와 레지스트리 전략
- AWS 환경별 설정과 IAM 권한
- Secrets와 환경 변수
- 헬스체크·로그·알림
- 배포·롤백·백업 절차

## 규칙

- 비밀 값과 실제 계정 정보를 저장소에 기록하지 않는다.
- CI는 빌드, 테스트, 보안 점검, 배포 단계를 구분한다.
- 배포 전 검증과 실패 시 롤백 경로를 문서화한다.
- 비용·권한·노출 범위를 최소화한다.
- 변경 후 Wiki와 운영 Runbook을 갱신한다.
