---
name: pr
description: 현재 브랜치의 커밋과 변경 코드를 분석해 한국어 PR 제목과 본문을 만들고 gh CLI로 Pull Request를 생성한다. 사용자가 "PR", "PR 만들어 줘", "PR 생성", "풀 리퀘스트", "pull request", "/pr", "리뷰 요청 올려 줘"라고 하면 이 스킬을 쓴다.
argument-hint: "[--base 대상브랜치] [--draft] [--reviewer 아이디] [--dry-run] [추가 설명]"
allowed-tools: Bash(git status:*), Bash(git branch:*), Bash(git log:*), Bash(git diff:*), Bash(git fetch:*), Bash(git rev-parse:*), Bash(git rev-list:*), Bash(git ls-remote:*), Bash(git push:*), Bash(gh pr list:*), Bash(gh pr view:*), Bash(gh pr create:*), Bash(gh issue view:*), Bash(gh repo view:*), Bash(gh label list:*), Bash(gh auth status:*), Read, Grep, Glob
---

# pr: 변경 분석 기반 Pull Request 생성

현재 브랜치가 기준 브랜치와 비교해 **무엇을, 왜** 바꿨는지 커밋과 코드로 파악하고,
리뷰어가 본문만 읽고도 리뷰 포인트를 알 수 있는 PR을 만든다.
PR 생성은 외부(GitHub)에 공개되는 작업이므로 **생성 전에 반드시 초안을 보여 주고 확인을 받는다.**

## 인자

| 인자 | 의미 |
|------|------|
| `--base <브랜치>` | 합칠 대상 브랜치. 기본은 저장소 기본 브랜치(`main`). |
| `--draft` | 초안(Draft) PR로 만든다. |
| `--reviewer <아이디>` | 리뷰어 지정. 사용자가 실제 GitHub 아이디를 준 경우에만 쓴다. |
| `--dry-run` | 제목과 본문만 보여 주고 만들지 않는다. |
| 그 밖의 텍스트 | 사용자가 준 맥락(의도, 리뷰 요청 사항)으로 보고 본문에 반영한다. |

## 1단계: 상태 확인

아래 명령을 한 번에(병렬로) 실행한다.

```bash
gh auth status
gh repo view --json nameWithOwner,defaultBranchRef --jq '.nameWithOwner + " " + .defaultBranchRef.name'
git status --short --branch
git rev-parse --abbrev-ref HEAD
git fetch origin
gh pr list --head "$(git rev-parse --abbrev-ref HEAD)" --state all --json number,state,url
```

다음 경우에는 멈추고 알린다.

- **현재 브랜치가 기준 브랜치(`main`)다**: PR을 만들 수 없다. `/branch` 스킬로 작업 브랜치를 먼저 만들자고 안내한다.
- **이 브랜치에 열린 PR이 이미 있다**: 번호와 URL을 보여 주고 새로 만들지 않는다. 본문 수정이 필요하면 사용자가 요청할 때만 한다.
- **커밋하지 않은 변경이 있다**: PR에 들어가지 않는다는 점을 알리고, 먼저 `/commit`할지 그대로 진행할지 묻는다.
- **기준 브랜치와 차이가 없다**: `git rev-list --count origin/<base>..HEAD`가 0이면 올릴 커밋이 없다고 알린다.

## 2단계: 변경 내용 수집

```bash
git log --oneline origin/<base>..HEAD
git log --format='%s%n%n%b%n---' origin/<base>..HEAD
git diff --stat origin/<base>...HEAD
git diff origin/<base>...HEAD
```

- 커밋 메시지만 믿지 말고 **diff를 직접 읽어** 실제 변경을 확인한다. 필요하면 변경된 파일을 Read로 열어 주변 코드까지 본다.
- diff가 너무 크면(약 1500줄 이상) `--stat`으로 파일을 묶어 보고, 핵심 파일 위주로 읽는다. PR을 나누는 편이 좋겠다고 한 번 제안한다.

### 연결된 이슈 찾기

다음 순서로 이슈 번호를 찾는다.

1. 브랜치 이름의 번호: `feat/1-jpa-setup` → `#1`
2. 커밋 꼬리말의 `Refs: #번호`, `Closes: #번호`
3. 사용자가 준 번호

찾으면 `gh issue view <번호> --json number,title,body,state`로 이슈 내용을 읽고,
이슈의 **작업 내용·완료 조건 체크리스트와 실제 변경을 대조**한다. 빠진 항목이 있으면 본문에 남은 작업으로 적는다.

## 3단계: 안전 점검

`/commit` 스킬의 안전 점검과 같은 기준으로 diff 전체를 한 번 더 본다. 하나라도 있으면 멈추고 알린다.

- 비밀 정보: `(password|passwd|secret|token|api[_-]?key|private[_-]?key)\s*[:=]\s*\S+` 패턴에 실제 값이 들어 있는지
- 빌드 산출물·IDE 파일: `build/`, `out/`, `.gradle/`, `.idea/`, `*.iml`, `*.class`
- 충돌 표식: `<<<<<<<`, `=======`, `>>>>>>>`
- 디버그 흔적(`System.out.println`, `printStackTrace()`)은 막지 않고 본문의 리뷰 포인트에 적는다.

## 4단계: PR 작성

### 제목

- 형식: `<type>(<scope>): <한국어 요약>` (커밋 메시지와 같은 Conventional Commits 형식)
- 커밋이 하나면 그 커밋 제목을 기본으로 쓰고, 여러 개면 전체를 아우르는 요약을 새로 쓴다.
- 50자 이내, 끝에 마침표를 찍지 않는다. 이슈 번호는 제목에 넣지 않고 본문에 쓴다.

### 본문 템플릿

```markdown
## 개요
이 PR이 무엇을, 왜 하는지 2~3문장.

Closes #<번호>

## 변경 사항
- 핵심 변경 1 (관련 파일 `경로`)
- 핵심 변경 2

## 리뷰 포인트
- 리뷰어가 특히 봐 줬으면 하는 부분, 고민한 선택지와 결정 이유

## 테스트
- [x] 실제로 실행해 확인한 것
- [ ] 확인하지 못한 것

## 남은 작업 (선택)
- 이슈 체크리스트 중 이 PR에서 하지 않은 항목

🤖 Generated with [Claude Code](https://claude.com/claude-code)
```

### 작성 규칙

- 한국어로 쓴다. 비어 있는 섹션은 지우고, 내용을 지어내서 채우지 않는다.
- **`Closes #번호`**: 이 PR로 이슈의 완료 조건이 모두 끝날 때만 쓴다. 일부만 끝나면 `Refs #번호`로 쓰고 남은 작업 섹션을 채운다.
- **테스트 섹션은 사실만**: 이번 세션에서 실제로 실행한 것만 `[x]`로 표시한다. 테스트를 돌리지 않았으면 그렇다고 적는다. 사용자가 원하면 생성 전에 `./gradlew test`를 실행하고 결과를 반영한다.
- 변경 사항은 파일 나열이 아니라 **동작 단위**로 쓴다.
- **어노테이션 표기 절대 금지**: 제목과 본문 어디에도 `@Valid`, `@Transactional`처럼 `@`로 시작하는 어노테이션을 쓰지 않는다. GitHub에서는 `@이름`이 사용자 멘션이 되어 엉뚱한 사람에게 알림이 간다. 역할을 말로 풀어 쓴다. (예: `@Transactional(readOnly = true) 적용` → `조회 메서드를 읽기 전용 트랜잭션으로 변경`)
   - 코드 블록 안에 원본 코드를 인용할 때도 어노테이션 줄은 빼거나 말로 설명한다.
   - 생성 전에 정규식 `(^|\s)@[A-Za-z]`로 마지막 확인을 한다.
- 비밀번호, 토큰, 개인 정보, 로컬 절대 경로(`C:\Users\...`)는 넣지 않는다.

### 라벨

연결된 이슈의 라벨을 그대로 붙인다. 이슈가 없으면 제목의 type으로 정한다 (`feat`/`refactor` → `enhancement`, `fix` → `bug`, `docs` → `documentation`). 저장소에 있는 라벨만 쓴다.

## 5단계: 확인 후 생성

1. 아래 내용을 사용자에게 보여 준다.
   - 대상: `<현재 브랜치>` → `<base>`, 포함 커밋 수
   - 3단계 점검 결과 (문제가 없으면 "점검 통과" 한 줄)
   - 제목, 라벨, 리뷰어, Draft 여부
   - 본문 전체
2. `--dry-run`이면 여기서 끝낸다. 그 외에는 **사용자가 생성하라고 확인한 뒤에만** 진행한다.
3. 원격에 브랜치가 없거나 push하지 않은 커밋이 있으면 먼저 올린다. (확인받은 PR 생성에 필요한 단계다.)

   ```bash
   git push -u origin <현재 브랜치>
   ```

4. 본문은 셸 따옴표 문제를 피하려고 HEREDOC으로 표준 입력에 넘긴다.

   ```bash
   gh pr create \
     --base main \
     --title "feat(config): 기본 JPA 설정" \
     --label "enhancement" \
     --body-file - <<'EOF'
   ## 개요
   ...
   EOF
   ```

   - `--draft`일 때만 `--draft`, 리뷰어가 있을 때만 `--reviewer <아이디>`를 붙인다.
5. 출력된 PR URL을 사용자에게 알려 준다.

## 하지 말 것

- 확인 없이 PR을 만들지 않는다.
- **PR을 머지하지 않는다** (`gh pr merge` 금지). 사용자가 직접 머지한다.
- 강제 push(`--force`, `--force-with-lease`)를 하지 않는다. push가 거절되면 원인(원격에 새 커밋 등)을 설명하고 멈춘다.
- PR을 닫거나 수정하거나(`gh pr close`, `gh pr edit`) 이슈를 닫지 않는다. 사용자가 요청할 때만 한다.
- 기준 브랜치(`main`)에 직접 push하지 않는다.
- 테스트를 돌리지 않고 "테스트 통과"라고 쓰지 않는다.