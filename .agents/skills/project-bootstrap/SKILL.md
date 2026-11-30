---
name: project-bootstrap
description: Use when starting a new project or repository and the user wants initial structure, GitHub workflow, documentation skeleton, Docker, CI/CD, or AWS setup.
---

# Project Bootstrap

새 프로젝트를 개발 가능한 상태로 초기화한다.

## 목표

- 기존 파일과 사용자 변경을 먼저 확인한다.
- 프로젝트 구조, 실행 방법, 테스트 위치, 문서 위치를 정한다.
- GitHub Issue·Project·Discussion·Wiki 운영 틀을 만든다.
- Docker, CI/CD, AWS 관련 설정은 비밀 정보를 저장하지 않는 형태로 준비한다.

## 초기 산출물

- `README.md`
- `docs/`
- `.github/ISSUE_TEMPLATE/`
- `.github/PULL_REQUEST_TEMPLATE.md`
- `.github/CODEOWNERS`
- `.github/workflows/`
- `Dockerfile` 또는 `compose.yaml` (기술 스택 확인 후)

## 운영 규칙

- 사용자에게 보이는 이슈 템플릿과 라벨은 한글로 작성한다.
- 리뷰 담당자는 프로젝트 소유자인 사용자로 지정한다.
- 기본 브랜치 보호와 CI 통과 조건은 실제 GitHub 설정에서 확인한다.
- AWS 자격 증명과 토큰은 파일에 기록하지 않고 GitHub Secrets 또는 AWS IAM 방식으로 관리한다.

## 완료 기준

- 로컬 실행·테스트 방법이 문서화되어 있다.
- 주요 작업이 Issue와 Project 카드로 추적된다.
- 초기 CI가 실행되고 실패 원인을 확인할 수 있다.
- 12월 30일 완료와 12월 31일 발표 일정이 Project에 반영되어 있다.
