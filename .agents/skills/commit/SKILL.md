---
name: commit
description: 변경된 코드를 분석해 Conventional Commits 형식의 한국어 커밋 메시지를 자동으로 만들고 커밋한다. 사용자가 "커밋", "커밋해 줘", "commit", "/commit", "변경사항 저장해 줘", "커밋 메시지 만들어 줘"라고 하면 이 스킬을 쓴다.
argument-hint: "[--all] [--amend] [--dry-run] [추가 설명]"
allowed-tools: Bash(git status:*), Bash(git diff:*), Bash(git log:*), Bash(git add:*), Bash(git commit:*), Bash(git branch:*), Bash(git rev-parse:*), Bash(git show:*), Bash(git restore:*), Read, Grep, Glob
---

# commit: 코드 분석 기반 자동 커밋

변경사항을 직접 읽고 **무엇을, 왜** 바꿨는지 파악한 뒤 Conventional Commits 형식의 메시지로 커밋한다.
메시지는 diff를 그대로 옮겨 적지 않고, 리뷰어가 히스토리만 보고도 의도를 알 수 있게 쓴다.

## 인자

| 인자 | 의미 |
|------|------|
| (없음) | 스테이징된 변경만 커밋한다. 스테이징된 것이 없으면 변경 파일 목록을 보여 주고 무엇을 올릴지 묻는다. |
| `--all` | 추적 중인 파일과 새 파일 중 커밋 대상으로 적절한 것을 모두 스테이징한 뒤 커밋한다 (아래 2단계의 제외 규칙은 그대로 적용). |
| `--amend` | 직전 커밋을 수정한다. 직전 커밋이 이미 push되었으면 경고하고 사용자 확인을 받는다. |
| `--dry-run` | 메시지만 만들어 보여 주고 커밋하지 않는다. |
| 그 밖의 텍스트 | 사용자가 준 맥락(이슈 번호, 의도 등)으로 보고 메시지에 반영한다. |

## 1단계: 현재 상태 수집

아래 명령을 한 번에(병렬로) 실행한다.

```bash
git status --short --branch
git diff --cached --stat
git diff --cached
git diff --stat
git log --oneline -15
git rev-parse --abbrev-ref HEAD
```

- 커밋이 하나도 없는 저장소라면 `git log`가 실패한다. 정상이며 최초 커밋으로 처리한다.
- `git log` 결과에서 이 저장소의 기존 메시지 스타일(언어, scope 사용 여부, 대소문자)을 확인하고 **기존 관례가 있으면 그것을 우선** 따른다.

## 2단계: 안전 점검 (커밋 전 반드시)

스테이징 대상에 다음이 있으면 **커밋을 멈추고 사용자에게 알린다.** 사용자가 명시적으로 허락할 때만 진행한다.

1. **비밀 정보**
    - 파일: `.env*`, `*.pem`, `*.key`, `*.p12`, `*.jks`, `credentials*`, `secrets*`, `.claude/settings.local.json`
    - 설정 파일 안의 값: `src/main/resources/application*.yml|yaml|properties`의 `password`, `secret`, `api-key`, `token`, `jwt`, `client-secret`, DB 접속 URL에 섞인 계정 정보
    - diff에서 다음 패턴을 Grep으로 확인한다: `(password|passwd|secret|token|api[_-]?key|private[_-]?key)\s*[:=]\s*\S+`
    - 값이 `${ENV_VAR}` 같은 환경 변수 참조이거나 빈 값이면 문제없다. 실제 값이 들어 있으면 환경 변수로 빼거나 `application-dev.yml`을 `.gitignore`에 넣을 것을 제안한다.
2. **빌드 산출물·IDE 파일**: `build/`, `out/`, `.gradle/`, `.idea/`, `*.iml`, `*.class`, `*.log`. 이미 `.gitignore`에 있어야 하는 것들이므로 스테이징되어 있으면 제외를 제안한다.
3. **큰 바이너리**: 1MB가 넘는 파일. (단 `gradle/wrapper/gradle-wrapper.jar`는 정상적인 커밋 대상이다.)
4. **충돌 표식**: diff에 `<<<<<<<`, `=======`, `>>>>>>>`가 남아 있는지.
5. **디버그 흔적**: `System.out.println`, `printStackTrace()`, 주석 처리된 큰 코드 블록, `TODO`/`FIXME` 추가. 막지는 않고 알려만 준다.

## 3단계: 변경 내용 분석

diff를 읽고 다음을 판단한다. 필요하면 변경된 파일을 Read로 열어 주변 코드까지 확인한다.

1. **변경의 의도**: 새 기능인가, 버그 수정인가, 구조만 바꾼 것인가, 설정·빌드 변경인가.
2. **영향 범위(scope)**: 이 프로젝트(Spring Boot, `com.newtenco.blog`)에서는 아래를 scope로 쓴다.
    - 패키지/도메인 단위: `post`, `user`, `comment`, `auth` 등 `src/main/java/com/newtenco/blog/<도메인>`
    - 계층 단위(도메인이 없을 때): `controller`, `service`, `repository`, `entity`, `dto`
    - 그 밖: `config`(application*.yml, 설정 클래스), `build`(build.gradle, settings.gradle, gradle wrapper), `test`
    - 여러 영역에 걸치면 scope를 생략한다.
3. **커밋 분리 여부**: 서로 관계없는 변경(예: 기능 추가 + 무관한 포맷 정리 + 의존성 변경)이 섞여 있으면 **하나로 뭉치지 말고** 분리 커밋을 제안한다. 파일별로 어떤 커밋에 들어갈지 표로 보여 주고 사용자가 동의하면 `git restore --staged` / `git add <파일>`로 나눠 차례로 커밋한다.

### type 고르는 기준

| type | 언제 |
|------|------|
| `feat` | 사용자/API 관점에서 새 기능이 생김 (새 엔드포인트, 새 화면, 새 도메인 로직) |
| `fix` | 잘못된 동작을 고침 |
| `refactor` | 동작은 같고 구조만 바뀜 (이름 변경, 메서드 추출, 패키지 이동) |
| `perf` | 성능 개선 (N+1 해결, 인덱스, 캐시) |
| `test` | 테스트만 추가·수정 |
| `docs` | 문서, README, 주석만 |
| `style` | 포맷, 공백, import 정리 등 의미 없는 변경 |
| `build` | build.gradle, 의존성, gradle wrapper |
| `ci` | CI 설정 (.github/workflows 등) |
| `chore` | 위에 안 맞는 잡무 (.gitignore, 프로젝트 초기 설정 등) |
| `revert` | 이전 커밋 되돌림 |

애매하면 **사용자에게 미치는 영향이 가장 큰 쪽**을 고른다. (기능 추가 중 리팩터링이 섞였으면 `feat`)

## 4단계: 메시지 작성

### 형식

```
<type>(<scope>): <제목>

<본문: 무엇을, 왜 바꿨는지>

<꼬리말>
```

### 제목 규칙

- 한국어로 쓰고, **50자 이내**, 끝에 마침표를 찍지 않는다.
- "~ 추가", "~ 수정", "~ 제거"처럼 명사형으로 끝낸다. (예: `feat(post): 게시글 목록 페이징 조회 API 추가`)
- 파일 이름을 나열하지 않는다. 바뀐 **동작**을 쓴다.
    - 나쁨: `PostController, PostService 수정`
    - 좋음: `fix(post): 삭제된 게시글이 목록에 노출되는 문제 수정`

### 본문 규칙

- 제목만으로 충분히 자명한 작은 변경(오타, 포맷)이면 본문을 생략한다.
- 그 외에는 한 줄에 72자 정도로 줄바꿈하며, `-` 목록으로 핵심 변경을 2~5개 적는다.
- **왜** 바꿨는지(배경, 문제, 결정 이유)를 반드시 한 줄 이상 포함한다. diff를 보면 알 수 있는 내용은 반복하지 않는다.
- 동작이 바뀌어 기존 사용자/클라이언트가 깨지면 꼬리말에 `BREAKING CHANGE: <설명>`을 쓰고 제목의 type 뒤에 `!`를 붙인다. (예: `feat(api)!: ...`)

### 어노테이션 표기 절대 금지

- 제목, 본문, 꼬리말 어디에도 `@Valid`, `@Transactional`, `@RestController`처럼 `@`로 시작하는 어노테이션 표기를 **절대 쓰지 않는다.**
- 어노테이션이 핵심 변경이면 그 **역할을 말로 풀어 쓴다.**
    - 나쁨: `@Transactional(readOnly = true) 적용`
    - 좋음: `조회 메서드를 읽기 전용 트랜잭션으로 변경`
    - 나쁨: `@Valid 추가`
    - 좋음: `요청 DTO 입력값 검증 적용`
- 메시지를 확정하기 전에 `@영문자`로 시작하는 단어(정규식 `(^|\s)@[A-Za-z]`)가 남아 있는지 마지막으로 확인하고, 있으면 위 방식으로 고친다. (꼬리말 이메일 주소 안의 `@`는 해당하지 않는다.)

### 꼬리말

- 사용자가 이슈 번호를 주었으면 `Refs: #12` 또는 `Closes: #12`.
- Claude가 커밋을 만들었다는 표시(Co-Authored-By)는 시스템이 안내하는 attribution 규칙을 따른다.

### 예시

```
feat(post): 게시글 작성 API 추가

- POST /api/posts 엔드포인트와 PostCreateRequest DTO 추가
- 제목/본문 공백 검증을 위해 요청 DTO 입력값 검증 적용
- 작성 시각은 JPA Auditing으로 자동 기록

블로그 첫 기능으로 글 작성부터 열어 두고 목록·상세는 다음 커밋에서 추가한다.
```

```
chore: Spring Boot 블로그 프로젝트 초기 설정

- Spring Boot 4.1, Java 21, Gradle wrapper 구성
- webmvc, lombok, devtools 의존성 추가
- application.yaml과 dev 프로필 설정 분리
```

## 5단계: 확인 후 커밋

1. 아래 내용을 사용자에게 보여 준다.
    - 커밋될 파일 목록 (`git diff --cached --stat`)
    - 2단계 점검 결과 (문제가 없으면 "점검 통과" 한 줄)
    - 완성된 커밋 메시지
2. `--dry-run`이면 여기서 끝낸다.
3. 메시지는 셸 따옴표 문제를 피하려고 **HEREDOC**으로 넘긴다.

   ```bash
   git commit -F - <<'EOF'
   feat(post): 게시글 작성 API 추가

   - ...
   EOF
   ```

4. 커밋 후 `git log -1 --stat`로 결과를 확인해 보고한다.

## 하지 말 것

- `--no-verify`로 훅을 건너뛰지 않는다. pre-commit 훅이 실패하면 원인을 고친 뒤 **새 커밋**을 만든다 (훅 실패 시 커밋은 생성되지 않았으므로 `--amend` 하지 않는다).
- `git push`는 사용자가 요청할 때만 한다.
- `git config`를 바꾸지 않는다.
- 사용자가 스테이징하지 않은 파일을 묻지 않고 커밋에 넣지 않는다 (`--all` 제외).
- 기본 브랜치(`main`/`master`)에 직접 커밋하는 경우, 이 프로젝트가 아직 초기 단계면 그대로 진행하되 기능 개발 중이라면 브랜치 생성을 한 번 제안한다.