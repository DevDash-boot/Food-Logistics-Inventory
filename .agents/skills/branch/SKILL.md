---
name: branch
description: 이슈 번호나 작업 내용을 받아 규칙에 맞는 이름으로 git 브랜치를 만들고 전환한다. 사용자가 "브랜치", "브랜치 만들어 줘", "브랜치 생성", "branch", "/branch", "작업 시작", "이슈 작업 시작해 줘"라고 하면 이 스킬을 쓴다.
argument-hint: "[#이슈번호 | 종류 작업내용] [--from 기준브랜치] [--push] [--dry-run]"
allowed-tools: Bash(git status:*), Bash(git branch:*), Bash(git switch:*), Bash(git fetch:*), Bash(git pull:*), Bash(git rev-parse:*), Bash(git log:*), Bash(git ls-remote:*), Bash(git stash:*), Bash(gh issue view:*), Bash(gh issue list:*), Bash(gh repo view:*)
---

# branch: 규칙에 맞는 작업 브랜치 생성

이슈 번호나 작업 내용을 보고 브랜치 이름을 정한 뒤, 최신 기준 브랜치에서 새 브랜치를 만들고 전환한다.
브랜치 이름만 보고도 어떤 이슈의 어떤 작업인지 알 수 있게 만든다.

## 인자

| 인자 | 의미 |
|------|------|
| `#번호` 또는 `번호` | GitHub 이슈 번호. 이슈 제목과 라벨로 종류와 이름을 정한다. |
| `종류 작업내용` | 이슈 없이 만들 때. 예: `feat 게시글 목록 조회` |
| `--from <브랜치>` | 기준 브랜치. 기본은 저장소 기본 브랜치(`main`). |
| `--push` | 만든 뒤 원격에 올리고 upstream을 연결한다. 기본은 올리지 않는다. |
| `--dry-run` | 브랜치 이름만 제안하고 만들지 않는다. |

인자가 없으면 열린 이슈 목록(`gh issue list --state open --limit 10`)을 보여 주고 어떤 작업인지 한 번 묻는다.

## 브랜치 이름 규칙

```
<종류>/<이슈번호>-<영문-요약>     이슈가 있을 때   예: feat/1-jpa-setup
<종류>/<영문-요약>                이슈가 없을 때   예: chore/gitignore-cleanup
```

- **종류**: `feat`, `fix`, `refactor`, `docs`, `test`, `chore`, `hotfix` 중 하나. 커밋 type과 같은 단어를 쓴다.
- **영문 요약**: 한국어 제목을 뜻으로 번역한다 (발음 그대로 옮기지 않는다).
    - 소문자, 단어 사이는 `-`, 2~4단어, 전체 이름 40자 이내
    - 영문·숫자·`-`만 쓴다. 공백, 한글, `_`, `.`, `@` 등 특수문자는 쓰지 않는다.
    - 관사(`a`, `the`)와 의미 없는 단어(`add`, `implement` 처럼 종류와 겹치는 동사)는 뺀다.
- 예시

  | 이슈 제목 | 브랜치 |
    |-----------|--------|
  | `[feat] 기본 JPA 설정` | `feat/1-jpa-setup` |
  | `[feat] 게시글 목록 페이징 조회 API` | `feat/4-post-list-paging` |
  | `[bug] 삭제된 게시글이 목록에 노출됨` | `fix/7-deleted-post-visible` |
  | `[docs] README 실행 방법 정리` | `docs/9-readme-run-guide` |

### 이슈 라벨·제목에서 종류 정하기

| 근거 | 종류 |
|------|------|
| 제목 `[feat]` 또는 라벨 `enhancement` | `feat` |
| 제목 `[bug]` 또는 라벨 `bug` | `fix` |
| 제목 `[refactor]` | `refactor` |
| 제목 `[docs]` 또는 라벨 `documentation` | `docs` |
| 그 밖 | 내용을 보고 판단, 애매하면 `chore` |

## 1단계: 상태 확인

아래 명령을 한 번에(병렬로) 실행한다.

```bash
git status --short --branch
git branch --list
git rev-parse --abbrev-ref HEAD
gh repo view --json defaultBranchRef --jq .defaultBranchRef.name
```

이슈 번호가 있으면 함께 실행한다.

```bash
gh issue view <번호> --json number,title,labels,state,url
```

- 이슈가 없거나 이미 닫혀 있으면 알리고, 그래도 만들지 묻는다.

## 2단계: 작업 중인 변경 처리

`git status`에 커밋하지 않은 변경이 있으면 **멈추고** 사용자에게 고르게 한다. 묻지 않고 stash하거나 버리지 않는다.

1. 변경을 그대로 새 브랜치로 가져간다 (`git switch -c`는 변경을 유지한다). 새 작업과 관련된 변경일 때 쓴다.
2. 먼저 현재 브랜치에 커밋한다 (`/commit` 스킬 사용).
3. `git stash push -u -m "<설명>"`으로 잠시 치워 둔다.

추적하지 않는 새 파일만 있고 새 작업과 관계없으면, 이 사실을 알리고 1번으로 진행해도 된다고 안내한다.

## 3단계: 기준 브랜치 최신화

```bash
git fetch origin
```

- 기준 브랜치(기본 `main`)가 `origin`보다 뒤처져 있으면 최신 상태에서 시작한다.
    - 지금 기준 브랜치에 있고 작업 중인 변경이 없을 때: `git pull --ff-only`
    - 그 밖: 새 브랜치를 `origin/<기준브랜치>`에서 만든다.
- 로컬 기준 브랜치에 push하지 않은 커밋이 있으면 알려 준다. 이 커밋들이 새 브랜치에 함께 들어가므로, 로컬 기준 브랜치에서 만들지 `origin/<기준브랜치>`에서 만들지 묻는다.
- `fast-forward`가 안 되면(기준 브랜치가 갈라졌으면) 멈추고 상황을 설명한다. 강제로 맞추지 않는다.

## 4단계: 이름 중복 확인

```bash
git branch --list <이름>
git ls-remote --heads origin <이름>
```

- 로컬에 같은 이름이 있으면 새로 만들지 말고 **그 브랜치로 전환할지** 묻는다.
- 원격에만 있으면 `git switch <이름>`으로 원격 브랜치를 추적해 가져올지 묻는다.

## 5단계: 생성과 전환

1. 사용자에게 보여 준다: 브랜치 이름, 기준(브랜치와 커밋 해시), 연결된 이슈, 가져가는 변경 여부.
   이름만 정하는 단순한 경우에는 확인을 따로 받지 않고 바로 만든다. 2단계나 3단계에서 사용자 선택이 필요했다면 그 선택대로 진행한다.
2. `--dry-run`이면 여기서 끝낸다.
3. 생성한다.

   ```bash
   git switch -c <이름> <기준>
   ```

4. `--push`일 때만 원격에 올린다.

   ```bash
   git push -u origin <이름>
   ```

5. 결과를 확인해 보고한다: `git status --short --branch`
6. 마무리 안내:
    - 이 브랜치의 커밋 꼬리말에 `Refs: #<번호>`, 이슈를 끝내는 커밋에 `Closes: #<번호>`를 쓴다.
    - 작업이 끝나면 PR을 열어 기본 브랜치로 합친다.

## 하지 말 것

- 묻지 않고 `git stash`, `git reset`, `git checkout -- .` 등으로 작업 중인 변경을 치우거나 버리지 않는다.
- 브랜치를 지우거나(`git branch -d/-D`) 이름을 바꾸지 않는다. 사용자가 요청할 때만 한다.
- `--push` 없이 원격에 올리지 않는다. 강제 push는 하지 않는다.
- 기본 브랜치(`main`) 이름으로 브랜치를 만들거나 기본 브랜치에 직접 작업을 이어 가도록 두지 않는다.
- 브랜치 이름에 한글, 공백, 대문자, `@`를 넣지 않는다.