---
name: issue
description: gh CLI로 이 프로젝트의 GitHub 저장소에 이슈를 등록한다. 사용자가 "이슈", "이슈 등록", "이슈 만들어 줘", "issue", "/issue", "버그 등록", "할 일 등록", "기능 요청 올려 줘"라고 하면 이 스킬을 쓴다.
argument-hint: "[bug|feat|refactor|docs|chore] <이슈 내용> [--label 라벨] [--assignee me] [--dry-run]"
allowed-tools: Bash(gh issue list:*), Bash(gh issue view:*), Bash(gh issue create:*), Bash(gh label list:*), Bash(gh label create:*), Bash(gh repo view:*), Bash(gh auth status:*), Bash(git remote:*), Bash(git log:*), Bash(git status:*), Bash(git diff:*), Read, Grep, Glob
---

# issue: gh로 GitHub 이슈 등록

사용자가 말한 내용과 실제 코드를 함께 보고, 다른 사람이 읽어도 바로 작업을 시작할 수 있는 이슈를 만든다.
이슈 등록은 외부(GitHub)에 공개되는 작업이므로 **등록 전에 반드시 초안을 보여 주고 확인을 받는다.**

## 인자

| 인자 | 의미 |
|------|------|
| `bug` / `feat` / `refactor` / `docs` / `chore` | 이슈 종류. 없으면 내용을 보고 판단한다. |
| 그 밖의 텍스트 | 이슈로 만들 내용 (증상, 원하는 기능, 할 일 등) |
| `--label <이름>` | 종류에 따른 기본 라벨 외에 라벨을 더 붙인다. |
| `--assignee me` | 본인에게 할당한다. 기본은 할당하지 않는다. |
| `--dry-run` | 초안만 보여 주고 등록하지 않는다. |

내용이 비어 있거나 무엇을 만들지 알 수 없으면 한 번만 짧게 묻는다.

## 1단계: 환경 확인

아래 명령을 한 번에(병렬로) 실행한다.

```bash
gh auth status
gh repo view --json nameWithOwner,hasIssuesEnabled,url
gh label list --limit 100
gh issue list --state all --limit 30
```

- 로그인되어 있지 않으면 사용자에게 `! gh auth login`을 직접 실행하라고 안내하고 멈춘다.
- `hasIssuesEnabled`가 false면 저장소 설정에서 Issues를 켜야 한다고 알리고 멈춘다.
- 저장소는 `git remote`의 `origin`(현재 `insertvalue2/spring_rest_api`)을 쓴다. 다른 저장소를 쓰라는 말이 없으면 `-R` 옵션을 붙이지 않는다.

## 2단계: 중복 확인

`gh issue list` 결과와, 필요하면 아래 검색으로 비슷한 이슈가 이미 있는지 본다.

```bash
gh issue list --state all --search "<핵심 키워드>" --limit 10
```

비슷한 이슈가 있으면 번호와 제목을 보여 주고 **새로 만들지, 기존 이슈에 덧붙일지** 묻는다.

## 3단계: 코드 근거 수집

이슈가 코드와 관련되면 그 코드를 직접 찾아 읽는다.

- 관련 클래스·설정 파일을 Grep/Glob으로 찾고, 파일 경로와 줄 번호를 이슈 본문에 남긴다. (예: `src/main/resources/application.yaml:12`)
- 버그라면 재현 조건, 예상 동작, 실제 동작을 코드 근거로 정리한다. 직접 확인하지 못한 원인은 "추정"이라고 분명히 적는다.
- 최근 커밋과 관련 있으면 `git log --oneline -10`에서 해당 커밋 해시를 적는다.

## 4단계: 이슈 작성

### 제목

- 형식: `[종류] 한국어 요약` (예: `[feat] 게시글 목록 페이징 조회 API`, `[bug] 삭제된 게시글이 목록에 노출됨`)
- 50자 이내, 끝에 마침표를 찍지 않는다. 해결책이 아니라 **문제나 목표**를 쓴다.

### 라벨

종류별 기본 라벨을 붙인다. 저장소에 있는 라벨만 쓴다.

| 종류 | 라벨 |
|------|------|
| bug | `bug` |
| feat | `enhancement` |
| refactor | `enhancement` |
| docs | `documentation` |
| chore | 붙이지 않음 |

목록에 없는 라벨이 필요하면 `gh label create`를 바로 실행하지 말고 먼저 사용자에게 묻는다.

### 본문 템플릿

**bug**

```markdown
## 문제
무엇이 잘못 동작하는지 한두 문장.

## 재현 방법
1. ...
2. ...

## 예상 동작
...

## 실제 동작
... (오류 메시지, 로그가 있으면 코드 블록으로)

## 관련 코드
- `경로:줄번호` - 설명

## 원인 추정 (선택)
...

## 환경
- Spring Boot 4.1, Java 21
- 실행 프로필: dev
```

**feat / refactor**

```markdown
## 배경
왜 필요한지.

## 목표
이 이슈가 끝나면 무엇이 가능해지는지.

## 작업 내용
- [ ] ...
- [ ] ...

## 완료 조건
- [ ] ...
- [ ] 관련 테스트 통과

## 참고
- 관련 코드 `경로:줄번호`, 관련 이슈 #번호
```

**docs / chore**: `## 내용`, `## 작업 내용`(체크리스트)만 쓴다.

### 작성 규칙

- 한국어로 쓴다. 비어 있는 섹션은 지우고, 내용을 지어내서 채우지 않는다.
- **어노테이션 표기 절대 금지**: 제목과 본문 어디에도 `@Valid`, `@Transactional`처럼 `@`로 시작하는 어노테이션을 쓰지 않는다. GitHub에서는 `@이름`이 사용자 멘션이 되어 엉뚱한 사람에게 알림이 간다. 역할을 말로 풀어 쓴다. (예: `@Valid 추가` → `요청 DTO 입력값 검증 적용`)
   - 코드 블록 안에 원본 코드를 인용해야 할 때도 어노테이션 줄은 빼거나 말로 설명한다.
   - 등록 전에 정규식 `(^|\s)@[A-Za-z]`로 마지막 확인을 한다.
- 사람을 멘션해야 하면 사용자가 실제 GitHub 아이디를 준 경우에만 쓴다.
- 비밀번호, 토큰, 개인 정보, 로컬 절대 경로(`C:\Users\...`)는 넣지 않는다.

## 5단계: 확인 후 등록

1. 아래 내용을 사용자에게 보여 준다.
   - 대상 저장소
   - 제목, 라벨, 담당자
   - 본문 전체
2. `--dry-run`이면 여기서 끝낸다. 그 외에는 **사용자가 등록하라고 확인한 뒤에만** 진행한다.
3. 본문은 셸 따옴표 문제를 피하려고 HEREDOC으로 표준 입력에 넘긴다.

   ```bash
   gh issue create \
     --title "[feat] 게시글 목록 페이징 조회 API" \
     --label "enhancement" \
     --body-file - <<'EOF'
   ## 배경
   ...
   EOF
   ```

   - 담당자를 지정할 때만 `--assignee @me`를 붙인다. (이 값은 gh 옵션이라 본문 규칙과 상관없다.)
4. 출력된 이슈 URL을 사용자에게 알려 준다.
5. 이어서 작업한다면 브랜치 이름을 제안한다: `<종류>/<이슈번호>-<영문-요약>` (예: `feat/3-post-paging`)
   커밋 꼬리말에 `Refs: #3`, 끝내는 커밋에는 `Closes: #3`을 쓰면 된다고 알려 준다.

## 하지 말 것

- 확인 없이 이슈를 등록하지 않는다.
- 이슈를 닫거나(`gh issue close`), 수정하거나(`gh issue edit`), 지우지 않는다. 사용자가 요청할 때만 한다.
- 저장소에 없는 라벨이나 마일스톤을 묻지 않고 만들지 않는다.
- 한 이슈에 관계없는 여러 작업을 몰아넣지 않는다. 섞여 있으면 여러 이슈로 나누자고 제안한다.

## WMS 기능 Issue 추가 형식

WMS 기능 Issue에는 다음 항목을 포함한다.

- 엔터티 형식: 이름, 목적, 주요 필드, 상태값, 관계
- 기능 범위: 포함할 기능과 제외할 기능
- 테스트: 정상, 실패·경계, 재고 정합성, 동시성 영향
- 브랜치 예시: `feat/<issue-number>-<english-summary>`
- 작업 원칙: 재고 변경 이력, 권한 검사, API·문서·테스트 동시 갱신
- 관련 Issue·문서: 선행·후속 작업, Wiki, API 문서
- 완료 조건: 실행과 검증이 가능한 체크리스트
